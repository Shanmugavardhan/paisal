# PaisaPilot — Core R&D v2.0: Logical Data Model

**Document ID:** `11-LOGICAL-DATA-MODEL`  
**Review Stage:** **Step 4.1 — Logical Data Model** (Derived Directly from Frozen `09-FINANCIAL-DOMAIN-MODEL.md` v4.1)  
**Status:** **FROZEN** — Step 4.1 Approved Baseline (4 Minor Refinements Applied)  
**Scope:** Persistence-agnostic logical schema — entities, attributes, logical types, keys, relationships, uniqueness rules, check constraints, indexes, derived read-models, and atomic transaction boundaries.  
**Non-Scope:** **No Room annotations, no Kotlin `@Entity`/`@Dao` classes, no SQL migration scripts, and no app source code.**

---

## 1. Derivation Principle & Mapping Summary

Per Step 4 design guidance, the 12 conceptual entities are **not** blindly translated 1-to-1 into tables. Concepts are separated by **lifecycle, mutability, uniqueness, and query access patterns**:

| Conceptual Entity (`09-FINANCIAL-DOMAIN-MODEL` v4.1) | Logical Table / Representation | Notes |
| :--- | :--- | :--- |
| `UserProfile` | `user_profiles` (singleton logical row `id = 1`) | Holds `financialZoneId`, `defaultCurrency` |
| `Account` | `accounts` | First-class liquid & credit-card accounts; balance is **derived**, never stored mutably as truth |
| `PlannedIncome` | `planned_incomes` | Mutable header (`status`, `name`, `currentScheduleVersion`, `effectiveEndDate`, `archivedAt`) |
| `Liability` | `liabilities` | Mutable header (`status`, `name`, `type`, `currentScheduleVersion`, informational snapshots); `remainingInstallments` & `nextDueDate` are **derived views** |
| `PlannedExpense` | `planned_expenses` | Mutable header (`status`, `name`, `currentScheduleVersion`, `effectiveEndDate`, `archivedAt`) |
| `PlannedTransfer` | `planned_transfers` | Mutable header (`status`, `name`, `currentScheduleVersion`, `effectiveEndDate`, `archivedAt`) |
| `ScheduleVersionSnapshot` | `schedule_version_snapshots` *(append-only immutable)* | Stores exact immutable configuration per `(planType, planId, scheduleVersion)` |
| `PlannedOccurrence` | `planned_occurrences` | Materialized contractual/scheduled occurrences; holds immutable account snapshots & `status` |
| `Transaction` | `transactions` | Actual ledger entries (posted or soft-deleted); enforces `type × direction`, EMI, transfer & reversal links |
| *(Transfer group aggregate)* | `transfer_groups` *(logical header table)* | **New logical table** derived from `DEF-DOM-047`, `DEF-DOM-050`, `DEF-DOM-058`, `DEF-DOM-064` — gives `ReconciliationLink.transferGroupId` and `Transaction.reversesTransferGroupId` a **real enforceable FK target**! |
| *(Paired correction aggregate)* | `transfer_correction_groups` *(logical header table)* | **New logical table** derived from `DEF-DOM-018`, `DEF-DOM-026`, `DEF-DOM-064` — enforces 7-rule paired reversal identity and single-count `sharedAmountPaise`! |
| `ReconciliationLink` | `reconciliation_links` | Strict XOR source (`transactionId` ⊕ `transferGroupId`), `matchType × status × confirmedAt` |
| `FinancialGoal` | `financial_goals` | Unified `GENERAL` / `EMERGENCY_FUND`; partial unique index enforces ≤ 1 active `EMERGENCY_FUND` |
| `GoalAllocation` | `goal_allocations` | `ACCOUNT_LINKED` vs. `EXTERNAL_TRACKED`; parent `financial_goals.status` governs activity |

> **Why `transfer_groups` and `transfer_correction_groups` are promoted to real logical tables:**  
> In v4.1, `transferGroupId` is referenced by `transactions`, `reconciliation_links`, and `transfer_correction_groups`. Promoting both to lightweight immutable/stateful header tables turns informal string grouping into **strict referential integrity**, enables clean partial-unique caps, and guarantees `effectiveGroupAmount(g)` never double-counts reversal legs.

**Total Logical Tables:** **14**  
**Logical Type Conventions:**
- `ID`: Stable opaque string/UUID or monotonic 64-bit integer key (implementation choice deferred to Room mapping).
- `Paise`: Signed 64-bit integer (`1 INR = 100 paise`); **no floating point**.
- `CurrencyCode`: 3-letter ISO-4217 string (constrained to `"INR"` in Core v1).
- `Instant`: UTC epoch milliseconds (64-bit integer).
- `LocalDate`: Epoch day (integer) or ISO-8601 `"YYYY-MM-DD"` (timezone-independent calendar date).
- `ZoneId`: Valid IANA timezone string (e.g., `"Asia/Kolkata"`).
- `Bool`: Boolean (`0`/`1` in SQLite).

---

## 2. Logical Entity Relationship Diagram

```mermaid
erDiagram
    user_profiles ||--o{ accounts : owns
    user_profiles ||--o{ financial_goals : tracks
    accounts ||--o{ transactions : "posts (nullable if unassigned)"
    accounts ||--o{ goal_allocations : "earmarks (ACCOUNT_LINKED)"
    accounts ||--o{ liabilities : "linkedAccountId (card EMI)"
    accounts ||--o{ schedule_version_snapshots : "source/dest/linked/payment refs"
    financial_goals ||--o{ goal_allocations : "funded_by"
    planned_incomes ||--|{ schedule_version_snapshots : "1..N versions"
    liabilities ||--|{ schedule_version_snapshots : "1..N versions"
    planned_expenses ||--|{ schedule_version_snapshots : "1..N versions"
    planned_transfers ||--|{ schedule_version_snapshots : "1..N versions"
    schedule_version_snapshots ||--o{ planned_occurrences : "(planType, planId, scheduleVersion)"
    transfer_groups ||--|{ transactions : "1..2 legs"
    transfer_groups ||--o{ transfer_correction_groups : "corrected_by"
    transfer_correction_groups ||--|{ transactions : "exactly 2 reversal legs"
    transactions ||--o{ reconciliation_links : "transactionId (XOR)"
    transfer_groups ||--o{ reconciliation_links : "transferGroupId (XOR)"
    planned_occurrences ||--o{ reconciliation_links : "satisfied_by"
    transactions ||--o{ transactions : "originalTransactionId / conversionSource / emiConversionReversal"
```

---

## 3. Logical Table Specifications (14 Tables)

### 3.1 `user_profiles`
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK**; singleton value `1` in Core v1 |
| `displayName` | `String` | No | Non-blank trimmed |
| `defaultCurrency` | `CurrencyCode` | No | `"INR"` (`INV-02`) |
| `financialZoneId` | `ZoneId` | No | Sole authority for `today` (`DEF-DOM-153`) |
| `createdAt` | `Instant` | No | Immutable |

### 3.2 `accounts`
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK** |
| `profileId` | `ID` | No | **FK** → `user_profiles.id` (`RESTRICT`) |
| `name` | `String` | No | Non-blank |
| `type` | `AccountType` | No | `BANK` \| `CASH` \| `WALLET` \| `CREDIT_CARD` |
| `providerName` | `String` | Yes | Optional institution/issuer |
| `currencyCode` | `CurrencyCode` | No | `"INR"` |
| `openingBalancePaise` | `Paise` | No | Signed for `BANK`/`CREDIT_CARD`; `>= 0` for `CASH`/`WALLET` |
| `openingBalanceCutoffAt` | `Instant` | No | Exclusive lower bound for `calculatedBalance` (`INV-12`) |
| `openingBalanceZoneId` | `ZoneId` | No | Timezone used when capturing opening snapshot |
| `confirmedBalancePaise` | `Paise` | Yes | Null **iff** `confirmedAt` is null (`INV-12`) |
| `confirmedAt` | `Instant` | Yes | Null **iff** `confirmedBalancePaise` is null; if non-null: `>= openingBalanceCutoffAt` (`DEF-DOM-088`) |
| `creditLimitPaise` | `Paise` | Yes | `null` unless `type == CREDIT_CARD`; if non-null: `>= 0` |
| `reportedAvailableCreditPaise` | `Paise` | Yes | `null` unless `type == CREDIT_CARD`; signed (over-limit/overpaid) |
| `reportedAvailableCreditAt` | `Instant` | Yes | Null **iff** `reportedAvailableCreditPaise` is null |
| `accountHint` | `String` | Yes | Normalized last 2–6 digits/token for SMS matching |
| `status` | `EntityStatus` | No | `ACTIVE` \| `ARCHIVED` |
| `createdAt` | `Instant` | No | Immutable |
| `archivedAt` | `Instant` | Yes | Non-null **iff** `status == ARCHIVED` |

### 3.3 Plan Headers (`planned_incomes`, `liabilities`, `planned_expenses`, `planned_transfers`)

Common header columns across all 4 tables:

| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK** |
| `profileId` | `ID` | No | **FK** → `user_profiles.id` (`RESTRICT`) |
| `name` | `String` | No | Display-only; editing does **not** increment `currentScheduleVersion` |
| `notes` | `String` | Yes | Display-only; editing does **not** increment `currentScheduleVersion` |
| `currencyCode` | `CurrencyCode` | No | `"INR"`; immutable after creation |
| `currentScheduleVersion` | `Int` | No | `>= 1`; monotonic (`v → v + 1` on accounting-affecting edit) |
| `effectiveEndDate` | `LocalDate` | Yes | Exclusive termination boundary (set on archival; **null** while `ACTIVE`) |
| `status` | `EntityStatus` | No | `ACTIVE` \| `ARCHIVED` |
| `createdAt` | `Instant` | No | Immutable |
| `archivedAt` | `Instant` | Yes | Non-null **iff** `status == ARCHIVED` |

Additional **`liabilities`-only** columns:

| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `type` | `LiabilityType` | No | `EMI` \| `PERSONAL_LOAN` \| `BORROWING` \| `OTHER` *(no `CREDIT_CARD`, `INV-13`)* |
| `linkedAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); non-null ⇒ `type == EMI` & `CREDIT_CARD` (`DEF-DOM-113`) |
| `outstandingPaise` | `Paise` | Yes | Informational-only snapshot; `>= 0` if non-null |
| `annualInterestRateBps` | `Int` | Yes | Informational-only basis points; `>= 0` if non-null |

> **Versioned Account Ref Note:** `paymentAccountId` is **not** stored on `liabilities`; it lives strictly in `schedule_version_snapshots(LIABILITY, id, currentScheduleVersion).paymentAccountId` (same pattern as the other 3 plan tables, `DEF-DOM-170`).  
> **Derived read-only fields (NOT persisted as authoritative columns):** `Liability.remainingInstallments` and `Liability.nextDueDate` are computed strictly from `planned_occurrences` (`EXPECTED` + `PARTIAL` + `SKIPPED`). Optional materialized cache columns are forbidden unless updated inside the same atomic transaction and verified against `planned_occurrences`.

### 3.4 `schedule_version_snapshots` *(Append-Only / Strictly Immutable)*
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `planType` | `PlanType` | No | **PK part 1**: `INCOME` \| `LIABILITY` \| `EXPENSE` \| `TRANSFER` |
| `planId` | `ID` | No | **PK part 2**: validated to exist in matching plan header table (`DEF-DOM-082`) |
| `scheduleVersion` | `Int` | No | **PK part 3**: `>= 1` |
| `amountPaise` | `Paise` | No | `> 0` (`installmentPaise` when `planType == LIABILITY`) |
| `category` | `ExpenseCategory` | Yes | Required **iff** `planType == EXPENSE`; `null` otherwise (`DEF-DOM-111`) |
| `currencyCode` | `CurrencyCode` | No | Matches parent plan |
| `frequency` | `Frequency` | No | `ONCE` \| `WEEKLY` \| `BIWEEKLY` \| `MONTHLY` \| `QUARTERLY` \| `YEARLY`; **card EMI ⇒ `MONTHLY`** |
| `anchorDate` | `LocalDate` | No | Immutable per version |
| `anchorDay` | `Int` | No | `== anchorDate.dayOfMonth` (`1..31`, `DEF-DOM-070`) |
| `anchorMonth` | `Int` | Yes | `== anchorDate.monthValue` **iff** `frequency == YEARLY`; `null` otherwise |
| `effectiveFromDate` | `LocalDate` | No | Inclusive start; **no mutable `effectiveEndDate`** (`DEF-DOM-109`) |
| `generationEnabled` | `Bool` | No | `false` on Case 1 reductions & eager in-place `DEF-DOM-170` replacements |
| `startLocalRecurrenceIndex` | `Int` | No | `>= 0` (`DEF-DOM-147`) |
| `authorizedNewCount` | `Int` | Yes | Required `>= 0` **iff** `planType == LIABILITY`; `0` if `generationEnabled == false`; `null` otherwise |
| `sourceAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); required for `TRANSFER` |
| `destinationAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); required for `TRANSFER` & `CARD_EMI_CHARGE`; `!= sourceAccountId` for `TRANSFER` |
| `linkedAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); non-null **iff** card EMI `LIABILITY` |
| `paymentAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); `null` for card EMI `LIABILITY` |
| `accountingRole` | `AccountingRole` | No | Immutable result of `resolveAccountingRole(planType, snapshot)` (`DEF-DOM-102`) |
| `createdAt` | `Instant` | No | Immutable |

> **Derived End Boundary (never stored here):** `derivedEndDate(v)` = `nextVersion.effectiveFromDate` if `v + 1` exists, else parent plan's `effectiveEndDate`, else `null`.

### 3.5 `planned_occurrences`
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK** |
| `planType` | `PlanType` | No | Part of composite **FK** → `schedule_version_snapshots(planType, planId, scheduleVersion)` (`RESTRICT`) |
| `planId` | `ID` | No | Part of composite **FK** → `schedule_version_snapshots` |
| `scheduleVersion` | `Int` | No | Part of composite **FK** → `schedule_version_snapshots` |
| `contractualSequence` | `Int` | Yes | Non-null `>= 0` **iff** `planType == LIABILITY`; `null` otherwise (`DEF-DOM-123`) |
| `recurrenceIndex` | `Int` | No | `>= 0`, schedule-local (`DEF-DOM-123`) |
| `dueDate` | `LocalDate` | No | Immutable once created (except explicit single-occurrence override) |
| `expectedAmountPaise` | `Paise` | No | `> 0`; `== snapshot.amountPaise` for `CARD_EMI_CHARGE` (`DEF-DOM-106`) |
| `currencyCode` | `CurrencyCode` | No | Matches snapshot |
| `accountingRole` | `AccountingRole` | No | Matches snapshot (`INV-24`) |
| `sourceAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); immutable snapshot copied from `schedule_version_snapshots` (`DEF-DOM-097`) |
| `destinationAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); immutable snapshot copied from `schedule_version_snapshots` (`DEF-DOM-097`) |
| `status` | `OccurrenceStatus` | No | `EXPECTED` \| `PARTIAL` \| `MATCHED` \| `SKIPPED` \| `CANCELLED` |
| `createdAt` | `Instant` | No | Immutable |

### 3.6 `transfer_groups` *(Logical Header Table)*
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK** (serves as `transferGroupId`) |
| `transferStatus` | `TransferStatus` | No | `PENDING_PAIR` \| `PAIRED` \| `REVIEW_REQUIRED` \| `CANCELLED` |
| `amountPaise` | `Paise` | Yes | Required `> 0` when `PAIRED` (shared leg amount); nullable while `PENDING_PAIR`/`REVIEW_REQUIRED` |
| `currencyCode` | `CurrencyCode` | No | `"INR"` |
| `sourceAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); required when `PAIRED` (`OUTFLOW` leg's account) |
| `destinationAccountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); required when `PAIRED` (`INFLOW` leg's account; `!= sourceAccountId`) |
| `createdAt` | `Instant` | No | Immutable |
| `cancelledAt` | `Instant` | Yes | Non-null **iff** `transferStatus == CANCELLED` (terminal) |

### 3.7 `transfer_correction_groups` *(Logical Header Table)*
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK** (serves as `correctionGroupId`) |
| `reversesTransferGroupId` | `ID` | No | **FK** → `transfer_groups.id` (`RESTRICT`); target **must** be `PAIRED` (never `PENDING_PAIR`/`REVIEW_REQUIRED`/`CANCELLED`, `DEF-DOM-058`) |
| `sharedAmountPaise` | `Paise` | No | `> 0`; single logical reversal amount (**never double-counted**, `DEF-DOM-064`) |
| `currencyCode` | `CurrencyCode` | No | Matches target `transfer_groups.currencyCode` |
| `createdAt` | `Instant` | No | Immutable |

### 3.8 `transactions`
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK** |
| `accountId` | `ID` | Yes | **FK** → `accounts.id` (`RESTRICT`); `null` **iff** `assignmentStatus == UNASSIGNED_ACCOUNT` |
| `assignmentStatus` | `AssignmentStatus` | No | `ASSIGNED` \| `UNASSIGNED_ACCOUNT` |
| `type` | `TransactionType` | No | `INCOME` \| `EXPENSE` \| `LIABILITY_PAYMENT` \| `TRANSFER` \| `REFUND` \| `REVERSAL` \| `ADJUSTMENT` |
| `direction` | `Direction` | No | `INFLOW` \| `OUTFLOW` (per Section 6.1 matrix of v4.1) |
| `amountPaise` | `Paise` | No | `> 0` |
| `currencyCode` | `CurrencyCode` | No | Matches `account.currencyCode` when assigned |
| `category` | `TransactionCategory` | No | Explicit category (standalone refunds carry own category, `DEF-DOM-098`) |
| `merchant` | `String` | Yes | Optional parsed/entered hint |
| `paymentRail` | `String` | Yes | Optional (`UPI`/`NEFT`/`IMPS`/etc.) |
| `accountHint` | `String` | Yes | Optional suffix hint |
| `occurredAt` | `Instant` | No | Authoritative event timestamp (`DEF-DOM-112`) |
| `occurredZoneId` | `ZoneId` | No | Capture timezone |
| `source` | `TransactionSource` | No | `BANK_SMS` \| `MANUAL` |
| `sourceMessageId` | `String` | Yes | **Required** non-null for `BANK_SMS` (provider ID or `sms-fb:` canonical hash); optional for `MANUAL` (`DEF-DOM-155`, `167`) |
| `confidence` | `Int` | No | `0..100` (`100` for manual entry) |
| `reviewed` | `Bool` | No | Default `false` for SMS imports |
| `excludedFromSpending` | `Bool` | No | `true` **iff** `emiConversionMode == MANUAL_RECLASSIFICATION` (`INV-25`) |
| `emiConversionLiabilityId` | `ID` | Yes | **FK** → `liabilities.id` (`RESTRICT`); non-null **iff** `emiConversionMode != null` |
| `emiConversionMode` | `EmiConversionMode` | Yes | `ISSUER_REVERSAL` \| `MANUAL_RECLASSIFICATION` |
| `emiConversionReversalTransactionId` | `ID` | Yes | **FK** → `transactions.id` (`RESTRICT`); non-null **iff** `emiConversionMode == ISSUER_REVERSAL` |
| `emiChargeLiabilityId` | `ID` | Yes | **FK** → `liabilities.id` (`RESTRICT`); mutually exclusive with `emiConversionLiabilityId` (`INV-26`) |
| `conversionSourceTransactionId` | `ID` | Yes | **FK** → `transactions.id` (`RESTRICT`); only on Case B offsetting `ADJUSTMENT` (`INFLOW`) |
| `originalTransactionId` | `ID` | Yes | **FK** → `transactions.id` (`RESTRICT`); required for `REVERSAL`, optional for `REFUND` |
| `transferGroupId` | `ID` | Yes | **FK** → `transfer_groups.id` (`RESTRICT`); non-null **iff** `type == TRANSFER` |
| `correctionGroupId` | `ID` | Yes | **FK** → `transfer_correction_groups.id` (`RESTRICT`); non-null **iff** paired transfer `REVERSAL` leg |
| `status` | `TxStatus` | No | `POSTED` \| `DELETED_SOFT` *(never `CANCELLED`, `DEF-DOM-156`)* |
| `createdAt` | `Instant` | No | Immutable |
| `deletedAt` | `Instant` | Yes | Non-null **iff** `status == DELETED_SOFT` |

> **Why `transferStatus` and `reversesTransferGroupId` live on the header tables (`transfer_groups` / `transfer_correction_groups`):** Single source of truth! Eliminates divergent `transferStatus` between two legs of the same transfer group and ensures `sharedAmountPaise` is stored exactly once.

### 3.9 `reconciliation_links`
| Column | Logical Type | Null | Constraint / Rule |
| :--- | :--- | :---: | :--- |
| `id` | `ID` | No | **PK** |
| `transactionId` | `ID` | Yes | **FK** → `transactions.id` (`RESTRICT`) |
| `transferGroupId` | `ID` | Yes | **FK** → `transfer_groups.id` (`RESTRICT`); **strict XOR:** `(transactionId IS NOT NULL) ⊕ (transferGroupId IS NOT NULL)` (`DEF-DOM-065`) |
| `occurrenceId` | `ID` | No | **FK** → `planned_occurrences.id` (`RESTRICT`) |
| `allocatedAmountPaise` | `Paise` | No | `> 0` (`DEF-DOM-036`) |
| `currencyCode` | `CurrencyCode` | No | Matches source & occurrence (`DEF-DOM-089`) |
| `matchType` | `MatchType` | No | `AUTO_SUGGESTED` \| `MANUAL_CONFIRMED` |
| `status` | `LinkStatus` | No | `PENDING_CONFIRMATION` \| `CONFIRMED` \| `VOIDED` |
| `confirmedAt` | `Instant` | Yes | Per 5-row `matchType × status × confirmedAt` table (`DEF-DOM-099`) |
| `notes` | `String` | Yes | Optional |
| `createdAt` | `Instant` | No | Immutable |
| `voidedAt` | `Instant` | Yes | Non-null **iff** `status == VOIDED`; row-level CHECK: **`status == 'CONFIRMED' ⇒ voidedAt IS NULL`** (prevents conflicting terminal timestamps) |

### 3.10 `financial_goals` & `goal_allocations`
**`financial_goals`:** `id` (PK), `profileId` (FK), `name`, `goalType` (`GENERAL` \| `EMERGENCY_FUND`), `targetPaise` (`> 0`), `currencyCode`, `targetDate?`, `priority` (`LOW` \| `MEDIUM` \| `HIGH`), `status` (`ACTIVE` \| `COMPLETED` \| `ARCHIVED`), `createdAt`, `closedAt?`.

**`goal_allocations`:** `id` (PK), `goalId` (FK → `financial_goals.id` `RESTRICT`), `allocationMode` (`ACCOUNT_LINKED` \| `EXTERNAL_TRACKED`), `accountId?` (FK → `accounts.id` `RESTRICT`; non-null **iff** `ACCOUNT_LINKED`), `allocatedPaise` (`>= 0`), `currencyCode`, `externalLabel?`, `externalAttestedAt?` (non-null **iff** `EXTERNAL_TRACKED`), `updatedAt`.

---

## 4. Uniqueness Constraints, Partial Unique Indexes & Query Indexes

### 4.1 Hard Uniqueness & Partial Unique Constraints
| Table | Constraint / Partial Unique Index | Invariant Enforced |
| :--- | :--- | :--- |
| `financial_goals` | `UNIQUE(profileId)` WHERE `goalType = 'EMERGENCY_FUND' AND status = 'ACTIVE'` | `INV-11` (≤ 1 active emergency-fund goal) |
| `transactions` | `UNIQUE(source, sourceMessageId)` WHERE `sourceMessageId IS NOT NULL` | `INV-15` (composite dedupe across `POSTED`, `DELETED_SOFT`, and cancelled transfer legs) |
| `transactions` | `UNIQUE(conversionSourceTransactionId)` WHERE `conversionSourceTransactionId IS NOT NULL AND status = 'POSTED'` | `INV-25` (≤ 1 active Case B offsetting `ADJUSTMENT` per converted purchase) |
| `transactions` | `UNIQUE(emiConversionReversalTransactionId)` WHERE `emiConversionReversalTransactionId IS NOT NULL` | `INV-25` (no two purchases share one issuer reversal) |
| `transactions` | `UNIQUE(correctionGroupId, originalTransactionId)` WHERE `correctionGroupId IS NOT NULL` | `INV-20` (no duplicate reversal leg referencing the same original leg) |
| `planned_occurrences` | `UNIQUE(planType, planId, scheduleVersion, recurrenceIndex)` | `INV-17` (idempotent local generation) |
| `planned_occurrences` | `UNIQUE(planType, planId, contractualSequence)` WHERE `contractualSequence IS NOT NULL` | `INV-17` (monotonic, never-reused liability sequence) |
| `planned_occurrences` | `UNIQUE(planType, planId, dueDate)` WHERE `status != 'CANCELLED'` | `INV-17` (cross-version collision prevention, `DEF-DOM-108`) |
| `goal_allocations` | `UNIQUE(goalId, accountId)` WHERE `allocationMode = 'ACCOUNT_LINKED'` | Clean single earmark row per goal/account pair |

### 4.2 Secondary Query Indexes
- `transactions`: `(accountId, status, occurredAt)`, `(type, status, occurredAt)`, `(transferGroupId)`, `(correctionGroupId)`, `(originalTransactionId)`, `(emiChargeLiabilityId)`, `(occurredAt)`.
- `planned_occurrences`: `(planType, planId, status, dueDate)`, `(status, dueDate)`, `(sourceAccountId, status)`, `(destinationAccountId, status)`.
- `reconciliation_links`: `(transactionId, status)`, `(transferGroupId, status)`, `(occurrenceId, status)`.
- `schedule_version_snapshots`: `(planType, planId, effectiveFromDate)`.
- `goal_allocations`: `(accountId)`, `(goalId)`.

---

## 5. Logical Check Constraints vs. Transactional Domain Guards

SQLite/relational `CHECK` constraints enforce single-row invariants; cross-row invariants execute inside **atomic serialized write transactions**.

| Category | Enforced at Storage (Row-Level CHECK / FK / Partial Unique) | Enforced Atomically in Domain Write Transaction |
| :--- | :--- | :--- |
| **Monetary & sign** | `amountPaise > 0`, `allocatedAmountPaise > 0`, `targetPaise > 0`, `allocatedPaise >= 0`, `CASH`/`WALLET` opening `>= 0` | `Math.addExact` overflow, manual negative `CASH`/`WALLET` outflow rejection |
| **Null pairing & XOR** | `confirmedBalancePaise`/`confirmedAt` paired; `(transactionId IS NOT NULL) ⊕ (transferGroupId IS NOT NULL)`; `accountId IS NULL ↔ UNASSIGNED_ACCOUNT`; `emiConversionLiabilityId ↔ emiConversionMode`; `emiConversionReversalTransactionId ↔ ISSUER_REVERSAL`; `excludedFromSpending ↔ MANUAL_RECLASSIFICATION` | Cross-table `account.currencyCode`, `type × direction` with original lookup for `REVERSAL` |
| **Transfers & corrections** | `transfer_groups` FK, `correctionGroupId` unique original leg | `PAIRED` = exactly 2 opposite equal assigned legs; `PENDING_PAIR` = 1; `REVIEW_REQUIRED` = 1–2; `correctionGroup` = exactly 2 equal opposite legs targeting `PAIRED` group; cumulative corrections `<= group.amountPaise` |
| **Reconciliation & caps** | `matchType × status × confirmedAt` 5-row table | `sum(CONFIRMED for tx) <= effectiveAmount(tx)`, `sum(CONFIRMED for group) <= effectiveGroupAmount(g)`, `sum(CONFIRMED for occ) <= occ.expectedAmountPaise`, type/account/identity/EMI compatibility |
| **Refund / reversal** | `originalTransactionId != id` | `0 <= NetAdjustment(e) <= e.amountPaise`; reversal cannot target `REVERSAL`/`TRANSFER`/`ADJUSTMENT`; `ADJUSTMENT` cannot be reversed |
| **Schedules & quotas** | Composite FK to `schedule_version_snapshots`; anchor consistency (`anchorMonth` null iff non-`YEARLY`) | `Adjust Remaining Installment Schedule` 8-case state machine, `T >= P`, `R` boundary, `sameCadenceFamily` `nextLocalIdx`, finite `authorizedNewCount` interval check, `InterleavedRetainedOccurrence` over all of `R` |
| **Archival & deletes** | `RESTRICT` FKs prevent silent orphan cascade | Account archival (`calculatedBalance == 0`, 0 active allocations, 0 active plans, 0 unsettled occurrences); `LIABILITY` archival (0 unsettled occurrences); soft-deletion guards (`INV-22`) |

---

## 6. Atomic Transactional Write Boundaries (Unit-of-Work Catalog)

Every operation below executes inside **one indivisible DB transaction** (all succeed or all roll back):

1. **`CreateLiabilityWithSchedule`**: insert `liabilities` + `schedule_version_snapshots(v1)` + all `N` `planned_occurrences`.
2. **`CreateNonLiabilityPlan`**: insert plan header + `schedule_version_snapshots(v1)` (+ eager `k=0` occurrence if `ONCE`).
3. **`AdjustLiabilitySchedule`**: validate 8-row table & `T >= P` & `R` boundary → insert `schedule_version_snapshots(v+1)` → cancel selected/eligible `EXPECTED` (+ void pending links) → insert exact authorized replacements → update `currentScheduleVersion`.
4. **`EditLiabilityOrdinaryField`**: validate `InterleavedRetainedOccurrence` over all `R` → insert `v+1` (`generationEnabled = false, authorizedNewCount = 0`) → cancel `E` (+ void pending links) → eagerly insert `E` in-place date-preserved rows → update `currentScheduleVersion`.
5. **`ArchivePlan`**: (non-liability) cancel future `EXPECTED` (+ void pending links) → update `status = ARCHIVED`, `effectiveEndDate`, `archivedAt`. (liability) verify 0 unsettled → update `status = ARCHIVED`, `archivedAt`.
6. **`PostPairedTransfer` / `CancelPendingTransferGroup` / `PostPairedTransferCorrection`**: atomically update header + 1–2 legs + any affected `reconciliation_links` + recompute occurrence status.
7. **`ConvertCardPurchaseToEmi` (`Case A` / `Case B`) / `UndoEmiConversion`**: atomically void links (Case B), update purchase flags, insert/soft-delete unique offsetting `ADJUSTMENT`, and recompute occurrences.
8. **`ConfirmReconciliationLink` / `VoidReconciliationLink` / `SkipOccurrence`**: re-read caps & compatibility, update link(s), recompute occurrence status (`SKIPPED`/`CANCELLED` protected).
9. **`PostReversal` / `SoftDeleteTransaction`**: verify deletion guards & `NetAdjustment` bounds, persist reversal / mark `DELETED_SOFT`, adjust/void `CONFIRMED` links, recompute occurrence statuses.
10. **`UpsertGoalAllocation`**: verify global active `ACCOUNT_LINKED` admission cap across all active goals on account `a` before persisting.
11. **`ArchiveAccount`**: atomically verify `calculatedBalance(a) == 0L`, zero active `ACCOUNT_LINKED` allocations, zero `ACTIVE` plans, and zero unsettled occurrences (`EXPECTED`/`PARTIAL`/`SKIPPED`), then set `status = ARCHIVED` and `archivedAt`.
12. **`ConfirmAccountBalance`**: atomically verify `confirmedAt >= openingBalanceCutoffAt` and non-null pair `(confirmedBalancePaise, confirmedAt)`, persist snapshot, and emit historical `drift = confirmedBalancePaise - calculatedBalanceAt(a, confirmedAt)`.
13. **`EditNonLiabilityPlan`**: atomically validate edits on `planned_incomes` / `planned_expenses` / `planned_transfers` (amount, category, anchor, account refs, overdue preservation, `OccurrenceDateCollision`), insert `schedule_version_snapshots(v+1)`, cancel eligible future `EXPECTED` (+ void pending links), update `currentScheduleVersion` (display-only edits skip version bump).

---

## 7. Data Lifecycle, Retention & Polymorphic Integrity Note

- **Retention:** No automatic purge of historical transactions, snapshots, matched occurrences, or archived accounts/plans in Core v1. Complete removal occurs only via the explicit security **"Wipe All Data"** operation (Part VIII).
- **Polymorphic FK Enforcement:** SQLite cannot natively declare a single FK pointing to 4 different plan tables depending on `planType`. Therefore, **application-layer atomic writes + invariant verification tests** enforce that every `(planType, planId)` row in `schedule_version_snapshots` resolves to the exact matching header table (`planned_incomes` / `liabilities` / `planned_expenses` / `planned_transfers`), paired with a strict relational composite FK from `planned_occurrences` → `schedule_version_snapshots`.
- **Historical Migration Note:** The Phase 1–3 starter Room schema (v1→v3) maps to a subset of this target Core v2.0 logical model (`financial_profile` → `user_profiles`, `income_sources` → `planned_incomes`, `recurring_expenses` → `planned_expenses`, `bank_transactions` → `transactions`, plus new `accounts`, `planned_transfers`, `schedule_version_snapshots`, `planned_occurrences`, `transfer_groups`, `transfer_correction_groups`, `reconciliation_links`, `goal_allocations`). Concrete Room `@Entity` definitions and migration SQL are intentionally deferred until **both** `11-LOGICAL-DATA-MODEL.md` and `10-SYSTEM-ARCHITECTURE.md` pass review.

---

## Step 4.1 Review Checklist (**FROZEN**)

- [x] Review all 14 logical tables and promoted `transfer_groups` / `transfer_correction_groups` headers.
- [x] Explicit `RESTRICT` FKs added to `planned_occurrences` & `transfer_groups` account refs; `paymentAccountId` unified to snapshot; `reconciliation_links` `voidedAt`/`confirmedAt` check added.
- [x] Unit-of-work catalog expanded to **13 atomic operations** (added `ArchiveAccount`, `ConfirmAccountBalance`, & `EditNonLiabilityPlan`).
- [x] **Step 4.1 frozen** → proceed to **`10-SYSTEM-ARCHITECTURE.md`** (Step 4.2).

