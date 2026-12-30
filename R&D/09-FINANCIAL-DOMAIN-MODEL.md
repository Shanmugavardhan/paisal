# PaisaPilot — Core R&D v4.1: Financial Domain Model

**Document ID:** `09-FINANCIAL-DOMAIN-MODEL`  
**Review Stage:** **Step 3 — Financial Domain Model** (v4.1 — Chronology & In-Place Date Preservation)  
**Status:** **FROZEN** — Step 3 Approved Baseline (`DEF-DOM-001`–`DEF-DOM-172`, 12 Entities, 26 Invariants, 54 Acceptance Criteria; 2 Section 5.3 Errata Applied)  
**Scope:** Conceptual domain model only. **No Room entities, SQL schemas, or application code.**

---

## Decision Register

| ID | Decision | Final Approved Rule | Status |
| :--- | :--- | :--- | :---: |
| **D-01** | Account model | First-class `Account` entity (`BANK`, `CASH`, `WALLET`, `CREDIT_CARD`) | Approved |
| **D-02** | Emergency fund | Unified `FinancialGoal` with `GoalType` (`GENERAL`, `EMERGENCY_FUND`); removed from `FinancialProfile` | Approved |
| **D-03** | Actual vs. planned | Three separate concepts: **Planned**, **Actual**, and explicit **Reconciliation** record | Approved |
| **D-04** | Transfers & refunds | Explicit transaction types (`INCOME`, `EXPENSE`, `LIABILITY_PAYMENT`, `TRANSFER`, `REFUND`, `REVERSAL`, `ADJUSTMENT`) | Approved |
| **D-05** | Liability interest | `outstandingPaise` & `annualInterestRateBps` are **informational-only** snapshots; no amortization engine | Approved |
| **D-06** | Account balances | Maintain **calculated** and **confirmed** balances separately (`confirmedBalancePaise` & `confirmedAt` always both null or both non-null); never silently overwrite one with the other | Approved |
| **D-07** | Historical records | Recurring-item edits affect **future** occurrences only; historical actual transactions remain unchanged | Approved |
| **D-08** | Credit cards | (1) **Ordinary card purchase** → immediate `EXPENSE` (Spending KPI); (2) **EMI-financed purchase** → original offset from **both** Spending KPI and card balance, monthly billed installments recognized as `EXPENSE` (Section 7); (3) **Card bill settlement** → `PAIRED` `TRANSFER` (excluded from Spending KPI) | Approved |
| **D-09** | Multi-currency | INR-only UI & calculations for Core v1, with explicit `currencyCode` stored across monetary entities | Approved |
| **D-10** | Emergency fund cardinality | At most **one active `EMERGENCY_FUND` goal** (enforced in domain layer); archived/closed history preserved | Approved |
| **D-11** | Non-card liability payment | Distinct `Transaction.type = LIABILITY_PAYMENT` (`OUTFLOW`, reduces liquid cash, excluded from consumption Spending KPI, satisfies non-card `LIABILITY` occurrences; principal/interest split out of Core v1) | Approved |
| **D-12** | Planned transfers | First-class `PlannedTransfer` entity for recurring/scheduled account-to-account moves (e.g., `BANK → CREDIT_CARD` bill settlements) | Approved |
| **D-13** | Account archival guard (`DEF-DOM-110`) | **Block archiving** any `Account` (`BANK`/`CASH`/`WALLET`/`CREDIT_CARD`) unless **`calculatedBalance(a) == 0L`**, zero active `ACCOUNT_LINKED` goal allocations exist, zero active plan references exist, and zero unsettled occurrences (`EXPECTED`, `PARTIAL`, or `SKIPPED`) depend on it. Historical balances remain preserved after archival. | Approved |

---

## 1. Domain Glossary & Definitions

| Term | Exact Domain Definition |
| :--- | :--- |
| **Total Liquid Cash** | Exact signed sum of active `BANK`, `CASH`, and `WALLET` account balances: $\sum_{a \in \text{active } \{\text{BANK},\text{CASH},\text{WALLET}\}} \text{calculatedBalance}(a)$. Negative `BANK` overdraft balances net downward. Excludes unused credit limits. |
| **Total Overdraft** | Reported separately as $\sum \lvert\text{calculatedBalance}(a)\rvert$ for active `BANK` accounts where `calculatedBalance(a) < 0`. |
| **Credit Limit** | Maximum borrowing capacity on a `CREDIT_CARD` (`creditLimitPaise`). **Never** counted as cash or spendable assets. |
| **Available Credit (Calculated)** | `(creditLimitPaise ?: 0) + calculatedBalance(a)` for a `CREDIT_CARD` (only when `creditLimitPaise != null`). Can be `< 0` (over-limit) or `> creditLimitPaise` (overpaid). Distinct from **Issuer-Reported Available Credit** (`reportedAvailableCreditPaise?`). |
| **Credit-Card Debt Owed** | $\sum \lvert\text{calculatedBalance}(a)\rvert$ for active `CREDIT_CARD` accounts where `calculatedBalance(a) < 0`. Represented **exclusively** by `Account(type = CREDIT_CARD)`. |
| **Non-Card Liability** | Non-revolving installment/loan obligation (`EMI`, `PERSONAL_LOAN`, `BORROWING`, `OTHER`) with `linkedAccountId == null`. |
| **Card EMI Liability** | `Liability(type = EMI)` with `linkedAccountId` pointing to an active `CREDIT_CARD`. Generates `CARD_EMI_CHARGE` occurrences; never generates `LIABILITY_DIRECT_PAYMENT`. |
| **Opening Balance Cutoff** | Exact UTC instant (`openingBalanceCutoffAt: Instant`) paired with `openingBalanceZoneId`. Only posted transactions with `occurredAt > openingBalanceCutoffAt` contribute to calculated balance. |
| **Calculated Balance (Current)** | `openingBalancePaise` + sum of `signedEffect(t)` for all posted transactions assigned to account $a$ with `occurredAt > openingBalanceCutoffAt`. Sole authoritative operational balance. |
| **Calculated Balance At Instant (`t_c`)** | `openingBalancePaise` + sum of `signedEffect(t)` for all posted transactions assigned to account $a$ with `openingBalanceCutoffAt < occurredAt <= t_c`. Used for historical reconciliation drift. |
| **Effective Transaction Amount** | For a posted transaction $t$: `t.amountPaise - sum(posted REVERSAL(t).amountPaise)`. Governs remaining reconciliation allocation capacity (`DEF-DOM-051`, `DEF-DOM-057`). |
| **Confirmed Balance Snapshot** | User-verified balance (`confirmedBalancePaise` + `confirmedAt: Instant`, always both null or both non-null), stored independently from calculated balance. |
| **Reconciliation Drift** | `confirmedBalancePaise - calculatedBalanceAt(a, confirmedAt)`. |
| **Total Account-Linked Allocations** | Sum of `allocatedPaise` across all `ACCOUNT_LINKED` allocations belonging to **all active goals** (`GENERAL` and `EMERGENCY_FUND`), excluding `ARCHIVED` and `COMPLETED` goals. |
| **Emergency Fund Allocated** | Goal-progress metric: sum of `ACCOUNT_LINKED` + `EXTERNAL_TRACKED` allocations on the single active `EMERGENCY_FUND` goal. |
| **Protected Reserve** | The `ACCOUNT_LINKED` subset of `Emergency Fund Allocated` (reported separately for emergency protection). |
| **Free Spendable Cash** | $\text{Total Liquid Cash} - \text{Total Account-Linked Allocations}$. |
| **Scheduled Remaining Payments** | `installmentPaise × remainingInstallments`. Total future expected cash outflow—**never** labeled "outstanding principal." |
| **Outstanding Principal Snapshot** | User-entered informational snapshot (`outstandingPaise`) from a lender statement. |

---

## 2. Entity Catalogue (12 Conceptual Entities)

Pure domain entities—no Room annotations, SQL types, or framework dependencies.

| # | Entity | Purpose | Key Attributes |
| :---: | :--- | :--- | :--- |
| 1 | **`UserProfile`** | Identity, default currency, timezone & preferences | `id`, `displayName`, `defaultCurrency` (`"INR"`), `financialZoneId` *(IANA zone, e.g., `"Asia/Kolkata"`; sole authority for `today`, overdue checks, effective dates, and date-only inputs — **`DEF-DOM-153`**)*, `createdAt` |
| 2 | **`Account`** | First-class container of liquid cash or revolving card debt | `id`, `name`, `type` (`BANK`/`CASH`/`WALLET`/`CREDIT_CARD`), `providerName?`, `currencyCode`, `openingBalancePaise`, `openingBalanceCutoffAt: Instant`, `openingBalanceZoneId`, `confirmedBalancePaise?`, `confirmedAt?` *(both null or both non-null; **`confirmedAt >= openingBalanceCutoffAt` — `DEF-DOM-088`**)*, `creditLimitPaise?` (card only), `reportedAvailableCreditPaise?` (card only), `reportedAvailableCreditAt?`, `accountHint?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 3 | **`PlannedIncome`** | Scheduled recurring or one-off expected inflow | `id`, `name`, `amountPaise`, `currencyCode`, `frequency` (`ONCE`/`WEEKLY`/`BIWEEKLY`/`MONTHLY`/`QUARTERLY`/`YEARLY` — **`DEF-DOM-081`**), `anchorDate`, `anchorDay` *(`== anchorDate.dayOfMonth`)*, `anchorMonth?` *(`== anchorDate.monthValue` iff `YEARLY`, else `null`)*, `scheduleVersion` (starts `1`), `effectiveFromDate`, `effectiveEndDate?`, `targetAccountId?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 4 | **`Liability`** | Non-revolving debt/installment obligation | `id`, `name`, `type` (`EMI`/`PERSONAL_LOAN`/`BORROWING`/`OTHER`), `frequency` (`ONCE`/`WEEKLY`/`BIWEEKLY`/`MONTHLY`/`QUARTERLY`/`YEARLY`; **card EMI `linkedAccountId != null` strictly restricted to `MONTHLY` — `DEF-DOM-087`**), `linkedAccountId?` *(**requires `type == EMI`** and active `CREDIT_CARD`; strictly `null` for non-`EMI` & non-card — **`DEF-DOM-113`**)*, `paymentAccountId?` *(liquid settlement account for **non-card** liabilities only; **strictly `null` when `linkedAccountId != null` — `DEF-DOM-091`**)*, `outstandingPaise?` *(info only)*, `annualInterestRateBps?` *(info only)*, `installmentPaise`, `remainingInstallments` *(**read-only derived** count of unsettled `EXPECTED`/`PARTIAL`/`SKIPPED` occurrences; never directly edited — **`DEF-DOM-078`**)*, `nextDueDate?` *(**read-only derived** earliest outstanding **contractual** due date across `EXPECTED`/`PARTIAL`/`SKIPPED`; never directly edited — **`DEF-DOM-078`**)*, `anchorDate`, `anchorDay` *(`== anchorDate.dayOfMonth`)*, `anchorMonth?` *(`== anchorDate.monthValue` iff `YEARLY`, else `null`)*, `scheduleVersion` (starts `1`), `effectiveFromDate`, `effectiveEndDate?`, `createdAt`, `archivedAt?`, `currencyCode`, `status` (`ACTIVE`/`ARCHIVED`) |
| 5 | **`PlannedExpense`** | Scheduled recurring or one-off non-debt outflow | `id`, `name`, `category`, `amountPaise`, `currencyCode`, `frequency` (`ONCE`/`WEEKLY`/`BIWEEKLY`/`MONTHLY`/`QUARTERLY`/`YEARLY` — **`DEF-DOM-081`**), `anchorDate`, `anchorDay` *(`== anchorDate.dayOfMonth`)*, `anchorMonth?` *(`== anchorDate.monthValue` iff `YEARLY`, else `null`)*, `scheduleVersion` (starts `1`), `effectiveFromDate`, `effectiveEndDate?`, `sourceAccountId?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 6 | **`PlannedTransfer`** | Scheduled recurring or one-off account-to-account transfer | `id`, `name`, `sourceAccountId`, `destinationAccountId`, `amountPaise`, `currencyCode`, `frequency` (`ONCE`/`WEEKLY`/`BIWEEKLY`/`MONTHLY`/`QUARTERLY`/`YEARLY` — **`DEF-DOM-081`**), `anchorDate`, `anchorDay` *(`== anchorDate.dayOfMonth`)*, `anchorMonth?` *(`== anchorDate.monthValue` iff `YEARLY`, else `null`)*, `scheduleVersion` (starts `1`), `effectiveFromDate`, `effectiveEndDate?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 7 | **`PlannedOccurrence`** | Single expected instance of a planned item | `id`, `planType` (`INCOME`/`LIABILITY`/`EXPENSE`/`TRANSFER`), `planId`, `contractualSequence?` *(plan-wide monotonic `0, 1, 2, ...` for **`LIABILITY` only**; `null` for other plan types — **`DEF-DOM-123`**)*, `recurrenceIndex` *(**schedule-local** `k >= 0` used in recurrence formula against snapshot `anchorDate` — **`DEF-DOM-123`**)*, `dueDate`, `expectedAmountPaise`, `currencyCode`, `accountingRole` (`INCOME_INFLOW`/`EXPENSE_OUTFLOW`/`LIABILITY_DIRECT_PAYMENT`/`CARD_EMI_CHARGE`/`PLANNED_TRANSFER`), `sourceAccountId?` *(**immutable version snapshot**)*, `destinationAccountId?` *(**immutable version snapshot**)*, `status` (`EXPECTED`/`PARTIAL`/`MATCHED`/`SKIPPED`/`CANCELLED`), `scheduleVersion` |
| 8 | **`Transaction`** | Real financial event (actual ledger entry) | `id`, `accountId?` *(`null` iff `UNASSIGNED_ACCOUNT`)*, `assignmentStatus` (`ASSIGNED`/`UNASSIGNED_ACCOUNT`), `type` (`INCOME`/`EXPENSE`/`LIABILITY_PAYMENT`/`TRANSFER`/`REFUND`/`REVERSAL`/`ADJUSTMENT`), `direction` (`INFLOW`/`OUTFLOW`), `amountPaise`, `currencyCode`, `category`, `merchant?`, `paymentRail?`, `accountHint?`, `occurredAt: Instant`, `occurredZoneId`, `source` (`MANUAL`/`BANK_SMS`), `sourceMessageId?`, `confidence`, `reviewed`, `excludedFromSpending` (`Boolean`, default `false`), `emiConversionLiabilityId?` *(non-null for valid converted original card purchase)*, `emiConversionMode?` *(`ISSUER_REVERSAL`/`MANUAL_RECLASSIFICATION`; non-null iff `emiConversionLiabilityId != null`)*, `emiConversionReversalTransactionId?` *(required iff `emiConversionMode == ISSUER_REVERSAL`; `null` otherwise — **`DEF-DOM-074`**)*, `emiChargeLiabilityId?` *(only on monthly card EMI `EXPENSE`)*, `conversionSourceTransactionId?` *(only on offsetting `ADJUSTMENT` for Case B EMI conversion)*, `originalTransactionId?` *(for `REFUND`/`REVERSAL`)*, `transferGroupId?` *(for `TRANSFER`)*, `transferStatus?` (`PENDING_PAIR`/`PAIRED`/`REVIEW_REQUIRED`/`CANCELLED`), `correctionGroupId?` *(for paired transfer `REVERSAL` legs)*, `reversesTransferGroupId?` *(refs posted `PAIRED` `transferGroupId` only)*, `status` (`POSTED`/`DELETED_SOFT`) |
| 9 | **`ReconciliationLink`** | Explicit N:M bridge between actuals and occurrences (`DEF-DOM-050`, `DEF-DOM-065`) | `id`, `transactionId?` *(for `INCOME`/`EXPENSE`/`LIABILITY_PAYMENT`)*, `transferGroupId?` *(posted `PAIRED` transfer group only, for `PLANNED_TRANSFER`)*, **strict XOR required: `(transactionId != null) ⊕ (transferGroupId != null)`** *(never both null, never both non-null)*, `occurrenceId`, `allocatedAmountPaise` *(`> 0`)*, `matchType` (`AUTO_SUGGESTED`/`MANUAL_CONFIRMED`), `status` (`PENDING_CONFIRMATION`/`CONFIRMED`/`VOIDED`), `confirmedAt?` *(required iff `CONFIRMED`; preserved if voided after confirmation)*, `notes?` |
| 10 | **`FinancialGoal`** | Savings or emergency-fund target (`D-02`, `D-10`) | `id`, `name`, `goalType` (`GENERAL`/`EMERGENCY_FUND`), `targetPaise`, `currencyCode`, `targetDate?`, `priority`, `status` (`ACTIVE`/`COMPLETED`/`ARCHIVED`) |
| 11 | **`GoalAllocation`** | Tracks funded progress for a goal | `id`, `goalId`, `allocationMode` (`ACCOUNT_LINKED`/`EXTERNAL_TRACKED`), `accountId?` *(required iff `ACCOUNT_LINKED`; `null` iff `EXTERNAL_TRACKED`)*, `allocatedPaise` *(`>= 0`)*, `currencyCode`, `externalLabel?`, `externalAttestedAt?` *(required for `EXTERNAL_TRACKED`; editable/withdrawable)*, `updatedAt` |
| 12 | **`ScheduleVersionSnapshot`** | **Strictly immutable** historical configuration of a plan version | `planType`, `planId`, `scheduleVersion` *(composite identity)*, `amountPaise` *(or `installmentPaise` for `LIABILITY`)*, `category?` *(required iff `planType == EXPENSE`; `null` otherwise)*, `currencyCode`, `frequency`, `anchorDate`, `anchorDay`, `anchorMonth?`, `effectiveFromDate` *(immutable start; end boundary derived)*, `generationEnabled` *(`Boolean`, default `true`; `false` on Case 1 reduction snapshots)*, `startLocalRecurrenceIndex` *(`Int`, default `0` — **`DEF-DOM-147`**)*, `authorizedNewCount?` *(`Int?`, required `>= 0` for `LIABILITY` — `0` when `generationEnabled == false`; `null` for unbounded non-liability plans — **`DEF-DOM-147`**)*, `sourceAccountId?`, `destinationAccountId?`, `linkedAccountId?`, `paymentAccountId?`, `accountingRole` *(computed via `resolveAccountingRole`, immutable)*, `createdAt` |

### 2.1 Monetary Positivity & Sign Constraints

| Field | Permitted Range | Rationale |
| :--- | :---: | :--- |
| `Transaction.amountPaise` | `> 0` | Direction is encoded separately in `direction` (`INFLOW`/`OUTFLOW`) |
| `PlannedIncome.amountPaise` | `> 0` | Zero-value income schedule is invalid |
| `Liability.installmentPaise` | `> 0` | Zero-value installment schedule is invalid |
| `PlannedExpense.amountPaise` | `> 0` | Zero-value expense schedule is invalid |
| `PlannedTransfer.amountPaise` | `> 0` | Zero-value transfer schedule is invalid |
| `PlannedOccurrence.expectedAmountPaise` | `> 0` | Derived from positive schedule amount |
| `ReconciliationLink.allocatedAmountPaise` | `> 0` | Zero-value link has no meaning |
| `FinancialGoal.targetPaise` | `> 0` | Target must be positive |
| `GoalAllocation.allocatedPaise` | `>= 0` | Allows explicit `0` allocation record before funding |
| `Account.creditLimitPaise?`, `Liability.outstandingPaise?` | `>= 0` | Informational / limit magnitudes |
| `Account.openingBalancePaise`, `confirmedBalancePaise?`, `reportedAvailableCreditPaise?` | Signed (`BANK`/`CREDIT_CARD`); `>= 0` (`CASH`/`WALLET`) | Allows overdraft on `BANK`, debt / over-limit on `CREDIT_CARD` |
| `Liability.annualInterestRateBps?` | `>= 0` | Basis points (`0` = no-cost EMI) |
| `Liability.remainingInstallments?` | `>= 0` | `0` = paid off (no future occurrences generated) |

---

## 3. Entity Relationships & Account-Reference Rules

```mermaid
erDiagram
    UserProfile ||--o{ Account : owns
    UserProfile ||--o{ FinancialGoal : tracks
    Account ||--o{ Transaction : "posts (optional if unassigned)"
    Account ||--o{ GoalAllocation : "earmarks (ACCOUNT_LINKED only)"
    Account ||--o{ Liability : "linked card EMI / payment ref"
    Account ||--o{ PlannedTransfer : "source / destination"
    FinancialGoal ||--o{ GoalAllocation : "funded_by (parent status controls activity)"
    PlannedIncome ||--|{ ScheduleVersionSnapshot : "1..N immutable versions"
    Liability ||--|{ ScheduleVersionSnapshot : "1..N immutable versions"
    PlannedExpense ||--|{ ScheduleVersionSnapshot : "1..N immutable versions"
    PlannedTransfer ||--|{ ScheduleVersionSnapshot : "1..N immutable versions"
    ScheduleVersionSnapshot ||--o{ PlannedOccurrence : "(planType, planId, scheduleVersion)"
    Transaction ||--o{ ReconciliationLink : "transactionId (non-transfer)"
    PlannedOccurrence ||--o{ ReconciliationLink : "satisfied_by (cap <= expected)"
    Transaction ||--o{ Transaction : "originalTransactionId (REFUND/REVERSAL)"
    Liability ||--o{ Transaction : "emiChargeLiabilityId / emiConversionLiabilityId"
```

### Account-Reference Type Constraints & Unified Archival Guard (`DEF-DOM-056`)

| Reference Field | Permitted `Account.type` | Behavior When Attempting to Archive Account (`D-13`, `DEF-DOM-056`) |
| :--- | :--- | :--- |
| `PlannedIncome.targetAccountId` | `BANK`, `CASH`, `WALLET` | **Archival blocked** while any `ACTIVE` plan or **any unsettled** occurrence (`EXPECTED`, `PARTIAL`, or `SKIPPED`) references this account (`DEF-DOM-092`) |
| `PlannedExpense.sourceAccountId` | `BANK`, `CASH`, `WALLET`, `CREDIT_CARD` | Same as above |
| `Liability.linkedAccountId` | **`CREDIT_CARD` only** *(**requires `type == EMI`**; strictly `null` for non-`EMI` & non-card — **`DEF-DOM-113`**)* | **Archival blocked** while active card EMI or **any unsettled** `CARD_EMI_CHARGE` occurrence references it (`DEF-DOM-092`) |
| `Liability.paymentAccountId` | `BANK`, `CASH`, `WALLET` *(non-card liabilities only; strictly `null` for card EMI — **`DEF-DOM-091`**)* | **Archival blocked** while active liability or **any unsettled** `LIABILITY_DIRECT_PAYMENT` occurrence references it (`DEF-DOM-092`) |
| `PlannedTransfer.sourceAccountId` / `destinationAccountId` | Any active account (`source != destination`) | **Archival blocked** while active `PlannedTransfer` or **any unsettled** `PLANNED_TRANSFER` occurrence references either endpoint (`DEF-DOM-092`) |
| `GoalAllocation.accountId` (`ACCOUNT_LINKED`) | `BANK`, `CASH`, `WALLET` | **Archival blocked** while any active goal holds an active allocation on that account (`D-13`) |
| `Transaction.accountId` | Any account | New manual posts to `ARCHIVED` accounts **blocked**; historical transactions untouched; **delayed SMS imports matching an archived account hint MUST stay `UNASSIGNED_ACCOUNT` (`signedEffect = 0`, warning *"Matched archived account — reopen or reassign"*) so an archived account's balance never becomes non-zero (`DEF-DOM-140`)** |

### Account Closure & Zero-Balance Archival Rule (`DEF-DOM-100`)
- **Mandatory Zero-Balance Prerequisite:** Archiving **any** `Account` (`BANK`, `CASH`, `WALLET`, or `CREDIT_CARD`) is **blocked** unless **`calculatedBalance(a) == 0L`** (in addition to zero active `ACCOUNT_LINKED` allocations, zero `ACTIVE` plans, and zero unsettled occurrences `EXPECTED`/`PARTIAL`/`SKIPPED`).
- **Historical & Settled References Permitted (`DEF-DOM-120`):** Historical `ScheduleVersionSnapshot`s, `MATCHED` occurrences, and `CANCELLED` occurrences **may permanently retain references to `ARCHIVED` accounts** without blocking archival. Only `ACTIVE` plans and unsettled occurrences (`EXPECTED`, `PARTIAL`, `SKIPPED`) block archival.
- **Non-Zero Positive Balance (`BANK`/`CASH`/`WALLET`):** Must first be moved out via a closure `PAIRED` `TRANSFER` to another active account or an explicit `ADJUSTMENT`.
- **Non-Zero Debt (`CREDIT_CARD`, `balance < 0`):** Must first be settled via a `PAIRED` `TRANSFER` (`BANK → CREDIT_CARD`) or an explicit `ADJUSTMENT` (e.g., documented write-off/waiver).
- **Historical Reporting Preserved:** Once archived at `0L`, the account's historical transactions and point-in-time balances (`calculatedBalanceAt(a, t)`) remain fully intact for historical reports—no asset or debt ever vanishes silently from financial totals.

---

## 4. Account & Balance Semantics

### 4.1 Sign Convention & Credit-Card Representation

| Account Type | `balancePaise` Meaning | `0` Means | Positive (`> 0`) Means | Negative (`< 0`) Means |
| :--- | :--- | :--- | :--- | :--- |
| **`BANK`** | Cash owned | Empty | Cash available | **Overdraft** (netted in liquid cash) |
| **`CASH`** | Cash on hand | Empty | Cash available | Manual outflow rejected; SMS-imported outflow accepted with Data-Integrity Warning |
| **`WALLET`** | Stored value | Empty | Balance available | Manual outflow rejected; SMS-imported outflow accepted with Data-Integrity Warning |
| **`CREDIT_CARD`** | Net card position | Zero owed | **Overpaid** credit balance | **Amount owed** (e.g., `-₹12,500` = ₹12,500 due) |

- **Calculated Available Credit** = `(creditLimitPaise ?: 0) + calculatedBalance(a)` (when `creditLimitPaise != null`). May be `< 0` (over-limit) or `> creditLimitPaise` (overpaid).
- **Issuer-Reported Available Credit** (`reportedAvailableCreditPaise?`) is stored separately because pending holds can cause variance.
- Neither credit limit nor available credit enters `Total Liquid Cash` or affordability cash.
- Revolving card debt lives **exclusively** on `Account(type = CREDIT_CARD)`. `LiabilityType` excludes `CREDIT_CARD`.

### 4.2 Opening Balance Cutoff, `signedEffect(t)` & Historical Balance at Instant
- **Formal `signedEffect(t)`:**
  - Returns **`0`** if `t.assignmentStatus == UNASSIGNED_ACCOUNT`, `t.status == DELETED_SOFT`, or `t.transferStatus == CANCELLED`.
  - Otherwise returns **`+t.amountPaise`** for `INFLOW` and **`-t.amountPaise`** for `OUTFLOW`.
- **Current Calculated Balance:**
  $$\text{calculatedBalance}(a) = a.\text{openingBalancePaise} + \sum_{\substack{t \in \text{posted}(a) \\ t.\text{occurredAt} > a.\text{openingBalanceCutoffAt}}} \text{signedEffect}(t)$$
- **Historical Calculated Balance at Instant `t_c` (`DEF-DOM-145`):**
  - Strictly defined **only for `t_c >= a.openingBalanceCutoffAt`** (queries with `t_c < a.openingBalanceCutoffAt` fail with `BalanceUnavailableBeforeCutoff`; never return the later opening balance as historical!).
  $$\text{calculatedBalanceAt}(a, t_c) = a.\text{openingBalancePaise} + \sum_{\substack{t \in \text{posted}(a) \\ a.\text{openingBalanceCutoffAt} < t.\text{occurredAt} \le t_c}} \text{signedEffect}(t)$$
- **Timestamp UX Semantics (`DEF-DOM-096`):**
  - *"Balance right now"* → **`nowInstant`** (current UTC moment; never conflated with end-of-day).
  - *"Balance before date's transactions (start of day)"* → `localDate.atStartOfDay(zoneId).minusNanos(1)`.
  - *"Balance at end of date (after date's transactions)"* → `localDate.plusDays(1).atStartOfDay(zoneId).minusNanos(1)`.
  - Date-only manual transactions (no time entered) default to `12:00` local time.

### 4.3 Authoritative Balance Policy & Reconciliation Drift
- **`calculatedBalance` is the sole authoritative operational balance** across `Total Liquid Cash`, `Free Spendable Cash`, allocation caps, warnings, and `ForecastEngine` opening balance.
- `confirmedBalancePaise` and `confirmedAt` are **always both null or both non-null**, with **`confirmedAt >= openingBalanceCutoffAt` (`DEF-DOM-088`)**, stored independently from `openingBalancePaise` and `calculatedBalance`.
- **Exact Historical Drift:** `drift = confirmedBalancePaise - calculatedBalanceAt(a, confirmedAt)`.

### 4.4 Total Liquid Cash, Free Spendable Cash & Credit-Card Flows
- $\text{Total Liquid Cash} = \sum_{a \in \text{active } \{\text{BANK},\text{CASH},\text{WALLET}\}} \text{calculatedBalance}(a)$
- $\text{Total Account-Linked Allocations} = \sum_{g \in \text{ACTIVE goals},\; \text{mode} = \text{ACCOUNT\_LINKED}} \text{alloc.allocatedPaise}$
- $\text{Free Spendable Cash} = \text{Total Liquid Cash} - \text{Total Account-Linked Allocations}$
- **Three Credit-Card Event Rules (`D-08`):**
  1. **Ordinary card purchase:** `EXPENSE` (`OUTFLOW`) on `CREDIT_CARD` → Spending KPI `+`, signed card balance more negative.
  2. **EMI-financed card purchase:** Original full purchase offset in **both** Spending KPI and card balance (Section 7); monthly billed EMI charges (`EXPENSE`, `OUTFLOW`, `emiChargeLiabilityId`) are the sole Spending KPI events.
  3. **Card bill settlement:** `PAIRED` `TRANSFER` (`OUTFLOW` from `BANK`, `INFLOW` to `CREDIT_CARD`) → **zero** Spending KPI impact, reduces liquid cash and card debt owed simultaneously.

---

## 5. Planned vs. Actual Cash-Flow Lifecycle, Recurrence & Versioning

```mermaid
stateDiagram-v2
    [*] --> EXPECTED : Plan generates occurrence
    EXPECTED --> PARTIAL : 0 < confirmedAlloc < expected
    EXPECTED --> MATCHED : confirmedAlloc == expected
    PARTIAL --> MATCHED : confirmedAlloc == expected
    MATCHED --> PARTIAL : Link voided/reduced (0 < alloc < expected)
    MATCHED --> EXPECTED : All links voided (alloc == 0)
    PARTIAL --> EXPECTED : All links voided (alloc == 0)
    EXPECTED --> SKIPPED : User skips single occurrence
    SKIPPED --> EXPECTED : User reopens skipped occurrence
    EXPECTED --> CANCELLED : Schedule edited / archived (future only)
```

### 5.1 Authoritative `resolveAccountingRole`, `planType × accountingRole` & Forecast Impact (`DEF-DOM-102`, `DEF-DOM-106`)

**Authoritative Role-Resolution Function (`DEF-DOM-102`):**
```text
resolveAccountingRole(planType, snapshot):
  INCOME    → INCOME_INFLOW
  EXPENSE   → EXPENSE_OUTFLOW
  TRANSFER  → PLANNED_TRANSFER
  LIABILITY → if (snapshot.linkedAccountId != null) {
                require(parent.type == EMI) // DEF-DOM-113
                CARD_EMI_CHARGE
              } else {
                LIABILITY_DIRECT_PAYMENT
              }
```
The resolved `accountingRole` is stored immutably on each `ScheduleVersionSnapshot` when that version is created. Changing `Liability.linkedAccountId` always creates a new `ScheduleVersionSnapshot` without altering historical versions or occurrences.

For every `CARD_EMI_CHARGE` occurrence, **`occ.expectedAmountPaise == snapshot(planType, planId, occ.scheduleVersion).installmentPaise`** (`DEF-DOM-106`).

| `PlannedOccurrence.planType` | Permitted `accountingRole` | `sourceAccountId` | `destinationAccountId` | Forecast Impact |
| :--- | :--- | :---: | :---: | :--- |
| **`INCOME`** | `INCOME_INFLOW` | `null` | Optional (`targetAccountId`) | Projected liquid cash `+` |
| **`EXPENSE`** | `EXPENSE_OUTFLOW` | Optional (`sourceAccountId`) | `null` | Projected liquid cash `-` (or card debt owed increases if card) |
| **`LIABILITY`** (non-card, `linkedAccountId == null`) | `LIABILITY_DIRECT_PAYMENT` | Optional (`paymentAccountId`) | `null` | Projected liquid cash `-` (not Spending KPI) |
| **`LIABILITY`** (card EMI, `linkedAccountId != null`) | `CARD_EMI_CHARGE` | `null` | **Required** (`linkedAccountId`, `CREDIT_CARD`) | **Debt owed increases** (signed card balance becomes **more negative**); never projected as direct liquid cash `-` |
| **`TRANSFER`** | `PLANNED_TRANSFER` | **Required** | **Required** (`source != dest`) | Moves projected balance `source → dest`; liquid cash changes iff only one endpoint is liquid; **zero** Income/Spending KPI |

### 5.2 Deterministic Recurrence Anchoring & Liability Installment Lifecycle (`DEF-DOM-060`, `DEF-DOM-061`, `DEF-DOM-066`, `DEF-DOM-067`, `DEF-DOM-070`)
- **Immutable Recurrence Anchor & Consistency (`DEF-DOM-061`, `DEF-DOM-070` — applies to ALL 4 plan entities):**
  - Every recurring plan stores `anchorDate`, `anchorDay`, and `anchorMonth?` with strict consistency rules:
    - **`anchorDay == anchorDate.dayOfMonth`** (always derived from `anchorDate`, never independent).
    - For `YEARLY`: **`anchorMonth == anchorDate.monthValue`**.
    - For non-`YEARLY` (`WEEKLY`/`BIWEEKLY`/`MONTHLY`/`QUARTERLY`): **`anchorMonth == null`**.
  - A new `scheduleVersion` may establish a new `anchorDate` (updating `anchorDay`/`anchorMonth` together); historical occurrences retain their original dates and `scheduleVersion`.
  - Occurrence index $k \ge 0$ is **always** computed from the original anchor — **never** iteratively from the previous clamped occurrence:
    - **`ONCE` (`DEF-DOM-081`, `DEF-DOM-130`, `DEF-DOM-142`):** generates **exactly 1** occurrence (`k = 0`) on `anchorDate`. Rescheduling a **future** `EXPECTED` occurrence (`dueDate >= effectiveFromDate`, no `CONFIRMED` links) increments `scheduleVersion`, cancels the old `EXPECTED` occurrence, and creates the new one. An **overdue** `ONCE` `EXPECTED` occurrence (`dueDate < effectiveFromDate`) **cannot** be silently replaced by an ordinary reschedule (`DEF-DOM-130`)—the user must explicitly cancel/skip/resolve it first, preserving its original historical identity. **Explicitly skipping or cancelling an `ONCE` occurrence with `PENDING_CONFIRMATION` links atomically marks those pending links `VOIDED` (`confirmedAt = null`, `DEF-DOM-142`).**
    - `WEEKLY` / `BIWEEKLY`: `anchorDate.plusDays(7L * k)` / `anchorDate.plusDays(14L * k)`.
    - `MONTHLY`: `YearMonth.from(anchorDate).plusMonths(k).atDay(min(anchorDay, targetMonth.lengthOfMonth()))`.
    - `QUARTERLY`: `YearMonth.from(anchorDate).plusMonths(3L * k).atDay(min(anchorDay, targetMonth.lengthOfMonth()))`.
    - `YEARLY`: `YearMonth.of(anchorDate.year + k, anchorMonth).atDay(min(anchorDay, targetMonth.lengthOfMonth()))`.
- **Effective-Date Boundaries, Derived End Boundary, Snapshot Immutability & Cross-Version Uniqueness (`DEF-DOM-086`, `DEF-DOM-094`, `DEF-DOM-095`, `DEF-DOM-097`, `DEF-DOM-104`, `DEF-DOM-108`, `DEF-DOM-109`):**
  - **Derived Effective End Boundary (`DEF-DOM-109`):** `ScheduleVersionSnapshot` stores **only** immutable `effectiveFromDate` (never mutated). Version $v$'s effective end date (exclusive) is **derived** as:
    - `nextVersion.effectiveFromDate` if a newer version `v + 1` exists;
    - Else the parent plan's current `effectiveEndDate` (e.g., set on archival);
    - Else unbounded (`null`).
  - **Interval validity (`DEF-DOM-104`, `DEF-DOM-127`, `DEF-DOM-131`, `DEF-DOM-137`):** For **active/generating** versions, strictly require **`effectiveEndDate == null || effectiveEndDate > effectiveFromDate`** (`InvalidEffectiveInterval`). **Same-day archival exception (`DEF-DOM-127`, `DEF-DOM-131`, `DEF-DOM-137`):** A plan created and archived on the same date (`archiveDate == effectiveFromDate`) is permitted as a valid terminal archive state `[d, d)` **iff zero `MATCHED`, `PARTIAL`, or `SKIPPED` occurrences exist**. Any cancellation-eligible future `EXPECTED` occurrences on/after `d` are atomically cancelled (voiding pending links). Any pre-existing **overdue** `EXPECTED` occurrence (`dueDate < d`) remains valid under its original snapshot, remains counted in `remainingInstallments`/`nextDueDate`, and continues blocking account archival until resolved (`DEF-DOM-137`). Replacing an active schedule version requires `effectiveFromDate > maxHistoricalConfirmedDueDate`.
  - **Generation Eligibility vs. Existing-Occurrence Validity (`DEF-DOM-122`):** For all 4 plan types, the half-open interval **`v.effectiveFromDate <= computedDueDate(anchorDate, k) < derivedEndDate(v)`** governs **ONLY whether a *new* occurrence may be generated** under snapshot `v`. **Already-created occurrences** (`MATCHED`, `PARTIAL`, `SKIPPED`, or surviving `EXPECTED` occurrences retained by an adjustment) **remain permanently valid** under their generating `ScheduleVersionSnapshot`, even when their `dueDate >= derivedEndDate(v)`.
  - **Immutable Account & Category Snapshots (`DEF-DOM-097`, `DEF-DOM-111`):** `PlannedOccurrence` resolves `sourceAccountId`, `destinationAccountId`, and `category` (for `EXPENSE`) from its generating `ScheduleVersionSnapshot`.
  - **Within-Version & Cross-Version Uniqueness (`DEF-DOM-094`, `DEF-DOM-108`, `DEF-DOM-118`, `DEF-DOM-119`, `DEF-DOM-123`):**
    1. **Dual Identity Separation (`DEF-DOM-123`):**
       - **`contractualSequence`** (`LIABILITY` only): plan-wide, monotonically increasing contractual installment number (`0, 1, 2, ...`) across **all** `scheduleVersion`s — strictly unique per `(planType = LIABILITY, planId, contractualSequence)`.
       - **`recurrenceIndex` (`k >= 0`)** (all 4 plan types): **schedule-local** index used solely to compute `dueDate` from snapshot `v`'s `anchorDate` — strictly unique per `(planType, planId, scheduleVersion, recurrenceIndex)`.
    2. **Cross-version collision rule (`DEF-DOM-108`):** Across **all** `scheduleVersion`s for the same `(planType, planId)`, **at most one non-`CANCELLED` occurrence (`status != CANCELLED`) may exist for any `dueDate`**.
    3. **Collision resolution policy (`DEF-DOM-118`):** If a schedule edit (`v → v + 1`) would generate a `dueDate` already occupied by a non-`CANCELLED` occurrence that cannot be cancelled (`CONFIRMED_LINKED`, `MATCHED`, `PARTIAL`, or `SKIPPED`), the entire edit is **atomically rejected** (`OccurrenceDateCollision`, leaving `v` unchanged). Never silently skip a contractual installment.
- **Atomic Creation Contracts for ALL 4 Plan Types (`DEF-DOM-115`, `DEF-DOM-117`, `DEF-DOM-124`, `DEF-DOM-128`):**
  - **`Create Liability(...)`:** Validates `initialInstallmentCount >= 1`, `installmentPaise > 0`, card EMI rules (`linkedAccountId != null ⇒ type == EMI && frequency == MONTHLY && paymentAccountId == null`), and **`frequency == ONCE ⇒ initialInstallmentCount == 1` (`DEF-DOM-128`, rejected otherwise with `OnceLiabilityMustHaveSingleInstallment`)**. Atomically creates:
    1. `Liability` (`scheduleVersion = 1`, `anchorDate = firstDueDate`, `effectiveFromDate = firstDueDate`).
    2. `ScheduleVersionSnapshot(LIABILITY, id, 1)` initialized explicitly with **`startLocalRecurrenceIndex = 0`**, **`authorizedNewCount = initialInstallmentCount`**, and **`generationEnabled = true` (`DEF-DOM-165`)**.
    3. **All `initialInstallmentCount` contractual `PlannedOccurrence` rows** eagerly (`contractualSequence = 0 .. N-1`, `recurrenceIndex = 0 .. N-1`). Forecast UI independently limits how many months/occurrences are displayed.
  - **`Create PlannedIncome / Create PlannedExpense / Create PlannedTransfer` (`DEF-DOM-124`):** Atomically creates the parent plan (`scheduleVersion = 1`, `effectiveFromDate = anchorDate`) + immutable `ScheduleVersionSnapshot(1)`.
    - If `frequency == ONCE`: **eagerly** creates its single `recurrenceIndex = 0` occurrence at creation.
    - If recurring: occurrences are **lazily materialized idempotently** on demand for any requested forecast/reconciliation horizon `[effectiveFromDate, horizonEnd]` (including any missed overdue dates inside that active interval after app inactivity, strictly `< derivedEndDate`). Re-running generation preserves existing occurrences without duplicating.
  - **Partial Reconciliation Account Attribution (`DEF-DOM-093`):** For a `PARTIAL` occurrence, confirmed actual allocations stay permanently attributed to the **actual transaction's account**, while the remaining forecast amount (`expected - confirmedAlloc`) stays attributed to the **occurrence's immutable snapshot account** from its generating schedule version.
- **Card EMI Recurrence Restriction (`DEF-DOM-087`):** A **Card EMI Liability** (`linkedAccountId != null`) is strictly restricted to **`frequency == MONTHLY`**. Non-card liabilities (`linkedAccountId == null`) retain all frequencies (`ONCE`/`WEEKLY`/`BIWEEKLY`/`MONTHLY`/`QUARTERLY`/`YEARLY`).
- **Skipped Liability Installment Forecast Re-Entry Policy (`DEF-DOM-066`, `DEF-DOM-080`):**
  - For `INCOME` / `EXPENSE` / `TRANSFER`, `SKIPPED` omits that occurrence from forecast.
  - For **`LIABILITY`**, **`SKIPPED` uses the explicit Manual Reopening Policy (`DEF-DOM-080`):** a `SKIPPED` liability occurrence **remains excluded from forecasting until the user explicitly reopens it (`SKIPPED → EXPECTED`)**, while remaining counted as an unpaid contractual obligation inside `remainingInstallments` and eligible as `nextDueDate`. It never silently reappears in a later month's forecast without explicit user action.
  - Permanently removing an installment (e.g., lender waiver) requires the explicit `Adjust Remaining Installment Schedule` operation below.
- **Single Source of Truth for Liability Installment Settlement (`DEF-DOM-060`, `DEF-DOM-067`):**
  - **`PlannedOccurrence` rows are the sole authoritative state**; `Liability.remainingInstallments` and `Liability.nextDueDate` are **read-only derived values** (never directly edited!):
    1. **Occurrence becomes `MATCHED`:** `remainingInstallments` automatically decrements by `1` (recomputed as count of `EXPECTED` + `PARTIAL` + `SKIPPED` unpaid liability occurrences).
    2. **`nextDueDate` advancement (`DEF-DOM-077`):** Automatically updates to the **earliest due date among all unsettled liability occurrences (`EXPECTED`, `PARTIAL`, and `SKIPPED`)** — representing the earliest outstanding **contractual obligation**, not necessarily the next payment included in the near-term forecast (`null` when `remainingInstallments == 0`).
    3. **`PARTIAL` occurrence:** Counts as `1` unsettled installment and keeps `nextDueDate` on its due date while it is the earliest unsettled occurrence.
    4. **Late payment settling an older occurrence:** Marks the older occurrence `MATCHED`, decrements remaining count by `1`, and advances `nextDueDate` without shifting `anchorDate`.
    5. **Full settlement (`remainingInstallments == 0`):** Stops generating future occurrences automatically (user may archive explicitly).
- **Explicit Domain State Machine — `Adjust Remaining Installment Schedule(targetUnsettledCount, newStartDate?, newFrequency?)` (`DEF-DOM-146`–`DEF-DOM-152`, `DEF-DOM-157`):**
  - Let `today = LocalDate.now(userProfile.financialZoneId)` (`DEF-DOM-153`).
  - Let `P = count(PARTIAL) + count(SKIPPED) + count(overdue EXPECTED where dueDate < today) + count(future EXPECTED with any CONFIRMED link)` (preserved unsettled occurrences).
  - Let `E = count(cancellation-eligible future EXPECTED with dueDate >= today and no CONFIRMED link)`.
  - Let `C = P + E` (current unsettled count) and `T = targetUnsettledCount`.
  - Let `freqChanged = (newFrequency != null && newFrequency != currentSnapshot.frequency)`.
  - **Pre-Mutation Validation Contract (`DEF-DOM-129`, `DEF-DOM-136`, `DEF-DOM-152`):**
    1. Reject with `TargetBelowPreservedFloor` if `T < P`.
    2. Reject if `newFrequency != null && newFrequency == currentSnapshot.frequency` (redundant frequency parameter).
    3. **Card EMI guard (`DEF-DOM-136`):** If `liability.linkedAccountId != null`, require `(newFrequency ?: currentSnapshot.frequency) == MONTHLY`.
    4. **`ONCE` guard (`DEF-DOM-128`):** If `(newFrequency ?: currentSnapshot.frequency) == ONCE`, require `T == 1`.
    5. Reject if `C > 0 && T == 0 && freqChanged` (**Case 4d** — frequency change to zero unsettled installments is invalid; use Case 1 pure reduction).
    6. Reject if `C == 0 && T == 0 && !freqChanged` (**Case 0** — no-op rejected or ignored without incrementing version).
    7. **Reject if `C == 0 && T == 0 && freqChanged` (`FrequencyChangeRequiresPositiveTarget`, `DEF-DOM-160`)** — zero snapshot created, zero mutation.
    8. **Settled `ONCE` guard (`DEF-DOM-164`):** A settled `ONCE` liability (`currentSnapshot.frequency == ONCE && C == 0`) **cannot** be extended again with `frequency == ONCE` (`SettledOnceLiabilityCannotExtend`; create a new liability instead, or supply a recurring `newFrequency`).
    9. **Retained Chronological Boundary for Cases 3 & 4a–4c (`DEF-DOM-163`, `DEF-DOM-168`, `DEF-DOM-169`):**
       - Let **`R`** be **ALL retained non-`CANCELLED` occurrences** (`MATCHED` + `PARTIAL` + `SKIPPED` + overdue `EXPECTED` + future `CONFIRMED`-linked `EXPECTED` — explicitly **including `MATCHED`**).
       - In **Case 3** (`C == 0 && T > 0`) and **Cases 4a–4c**: if `R` is non-empty, require **`newStartDate > max(dueDate in R)`** (reject atomically with `StartDateBeforeLastOccurrence`, zero snapshot created); if `R` is empty, require **`newStartDate >= today`** (in `UserProfile.financialZoneId`).
    10. **Formal `nextLocalIdx` Definition for Case 2 (`DEF-DOM-161`, `DEF-DOM-171`, `DEF-DOM-172`):**
       - Let `s = currentSnapshot` (`anchorDate`, `anchorDay`, `anchorMonth?`, `frequency`).
       - Define **`sameCadenceFamily(s)`** strictly as all snapshots `x` for the same `(planType, planId)` where **`x.anchorDate == s.anchorDate && x.frequency == s.frequency`** (never mixing indices from snapshots with different anchors or frequencies — **`DEF-DOM-171`**).
       - Set **`nextLocalIdx`** to the smallest integer `k >= (max existing local recurrenceIndex across ALL occurrences including CANCELLED generated by snapshots in sameCadenceFamily(s)) + 1` (or `0` if none exist) such that **both**:
         - **`computedDueDate(s.anchorDate, k) > lastOcc.dueDate`**, **AND**
         - **`computedDueDate(s.anchorDate, k) >= effectiveFromDate`** (`effectiveFromDate` defaults to `today` in `financialZoneId` — **`DEF-DOM-172`**).
       - Then validate that the full quota `k ∈ [nextLocalIdx, nextLocalIdx + (T - C) - 1]` fits within `< derivedEndDate(v + 1)` without collision, or reject atomically without partial generation.
    11. **Chronological Sequence & Next ID (`DEF-DOM-134`, `DEF-DOM-151`):**
       - Invariant for all non-`CANCELLED` liability occurrences: `seq_i < seq_j ⇒ dueDate_i < dueDate_j`.
       - **`lastOcc`**: non-`CANCELLED` occurrence with highest `contractualSequence` (and max non-`CANCELLED` `dueDate`).
       - **`nextContractualSequence = max(ALL existing contractualSequence values, INCLUDING CANCELLED) + 1`** (or `0` if none exist). **Never reuse a cancelled sequence number!**
  - **Exhaustive, Mutually Exclusive Decision & Parameter-Validation Table (`DEF-DOM-146`, `DEF-DOM-147`, `DEF-DOM-148`, `DEF-DOM-152`):**

| Case | Mutually Exclusive Predicate | `newStartDate` | `newFrequency` | `generationEnabled` | `authorizedNewCount` | Cancel Eligible `E` | Exact Occurrence Action (`Final = T`) |
| :---: | :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| **0 — No-op** | `T == C && !freqChanged` | **FORBIDDEN** | **FORBIDDEN** | *(unchanged)* | *(unchanged)* | `0` | No version increment; no mutation |
| **1 — Pure reduce** | `0 <= T < C && !freqChanged` | **FORBIDDEN** | **FORBIDDEN** | **`false`** | **`0`** | `C - T` *(latest-first)* | Cancel latest `C - T` eligible future `EXPECTED`; generate `0` new rows |
| **2 — Pure increase** | `0 < C < T && !freqChanged` | **FORBIDDEN** | **FORBIDDEN** | `true` | **`T - C`** | `0` | Preserve all existing; use `currentSnapshot` cadence (`anchorDate`/`anchorDay`/`anchorMonth`); generate `T - C` rows strictly `> lastOcc.dueDate` with `startLocalRecurrenceIndex = nextLocalIdx` |
| **3 — Extend from 0** | `C == 0 && T > 0` *(with or without `newFrequency`)* | **REQUIRED** *(`> maxRetainedDueDate` if `R` non-empty, else `>= today`)* | OPTIONAL | `true` | **`T`** | `0` | `anchorDate = effectiveFromDate = newStartDate`; generate `T` rows (`recurrenceIndex = 0..T-1`, `contractualSequence = nextContractualSequence++`) |
| **4a — Freq change, same count** | `C > 0 && T == C && freqChanged` | **REQUIRED** *(`> maxRetainedDueDate` if `R` non-empty, else `>= today`)* | **REQUIRED** | `true` | **`T - P`** | **ALL `E`** | Cancel all `E` eligible future `EXPECTED` (voiding pending links); generate `T - P` rows from `newStartDate` (`recurrenceIndex = 0..`, `contractualSequence = nextContractualSequence++`); reject atomically on `OccurrenceDateCollision` |
| **4b — Freq change, increase** | `C > 0 && T > C && freqChanged` | **REQUIRED** *(`> maxRetainedDueDate` if `R` non-empty, else `>= today`)* | **REQUIRED** | `true` | **`T - P`** | **ALL `E`** | Same atomic replacement as 4a; `FinalUnsettledCount = P + (T - P) == T` |
| **4c — Freq change, reduce** | `C > 0 && 0 < T < C && freqChanged` | **REQUIRED** *(`> maxRetainedDueDate` if `R` non-empty, else `>= today`)* | **REQUIRED** | `true` | **`T - P`** | **ALL `E`** | Same atomic replacement as 4a; `FinalUnsettledCount = P + (T - P) == T` |
| **4d — Freq change to 0** | `C > 0 && T == 0 && freqChanged` | — | — | — | — | — | **REJECTED** (`InvalidFrequencyChangeToZero`) |

  - **Finite Quota & Interval Generation Rule (`DEF-DOM-147`, `DEF-DOM-166`):** For any `LIABILITY` snapshot `v` with `generationEnabled == true`, the candidate index set is **`k ∈ [startLocalRecurrenceIndex, startLocalRecurrenceIndex + authorizedNewCount - 1]`**. Every candidate `k` **must** satisfy `v.effectiveFromDate <= computedDueDate(v.anchorDate, k) < derivedEndDate(v)` and not collide with any un-cancellable non-`CANCELLED` occurrence. If **any** candidate fails, the **entire operation is rejected atomically** (never silently producing fewer occurrences than `authorizedNewCount`). Re-running generation is idempotent.
  - **Post-condition:** `FinalUnsettledCount == targetUnsettledCount` atomically; recompute derived `remainingInstallments` and `nextDueDate`.
- **Universal Skip Pending-Link Rule (`DEF-DOM-154`):** For **all** plan types, explicitly skipping (`EXPECTED → SKIPPED`) an occurrence with `PENDING_CONFIRMATION` links **atomically marks those pending links `VOIDED` (`confirmedAt = null`)**. Skipping an occurrence with any `CONFIRMED` link is **rejected** (regardless of derived occurrence status — `DEF-DOM-157`).
- **Occurrence Reconciliation State & Cancellation Eligibility (`DEF-DOM-083` — mutually exclusive):**
  - **Reconciliation State (3 mutually exclusive categories):**
    - **`CONFIRMED_LINKED`**: ≥ 1 `CONFIRMED` link.
    - **`PENDING_LINKED`**: 0 `CONFIRMED` links and ≥ 1 `PENDING_CONFIRMATION` link.
    - **`NO_LINKS`**: 0 `CONFIRMED` links and 0 `PENDING_CONFIRMATION` links.
  - **Cancellation Eligibility:** An `EXPECTED` occurrence is eligible for schedule cancellation **iff** its state is `PENDING_LINKED` or `NO_LINKS` (never `CONFIRMED_LINKED`). When a `PENDING_LINKED` occurrence is cancelled, its pending links transition atomically to `VOIDED` (`confirmedAt` remains `null`).

### 5.3 Schedule Versioning, Edit Rules & Separate Archival Termination (`DEF-DOM-078`, `DEF-DOM-111`, `DEF-DOM-116`, `DEF-DOM-149`, `DEF-DOM-150`)
- All 4 plan entities carry `scheduleVersion: Int` starting at `1`.
- Editing **any accounting-affecting field** increments `scheduleVersion` (`v → v + 1`), creates a new immutable `ScheduleVersionSnapshot(v + 1)`, and sets `effectiveFromDate` (defaults to `today` in `userProfile.financialZoneId`): amount/installment, `PlannedExpense.category`, `frequency`, `anchorDate` (updating `anchorDay`/`anchorMonth` together), account references, implicit `accountingRole`, or invoking `Adjust Remaining Installment Schedule`.
- **Ordinary `LIABILITY` Edit Transition Contract (`DEF-DOM-162`, `DEF-DOM-170`):**

| Edited Field | Creates New Snapshot? | Preserved | Action on Eligible Future `EXPECTED` (`E`) | `generationEnabled` / `authorizedNewCount` / `startLocalRecurrenceIndex` |
| :--- | :---: | :--- | :--- | :--- |
| **`installmentPaise`** | Yes (`v + 1`) | `P` (`PARTIAL`/`SKIPPED`/overdue/`CONFIRMED` links) | **In-place date preservation (`DEF-DOM-170`):** Cancel each eligible `old` (voiding pending links) and eagerly create replacement under `v + 1` with **`dueDate = old.dueDate`** (zero schedule shift!), sequential local `recurrenceIndex = 0, 1, ...`, and `contractualSequence = nextContractualSequence++`. Keep `anchorDate`/`anchorDay`/`anchorMonth` unchanged on `v + 1` (preserving cadence for future Case 2 extensions). **Reject atomically (`InterleavedRetainedOccurrence`)** if **any retained occurrence in `R`** (`MATCHED`, `PARTIAL`, `SKIPPED`, or `CONFIRMED`-linked `EXPECTED`) has `dueDate > minReplacedDueDate`. | **`false` / `0` / `0`** *(eager in-place replacements complete)* |
| **`paymentAccountId`** (non-card) | Yes (`v + 1`) | `P` | Same in-place contractual date preservation, retained-`R` interleaving guard (`InterleavedRetainedOccurrence`), and unchanged anchor as `installmentPaise` | **`false` / `0` / `0`** *(eager in-place replacements complete)* |
| **`linkedAccountId` / `accountingRole`** | **Blocked** while unsettled | — | Must settle/close existing liability and create a new one (never mix `CARD_EMI_CHARGE` & `LIABILITY_DIRECT_PAYMENT`) | — |
| **`anchorDate`** | Yes (`v + 1`) | `R` *(all retained non-`CANCELLED`, incl. `MATCHED`)* | Requires `newStartDate > maxRetainedDueDate` (or `>= today` if `R` empty); replaces all `E` | `true` / **`E`** / `0` |
| **`frequency`** | Via `Adjust` only | Per Cases 3 / 4a–4c | Must invoke `Adjust Remaining Installment Schedule` | Per Section 5.2 table |
| **Display-only (`name`, `notes`)** | **No** | All | Unchanged | *(unchanged)* |
- **Conditional Regeneration Rule (`DEF-DOM-149`):** For `Adjust Remaining Installment Schedule`, Case 1 generates `0` (`generationEnabled = false`, `authorizedNewCount = 0`), Case 2 generates `T - C`, Case 3 generates `T`, and Case 4a/b/c generates `T - P`.
- **Plan Archival Termination — NO Empty Snapshot (`DEF-DOM-116`, `DEF-DOM-150`):**
  - **`LIABILITY` archival (`DEF-DOM-150`):** **Strictly BLOCKED while ANY unsettled occurrence (`EXPECTED`, `PARTIAL`, or `SKIPPED`) exists.** User must settle, skip/resolve, or reduce via `Adjust Remaining Installment Schedule` first.
  - **Non-liability plan archival (`INCOME`, `EXPENSE`, `TRANSFER`):** Does **NOT** increment `scheduleVersion` and does **NOT** create a new empty/zero-length `ScheduleVersionSnapshot`. Atomically sets `plan.status = ARCHIVED`, `plan.effectiveEndDate = archiveDate`, and `plan.archivedAt = nowInstant`, cancels eligible future `EXPECTED` occurrences with `dueDate >= archiveDate` (voiding any `PENDING_CONFIRMATION` links), and leaves the latest immutable snapshot untouched (its derived end boundary becomes `plan.effectiveEndDate`).
  - Historical `MATCHED`/`PARTIAL`/`SKIPPED` occurrences and any surviving overdue `EXPECTED` occurrences (`dueDate < archiveDate`) continue resolving cleanly against their original immutable `ScheduleVersionSnapshot`s (and continue blocking account archival until resolved).
- **Overdue Unsettled Preservation (`DEF-DOM-126`):** Ordinary schedule edits (`amount`, `frequency`, `anchorDate`, `category`, account refs) may **only** cancel and replace eligible **future** `EXPECTED` occurrences with **`dueDate >= effectiveFromDate`**. Overdue unsettled `EXPECTED` occurrences (`dueDate < effectiveFromDate`) are **always preserved** under their original `ScheduleVersionSnapshot` (never silently removed from unpaid obligations).
- **Display-only edits (`name`, `notes`) do NOT increment `scheduleVersion` (`DEF-DOM-111`).**
- Historical `MATCHED`, `PARTIAL`, and `SKIPPED` occurrences retain their original `scheduleVersion` and resolve category/amount/accounts from their generating `ScheduleVersionSnapshot`.
- **`Liability.remainingInstallments` and `Liability.nextDueDate` are strictly read-only derived fields — never directly editable (`DEF-DOM-078`).**
- Referenced plans can never be hard-deleted (`status = ARCHIVED` + `effectiveEndDate = today`).
- **Forecast zero double-counting:** `MATCHED`/`SKIPPED`/`CANCELLED` contribute `0`; `PARTIAL` contributes `expected - confirmedAlloc`; `EXPECTED` contributes `expected`.

---

## 6. Transaction Matrix, Transfers, Refunds, Reversals & Unified Lifecycle

### 6.1 Permitted `type × direction` Combination Matrix

| `Transaction.type` | Allowed `direction` | `accountId` Rule* | `originalTransactionId` | `transferGroupId` / `transferStatus` | `correctionGroupId` / `reversesTransferGroupId` | Income KPI? | Spending KPI? |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **`INCOME`** | **`INFLOW` only** | Optional* | `null` | `null` | `null` | **Yes (`+`)** | No |
| **`EXPENSE`** | **`OUTFLOW` only** | Optional* | `null` | `null` | `null` | No | **Yes (`+`)** *(unless valid EMI conversion)* |
| **`LIABILITY_PAYMENT`** | **`OUTFLOW` only** | **Required** (liquid account) | `null` | `null` | `null` | No | **No** |
| **`TRANSFER` (`PAIRED`)** | `INFLOW` or `OUTFLOW` | **Required** | `null` | Both required (`PAIRED`) | `null` | No | No |
| **`TRANSFER` (`PENDING_PAIR` / `REVIEW_REQUIRED`)** | `INFLOW` or `OUTFLOW` | Optional* | `null` | Both required | `null` | No | No |
| **`TRANSFER` (`CANCELLED`)** | `INFLOW` or `OUTFLOW` | Optional* | `null` | Both required (`CANCELLED`) | `null` | No | No |
| **`REFUND`** | **`INFLOW` only** | Optional* | Optional (`EXPENSE` only) | `null` | `null` | **No** | **Yes (`-`)** |
| **`REVERSAL`** *(non-transfer)* | Opposite of original | Same as original | **Required** (`INCOME`/`EXPENSE`/`LIABILITY_PAYMENT`/`REFUND` only — **never** `REVERSAL`, `TRANSFER`, or `ADJUSTMENT` — **`DEF-DOM-054`**) | `null` | `null` | Reverses original | Reverses original |
| **`REVERSAL`** *(paired transfer leg)* | Opposite of original leg | Same as original leg | **Required** (leg of posted `PAIRED` `TRANSFER` only) | `null` | **Both required** | No | No |
| **`ADJUSTMENT`** | `INFLOW` or `OUTFLOW` | **Required** | `null` | `null` | `null` | No | No |

*\*Bidirectional Assignment Rule: `accountId == null` **iff** `assignmentStatus == UNASSIGNED_ACCOUNT`; `accountId != null` **iff** `assignmentStatus == ASSIGNED`.*

### 6.2 Transfer Lifecycle & Group Integrity

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAIR : Single-leg SMS imported (1 leg)
    [*] --> PAIRED : User creates 2-leg transfer manually
    PENDING_PAIR --> PAIRED : Opposite leg linked (equal amount, both assigned)
    PENDING_PAIR --> REVIEW_REQUIRED : Amount mismatch or duplicate direction (1-2 legs)
    PENDING_PAIR --> CANCELLED : Atomic cancel of group
    REVIEW_REQUIRED --> PAIRED : User resolves legs & confirms match
    REVIEW_REQUIRED --> CANCELLED : Atomic cancel of all legs in group
```

- **`PAIRED`:** Exactly **2** posted `ASSIGNED` legs sharing `transferGroupId`, distinct accounts, equal `amountPaise`, opposite directions. Equal and opposite ledger effects sum to `0`; `Total Liquid Cash` changes iff only one endpoint is liquid.
- **`PENDING_PAIR`:** **Exactly 1** leg in `transferGroupId`; updates assigned account (`0` if unassigned); excluded from Income/Spending KPIs.
- **`REVIEW_REQUIRED`:** **1 or 2** legs in `transferGroupId` (strictly `> 2` rejected). **Assigned legs remain reflected in `calculatedBalance`** until resolved or cancelled (surfaced with a visible *"Transfer pending review"* badge). Excluded from Income/Spending KPIs.
- **`CANCELLED`:** Permitted **only** for `PENDING_PAIR` or `REVIEW_REQUIRED` groups (never `PAIRED`). Atomically sets `transferStatus = CANCELLED` on **every** leg in the group, setting `signedEffect = 0`. **Terminal state** — cannot be reopened or referenced by any `correctionGroupId`/`reversesTransferGroupId` (`DEF-DOM-058`).

### 6.3 Refund, Reversal & Paired Correction Integrity
- **Account & Currency Inheritance:** Every `REVERSAL` inherits the exact `accountId` (or both `null` if unassigned) and `currencyCode` of its `originalTransactionId`.
- **`ADJUSTMENT` Reversal Policy (`DEF-DOM-054`):** Direct `REVERSAL` of an `ADJUSTMENT` is **prohibited** in Core v1. Correct an erroneous adjustment by posting an explicit offsetting `ADJUSTMENT` or soft-deleting it (if unreferenced).
- **Unlinked Refund Semantics (`DEF-DOM-098`):** Standalone `REFUND` transactions (`originalTransactionId == null`, e.g., refund for a pre-app purchase) are **supported**. They reduce **total net period Spending** in the refund's own `occurredAt` period, carry their own explicit `category` (defaulting to `OTHER` or user-selected — never silently offsetting an arbitrary category), and do **not** participate in any expense-level `NetAdjustment(e)` cap.
- **Combined Net Effective Adjustment Cap (Atomic — `status == POSTED` only, `DEF-DOM-141`):**
  - Only **`status == POSTED`** refunds and reversals contribute to `effectiveAmount(t)` and `NetAdjustment(e)` (soft-deleted child records are excluded immediately after passing Section 6.4 deletion guard).
  - For an original `EXPENSE` $e$:
    $$\text{NetAdjustment}(e) = \sum_{r \in \text{REFUND}(e)} r.\text{amountPaise} + \sum_{v \in \text{DirectREVERSAL}(e)} v.\text{amountPaise} - \sum_{rv \in \text{ReversalOfRefund}(e)} rv.\text{amountPaise}$$
    Enforce $0 \le \text{NetAdjustment}(e) \le e.\text{amountPaise}$.
  - For any individual `REFUND`, `INCOME`, or `LIABILITY_PAYMENT` $x$:
    $$0 \le \sum_{v \in \text{REVERSAL}(x)} v.\text{amountPaise} \le x.\text{amountPaise}$$
- **Paired Transfer Correction (`correctionGroupId`, 7 Atomic Rules + `DEF-DOM-058`):**
  1. Exactly **2** reversal legs belong to `correctionGroupId`.
  2. Both share the same `reversesTransferGroupId`.
  3. Each references **one distinct** original leg via `originalTransactionId` (duplicate references rejected).
  4. Equal `amountPaise > 0`.
  5. Directions strictly opposite to their respective original legs.
  6. Both original legs belong to the **same posted `PAIRED`** transfer (**never** `PENDING_PAIR`, `REVIEW_REQUIRED`, or `CANCELLED` — **`DEF-DOM-058`**).
  7. Both legs have `transferGroupId = null`, `transferStatus = null`, and cumulative corrections across all correction groups `<= original.amountPaise`.

### 6.4 Unified Reconciliation-Impact Policy for Lifecycle Changes (`DEF-DOM-051`, `DEF-DOM-057`)

| Lifecycle Event | Financial Event Kept in Ledger? | Effect on `CONFIRMED` `ReconciliationLink`s (Atomic) | Occurrence Status Recomputed? |
| :--- | :---: | :--- | :---: |
| **Soft-delete (`DELETED_SOFT`)** | No (record removal) | Marks **all** `CONFIRMED` links for the transaction as `VOIDED` | **Yes** |
| **Full `REVERSAL` (`effectiveAmount == 0`)** | **Yes** (real bank event) | Marks **all** `CONFIRMED` links for the original transaction as `VOIDED` (while keeping both original & reversal in ledger) | **Yes** |
| **Partial `REVERSAL` (`0 < effectiveAmount < original`)** | **Yes** (real bank event) | Enforces `sum(CONFIRMED alloc for original) <= effectiveAmount(original)`; excess is reduced/voided atomically (requiring user selection if multiple occurrences share original) | **Yes** |
| **Void `ReconciliationLink` directly** | Yes (unchanged) | Transitions single link to `VOIDED` (terminal) | **Yes** |
| **Paired transfer reversal** | **Yes** (both legs in ledger) | Computes `effectiveGroupAmount(g) = g.amountPaise - sum_{c in distinctCorrectionGroups(g)} c.sharedAmountPaise` (**each `correctionGroupId` counted ONCE, never summing both legs — `DEF-DOM-064`**). **Full reversal (`== 0`):** voids the group's `CONFIRMED` link. **Partial reversal (`0 < effective < original`):** atomically enforces `sum(CONFIRMED alloc for g) <= effectiveGroupAmount(g)`, reducing/voiding excess (user selects if multiple occurrences share `g`). | **Yes** |

**Deletion Guards & EMI Charge Deletion Lifecycle (`DEF-DOM-074`, `DEF-DOM-075`, `DEF-DOM-107`):**
1. Cannot independently soft-delete an original referenced by posted `REFUND`, `REVERSAL`, `emiConversionReversalTransactionId`, or `conversionSourceTransactionId`.
2. Cannot independently soft-delete a **Case B offsetting `ADJUSTMENT`** (`conversionSourceTransactionId != null`) while its parent purchase's EMI conversion remains active (`DEF-DOM-075`).
3. Cannot independently soft-delete a **Case A issuer `REVERSAL`** referenced by any transaction's `emiConversionReversalTransactionId` (`DEF-DOM-074`).
4. Cannot independently soft-delete a leg of a `PAIRED` `TRANSFER` or `correctionGroupId`.
5. Permitted child deletion (`REFUND` / non-referenced `REVERSAL`) recomputes `NetAdjustment(original)` and fails if it violates `[0, original.amountPaise]`.
6. **Card EMI Charge Soft-Deletion (`DEF-DOM-107`):** A posted `EXPENSE` with `emiChargeLiabilityId != null` may be soft-deleted if it has no blocking child `REFUND`/`REVERSAL`. Deletion executes atomically under the unified policy above: voids its `CONFIRMED` links, recomputes its `CARD_EMI_CHARGE` occurrence (`MATCHED → PARTIAL / EXPECTED`, `PARTIAL → EXPECTED`), **recomputes `Liability.remainingInstallments` and `nextDueDate`**, and blocks subsequent liability archival while unsettled occurrences remain. Removing an erroneous charge never settles a contractual installment.

---

## 7. Liability & Card EMI Semantics (`DEF-DOM-041`, `DEF-DOM-042`, `DEF-DOM-053`, `DEF-DOM-055`)

- `Liability` covers non-revolving obligations only: `EMI`, `PERSONAL_LOAN`, `BORROWING`, `OTHER`.
- `outstandingPaise` and `annualInterestRateBps` are **informational-only** snapshots.
- **Non-Card Liability (`linkedAccountId == null`):** Paid via `LIABILITY_PAYMENT` (`OUTFLOW`, liquid account, excluded from Spending KPI), reconciles to `LIABILITY_DIRECT_PAYMENT`.
- **Card EMI Liability (`linkedAccountId` = active `CREDIT_CARD`):**
  1. **Converting an already-imported full card purchase (FULL-PURCHASE ONLY — `DEF-DOM-062`, `DEF-DOM-069`; all 7 validations required atomically):**
     1. Original transaction is a posted `EXPENSE` (`status == POSTED`).
     2. Belongs to an active `CREDIT_CARD` account.
     3. **`purchase.accountId == liability.linkedAccountId`** (exact card match).
     4. **`purchase.currencyCode == liability.currencyCode`** (exact currency match).
     5. **`conversionAmountPaise == purchase.amountPaise`** (exact full-purchase match; partial conversion **rejected** with `PartialEmiConversionNotSupported`).
     6. Not already converted (`purchase.emiConversionLiabilityId == null` and `purchase.emiConversionMode == null`).
     7. No incompatible existing reversal/conversion.
     - **Case A — Issuer EMI-conversion reversal (`emiConversionMode = ISSUER_REVERSAL`, `DEF-DOM-069`, `DEF-DOM-074`):** A generic full `REVERSAL` (cancelled order / refund / bank correction) does **NOT** prove EMI conversion! Case A requires an **explicit user-confirmed link** tying: (a) the original `purchase`, (b) its exact full-amount `REVERSAL` (`amountPaise == purchase.amountPaise`, `originalTransactionId == purchase.id`, same `accountId`/`currencyCode`), and (c) the specific card EMI `Liability` (`linkedAccountId == purchase.accountId`). Persists **`emiConversionLiabilityId = liability.id`**, **`emiConversionMode = ISSUER_REVERSAL`**, and **`emiConversionReversalTransactionId = reversal.id`** on `purchase`, **keeping `excludedFromSpending = false`** (the `REVERSAL` already zeroes both card balance and Spending KPI).
     - **Case B — No issuer reversal SMS (`emiConversionMode = MANUAL_RECLASSIFICATION`, atomic, `DEF-DOM-084`):** (a) void any existing `CONFIRMED` `ReconciliationLink`s on `purchase` and recompute occurrences; (b) set `emiConversionLiabilityId = liability.id`, `emiConversionMode = MANUAL_RECLASSIFICATION`, `emiConversionReversalTransactionId = null`, and **`excludedFromSpending = true`**; (c) post **exactly one** offsetting **`ADJUSTMENT` (`INFLOW`, `accountId = card.id`, `currencyCode = purchase.currencyCode`, `amountPaise = purchase.amountPaise`, `conversionSourceTransactionId = purchase.id`)** so card debt returns to `₹0`. Duplicate offsetting adjustments for the same `conversionSourceTransactionId` are **rejected**.
     - **Explicit Conversion Undo (`UNDO_EMI_CONVERSION`, `DEF-DOM-084`, `DEF-DOM-105`):** Reversing a Case B conversion executes atomically: (a) soft-deletes the unique offsetting `ADJUSTMENT`, (b) clears `emiConversionLiabilityId = null`, `emiConversionMode = null`, and `excludedFromSpending = false` on the original purchase (restoring card balance and Spending KPI). **Previously `VOIDED` reconciliation links remain `VOIDED` (`DEF-DOM-105`, preserving Section 9.2 terminal-`VOIDED` semantics);** the UI notifies the user to manually re-match if needed. Case A undo clears `emiConversionLiabilityId`/`emiConversionMode`/`emiConversionReversalTransactionId` only, leaving the real bank `REVERSAL` intact in the ledger.
     - **Mutual Exclusivity & Idempotency:** Case A and Case B are mutually exclusive; any purchase with `emiConversionLiabilityId != null` rejects both paths with `AlreadyConvertedToEmi`.
  2. **Bidirectional EMI Reference Rules (`DEF-DOM-055`, `DEF-DOM-069`, `DEF-DOM-074`, `DEF-DOM-084`, `DEF-DOM-085`):**
     - `emiConversionLiabilityId != null` **iff** `emiConversionMode != null` **iff** valid converted original `CREDIT_CARD` `EXPENSE`.
     - `emiConversionReversalTransactionId != null` **iff** `emiConversionMode == ISSUER_REVERSAL` (must reference the exact posted full `REVERSAL` of that purchase).
     - `excludedFromSpending == true` **iff** `emiConversionMode == MANUAL_RECLASSIFICATION`.
     - **Case B Offset Uniqueness (`DEF-DOM-084`):** A `MANUAL_RECLASSIFICATION` purchase has **exactly 1** posted offsetting `ADJUSTMENT` (`INFLOW`, same `accountId`/`currencyCode`/`amountPaise`, `conversionSourceTransactionId = purchase.id`).
     - **`emiChargeLiabilityId` Temporal Authority & Historical Validity (`DEF-DOM-085`, `DEF-DOM-112`):** **`tx.occurredAt`** (the actual event timestamp, **not** import/ledger-entry time) is the sole temporal authority. The referenced card EMI `Liability` (matching `linkedAccountId`, `type == EMI`, & `currencyCode`) must have been **`ACTIVE` at `tx.occurredAt`** (`liability.createdAt <= tx.occurredAt` and `archivedAt == null || tx.occurredAt < liability.archivedAt`). Delayed SMS imports succeed cleanly even after subsequent archival.
     - Archiving a `Liability` is **blocked** while it has unsettled (`EXPECTED`/`PARTIAL`/`SKIPPED`) occurrences (`DEF-DOM-085`).
     - A single transaction can **never** carry both `emiConversionLiabilityId` and `emiChargeLiabilityId`.
  3. **Reconciliation & Exact Installment Amount (`DEF-DOM-090`):** `CARD_EMI_CHARGE` requires `tx.emiChargeLiabilityId == occ.planId`, `tx.accountId == occ.destinationAccountId`, matching `currencyCode`, and **`tx.amountPaise == liability.installmentPaise`** (exact match in Core v1; separate fees/GST/taxes post as standalone `EXPENSE` transactions). Normal N:M/partial rules apply.
  4. **Forecast separation:** Card-debt increases (`CARD_EMI_CHARGE`) and liquid-cash outflows (`PLANNED_TRANSFER` / `LIABILITY_DIRECT_PAYMENT`) are reported separately and never summed as two independent expenses.

---

## 8. Emergency Fund & Goal Semantics (`D-02`, `D-10`, `D-13`)

- At most **one active `EMERGENCY_FUND` goal** (`INV-11`), enforced in the domain layer.
- `GoalAllocation.currencyCode` matches parent goal & linked account.
- `ACCOUNT_LINKED` (`accountId` required, liquid account) deducts from `Free Spendable Cash` across **all active goals**.
- `EXTERNAL_TRACKED` (`accountId = null`, requires `externalAttestedAt`) counts toward goal progress only; editable/withdrawable anytime; never changes `Total Liquid Cash` or `Free Spendable Cash`.
- **Allocation Admission Constraint vs. Reserve-Breach State (`DEF-DOM-063`):**
  - **Admission constraint (write-time guard):** New or increased `ACCOUNT_LINKED` allocations on liquid account $a$ are **rejected** (`AllocationExceedsBalance`) when `currentActiveAllocations(a) + delta > max(0, calculatedBalance(a))`.
  - **Persistent reserve-breach state (valid post-outflow condition):** Real-world outflows that drop `calculatedBalance(a)` below existing active allocations are **accepted** and produce a visible **`ReserveBreachedWarning`** — this is a valid breached state, **not** an invariant violation.
- **Release Authority:** `FinancialGoal.status` is the sole authority; `ARCHIVED`/`COMPLETED` allocations are excluded from active sums while preserving original `allocatedPaise` historically.

---

## 9. Reconciliation Rules (`DEF-DOM-050`, `DEF-DOM-051`)

### 9.1 Transaction / Transfer-Group × PlannedOccurrence Compatibility Matrix

| Actual Reconciliation Source | Compatible `PlannedOccurrence` (`planType` / `accountingRole`) | Required Account & Identity Compatibility |
| :--- | :--- | :--- |
| **`Transaction(INCOME)`** (`transactionId`) | `INCOME` (`INCOME_INFLOW`) | `tx.accountId == occ.destinationAccountId` when specified; else any assigned `BANK`/`CASH`/`WALLET` |
| **`Transaction(EXPENSE)`** *(`emiChargeLiabilityId == null`, **`DEF-DOM-071`**)* | `EXPENSE` (`EXPENSE_OUTFLOW`) | `tx.accountId == occ.sourceAccountId` when specified; else any assigned account |
| **`Transaction(EXPENSE)`** *(`emiChargeLiabilityId != null`)* | `LIABILITY` (`CARD_EMI_CHARGE`) | `tx.accountId == occ.destinationAccountId` (`linkedAccountId`) **AND** `tx.emiChargeLiabilityId == occ.planId` |
| **`Transaction(LIABILITY_PAYMENT)`** (`transactionId`) | `LIABILITY` (`LIABILITY_DIRECT_PAYMENT`) | `tx.accountId == occ.sourceAccountId` when specified; else any assigned `BANK`/`CASH`/`WALLET` |
| **`transferGroupId` (`PAIRED` `TRANSFER`, `DEF-DOM-050`)** | `TRANSFER` (`PLANNED_TRANSFER`) | **Single logical link (`transactionId = null`, `transferGroupId != null`)**: `OUTFLOW` leg `accountId == occ.sourceAccountId` **AND** `INFLOW` leg `accountId == occ.destinationAccountId` |
| **`PENDING_PAIR`/`REVIEW_REQUIRED`/`CANCELLED` transfer, `REFUND`, `REVERSAL`, `ADJUSTMENT`** | **Disallowed** | — |

### 9.2 Strict `matchType × status × confirmedAt` Invariant (`DEF-DOM-099`)

| `matchType` | `status` | `confirmedAt` |
| :--- | :--- | :--- |
| `AUTO_SUGGESTED` | `PENDING_CONFIRMATION` | `null` |
| `AUTO_SUGGESTED` | `CONFIRMED` | **Required** |
| `AUTO_SUGGESTED` | `VOIDED` | `null` if never confirmed; else preserved |
| `MANUAL_CONFIRMED` | `CONFIRMED` | **Required** |
| `MANUAL_CONFIRMED` | `VOIDED` | **Required and preserved** |

No other combinations are valid. `AUTO_SUGGESTED` is **never** auto-confirmed. **Only `CONFIRMED` links** count toward caps and derive `PlannedOccurrence.status`. `VOIDED` is terminal.

### 9.3 Atomic Caps & Status Derivation (`DEF-DOM-050`, `DEF-DOM-051`)
- `allocatedAmountPaise > 0`.
- For single-transaction links: $\sum_{\text{CONFIRMED for } t} \text{allocatedAmountPaise} \le \text{effectiveAmount}(t)$.
- For paired-transfer links (`DEF-DOM-050`, `DEF-DOM-064`, `DEF-DOM-065`): **strict XOR** (`(transactionId != null) ⊕ (transferGroupId != null)`), referencing a valid posted `PAIRED` transfer group, contributing **one** allocation with $\sum_{\text{CONFIRMED for } g} \text{allocatedAmountPaise} \le \text{effectiveGroupAmount}(g)$, where `effectiveGroupAmount(g) = g.amountPaise - sum_{c in distinctCorrectionGroups(g)} c.sharedAmountPaise` (**each `correctionGroupId` counted once, never summing both legs**).
- For every occurrence $o$: $\sum_{\text{CONFIRMED for } o} \text{allocatedAmountPaise} \le o.\text{expectedAmountPaise}$ atomically.
- **Status Precedence Rule (`DEF-DOM-068`):**
  - `CANCELLED` is **terminal** and can **never** be overwritten by reconciliation recomputation.
  - `SKIPPED` is **user-controlled** and remains `SKIPPED` unless explicitly reopened by the user (`SKIPPED → EXPECTED`).
  - Only `EXPECTED`, `PARTIAL`, and `MATCHED` are derived from `CONFIRMED` allocation totals: `0` → `EXPECTED`; `0 < sum < expected` → `PARTIAL`; `sum == expected` → `MATCHED`.
- `SKIPPED`/`CANCELLED` occurrences cannot receive `CONFIRMED` links (`SKIPPED` must reopen to `EXPECTED` first).
- `±7 day` window is a **candidate-generation heuristic only**.

---

## 10. Domain Invariants

| ID | Invariant |
| :--- | :--- |
| **INV-01** | All monetary values are integer `Long` paise in declared `currencyCode`; overflow guarded by `Math.addExact`/`subtractExact`. |
| **INV-02** | `currencyCode` matches across **every** related entity: account ↔ transaction ↔ transfer group ↔ plan ↔ occurrence ↔ goal ↔ allocation, and explicitly enforced on every reconciliation link (`DEF-DOM-089`; `"INR"` in Core v1). |
| **INV-03** | Unused `creditLimitPaise` and available credit never enter `Total Liquid Cash` or `Free Spendable Cash`. |
| **INV-04a** | `PAIRED` `TRANSFER`: 2 posted `ASSIGNED` legs, distinct accounts, shared `transferGroupId`, equal `amountPaise`, opposite directions, ledger sum `0`. |
| **INV-04b** | `PENDING_PAIR` (1 leg) and `REVIEW_REQUIRED` (1–2 legs, assigned legs affect balance with warning) are excluded from Income/Spending KPIs. `CANCELLED` applies atomically to all legs in group, sets `signedEffect = 0`, and is terminal. |
| **INV-05** | `REFUND` reduces Spending (never increases Income); expense-level caps obey `INV-18`; reversals of any single `REFUND`/`INCOME`/`LIABILITY_PAYMENT` $x$ obey $0 \le \sum \text{Reversal}(x) \le x.\text{amountPaise}$. |
| **INV-06** | `GoalAllocation` never increases `Total Liquid Cash`. `Free Spendable Cash = Total Liquid Cash - Total Account-Linked Allocations`. |
| **INV-07** | Schedule edits/archival never alter posted `Transaction` rows or `MATCHED`/`PARTIAL` past occurrences. |
| **INV-08a / 08b** | `allocatedAmountPaise > 0`; `sum(CONFIRMED for tx) <= effectiveAmount(tx)`; `sum(CONFIRMED for transferGroup) <= effectiveGroupAmount(g)` (counting each `correctionGroupId` **once**, `DEF-DOM-064`); `sum(CONFIRMED for occ) <= occ.expectedAmountPaise` atomically. |
| **INV-09** | Forecast excludes `MATCHED`/`SKIPPED`/`CANCELLED` occurrences and reduces `PARTIAL` by `confirmedAlloc`. |
| **INV-10** | Account archival is **blocked** unless **`calculatedBalance(a) == 0L`** (`DEF-DOM-100`), AND zero active `ACCOUNT_LINKED` allocations, `ACTIVE` plan references, or unsettled occurrences (`EXPECTED`, `PARTIAL`, `SKIPPED`) depend on it (`D-13`, `DEF-DOM-092`). Historical snapshots, `MATCHED`, and `CANCELLED` occurrences **may** retain references to `ARCHIVED` accounts (`DEF-DOM-120`). |
| **INV-11** | At most one active `EMERGENCY_FUND` goal (`D-10`); archived/completed history preserved. |
| **INV-12** | `calculatedBalance` uses `occurredAt > openingBalanceCutoffAt`; historical drift uses `calculatedBalanceAt(a, confirmedAt)` (strictly defined only for `t_c >= openingBalanceCutoffAt`, `DEF-DOM-145`). `confirmedBalancePaise` and `confirmedAt` are both null or both non-null, with **`confirmedAt >= openingBalanceCutoffAt`**. |
| **INV-13** | Revolving card debt lives exclusively on `Account(type = CREDIT_CARD)`; `LiabilityType` excludes `CREDIT_CARD`. |
| **INV-14** | Non-transfer `REVERSAL` references a posted `INCOME`/`EXPENSE`/`LIABILITY_PAYMENT`/`REFUND` (**never** `REVERSAL`, `TRANSFER`, or `ADJUSTMENT`), inherits `accountId` & `currencyCode`, and opposes `original.direction`. Paired transfer reversals must obey `INV-20`. |
| **INV-15** | Every `Transaction` obeys Section 6.1 matrix and bidirectional `accountId == null ↔ UNASSIGNED_ACCOUNT`. **`sourceMessageId` Namespace & Canonical Fallback (`DEF-DOM-155`, `DEF-DOM-156`, `DEF-DOM-167`):** `source == BANK_SMS` **requires** non-null `sourceMessageId` (provider ID, or canonical fallback **`"sms-fb:" + SHA-256(UTF-8(canonicalSender + "\n" + utcEpochMillis + "\n" + canonicalBody))`**, where `canonicalSender` is trimmed uppercase alphanumeric keeping `+`, `utcEpochMillis` is exact UTC epoch ms, and `canonicalBody` is Unicode NFC + LF line endings + collapsed horizontal whitespace + trimmed). Identical fallback hashes are treated as duplicate alerts (distinct manual entry may use `source = MANUAL, sourceMessageId = null`). `source == MANUAL` allows `null` (or `manual:<sha256>:<epochDay>`). Whenever `sourceMessageId != null`, **`(source, sourceMessageId)` is strictly unique across all transactions** — including `DELETED_SOFT` transactions and transactions whose `transferStatus == CANCELLED`. |
| **INV-16** | `calculatedBalance` is the sole authoritative operational balance. |
| **INV-17** | All 4 plan entities start at `v1` with an atomic immutable `ScheduleVersionSnapshot`, maintain `frequency` (incl. `ONCE`, where `LIABILITY` requires `initialInstallmentCount == 1`), and consistent anchor fields. `today` resolves in `UserProfile.financialZoneId` (`DEF-DOM-153`). `effectiveFromDate <= computedDueDate(anchorDate, k) < derivedEndDate` governs **new-occurrence generation only** when `generationEnabled == true`, bounded by `authorizedNewCount` for `LIABILITY` (`DEF-DOM-147`). `Adjust Remaining Installment Schedule` obeys the exhaustive 8-row decision table (`DEF-DOM-146`–`152`), enforces chronological `seq_i < seq_j ⇒ dueDate_i < dueDate_j` (`DEF-DOM-151`), and never reuses cancelled `contractualSequence` values. `LIABILITY` archival is strictly blocked while any unsettled occurrence exists (`DEF-DOM-150`). Cross-version uniqueness allows at most one non-`CANCELLED` occurrence per `(planType, planId, dueDate)`. |
| **INV-18** | For original `EXPENSE` $e$, $0 \le \text{NetAdjustment}(e) \le e.\text{amountPaise}$ atomically. |
| **INV-19** | Every `ReconciliationLink` satisfies strict XOR `(transactionId != null) ⊕ (transferGroupId != null)`, matching `currencyCode` (`DEF-DOM-089`), and the Section 9.2 **`matchType × status × confirmedAt`** table (`DEF-DOM-099`); `transferGroupId` references a posted `PAIRED` transfer only; `CONFIRMED` links obey Section 9.1 compatibility (incl. `emiChargeLiabilityId == null` for ordinary `EXPENSE_OUTFLOW`) and preserve `SKIPPED`/`CANCELLED` precedence. |
| **INV-20** | Every `correctionGroupId` satisfies all 7 paired reversal rules and references **only** a posted `PAIRED` transfer. |
| **INV-21** | **Admission constraint (`DEF-DOM-063`):** New/increased `ACCOUNT_LINKED` allocations on liquid account $a$ cannot exceed `max(0, calculatedBalance(a))` (`allocatedPaise >= 0`, matching `currencyCode`). Following real-world outflows, allocations may legitimately exceed `calculatedBalance(a)` as a valid `ReserveBreachedWarning` state (not an invariant violation). `FinancialGoal.status` controls activity; `EXTERNAL_TRACKED` requires `externalAttestedAt`. |
| **INV-22** | Soft-deletion guards (Section 6.4): referenced originals, **Case A `emiConversionReversalTransactionId` targets (`DEF-DOM-074`)**, **Case B `conversionSourceTransactionId` offsetting `ADJUSTMENT`s (`DEF-DOM-075`)**, paired transfer legs, and correction-group legs cannot be independently soft-deleted; child deletion preserves `NetAdjustment`. |
| **INV-23** | All monetary fields obey Section 2.1 positivity constraints; manual negative `CASH`/`WALLET` outflows are rejected. |
| **INV-24** | **Historical Parent Identity (`DEF-DOM-082`, `DEF-DOM-101`, `DEF-DOM-102`):** `PlannedOccurrence.(planType, planId, scheduleVersion)` validates against its immutable **`ScheduleVersionSnapshot`** (never mutable current parent), agreeing on `currencyCode`, `accountingRole` (via `resolveAccountingRole`), `expectedAmountPaise` (exact `installmentPaise` for `CARD_EMI_CHARGE`, `DEF-DOM-106`), and immutable account snapshots (`DEF-DOM-097`). Card EMI liabilities require `paymentAccountId == null` (`DEF-DOM-091`). `Liability.remainingInstallments` and `nextDueDate` are **read-only derived** across `EXPECTED` + `PARTIAL` + `SKIPPED`. |
| **INV-25** | Bidirectional EMI conversion rule: Full-purchase conversion only. `emiConversionLiabilityId != null` **iff** `emiConversionMode != null`. `emiConversionReversalTransactionId != null` iff `emiConversionMode == ISSUER_REVERSAL`. `excludedFromSpending == true` iff `emiConversionMode == MANUAL_RECLASSIFICATION`, which has **exactly 1** unique offsetting `ADJUSTMENT` `INFLOW` (`conversionSourceTransactionId = purchase.id`). |
| **INV-26** | Bidirectional EMI charge rule (`DEF-DOM-085`, `DEF-DOM-087`, `DEF-DOM-090`, `DEF-DOM-112`, `DEF-DOM-113`): `linkedAccountId != null ⇒ type == EMI && frequency == MONTHLY`. `emiChargeLiabilityId != null` **iff** posted `CREDIT_CARD` `EXPENSE` billing a `MONTHLY` card EMI `Liability` (matching `linkedAccountId`, `currencyCode`, and exact `installmentPaise`) that was **`ACTIVE` at `tx.occurredAt`** (delayed SMS imports permitted). Mutually exclusive with `emiConversionLiabilityId`. |

---

## 11. Consolidated Defect Resolution Trace (`DEF-DOM-001` – `DEF-DOM-172`)

| Range | Resolved Topics | Section(s) |
| :--- | :--- | :--- |
| **`DEF-DOM-001`–`145`** | All core domain decisions, account/card separation, transfer states & paired corrections, dual reconciliation caps & XOR, opening cutoff & historical drift, goal modes & admission/breach split, refund/reversal net adjustment, `PlannedTransfer`, `LIABILITY_PAYMENT`, soft-delete guards, `ONCE` frequency, immutable anchors, `ScheduleVersionSnapshot`, `resolveAccountingRole`, deterministic adjustment transition, effective-date interval validity, Case B undo keeping `VOIDED` links, exact `CARD_EMI_CHARGE` amount, EMI charge soft-deletion lifecycle, cross-version collision uniqueness, derived end boundary, `D-13` sync, snapshot `category?`, `tx.occurredAt` temporal authority, `linkedAccountId != null ⇒ type == EMI`, ER diagram updated, `Create Liability` bootstrap, archival creating no empty snapshot, full contractual schedule, collision rejection, archived refs in history, generation vs. existing validity, dual `contractualSequence` / `recurrenceIndex`, 4-plan creation contracts, overdue preservation, same-day archival, `ONCE` liability cardinality, preservation floor, overdue `ONCE` block, `SKIPPED` archival guard, `newFrequency` anchor, no cancelled sequence reuse, Case 4, card EMI adjust guard, `generationEnabled`, `currentSnapshot` cadence, delayed SMS on archived account, `POSTED`-only caps, `ONCE` skip pending voids, pre-cutoff error | Sections 1–10 |
| **`DEF-DOM-146`** | Exhaustive, mutually exclusive 8-row adjustment decision table (`Cases 0, 1, 2, 3, 4a, 4b, 4c, 4d`) | 5.2, `INV-17` |
| **`DEF-DOM-147`** | Added `startLocalRecurrenceIndex` + finite `authorizedNewCount?` quota on `ScheduleVersionSnapshot` | 2, 5.2, `INV-17` |
| **`DEF-DOM-148`** | Exact Case 4 arithmetic: cancels all `E`, generates `N_new = T - P`, post-condition `FinalUnsettledCount == T` | 5.2 |
| **`DEF-DOM-149`** | Conditional regeneration rule in Section 5.3 aligned with Case 1 (`0` new rows) | 5.3 |
| **`DEF-DOM-150`** | Resolved liability archival contradiction: blocked while any unsettled occurrence exists; non-liability plans only auto-cancel future `EXPECTED` | 5.3, `INV-17` |
| **`DEF-DOM-151`** | Enforced strict chronological invariant `seq_i < seq_j ⇒ dueDate_i < dueDate_j` across non-`CANCELLED` liability occurrences | 5.2, `INV-17` |
| **`DEF-DOM-152`** | Complete `REQUIRED` / `OPTIONAL` / `FORBIDDEN` parameter-validation table in Section 5.2 | 5.2 |
| **`DEF-DOM-153`** | Added persisted `UserProfile.financialZoneId` as sole timezone authority for `today` | 2, 5.2, `INV-17` |
| **`DEF-DOM-154`** | Universal `EXPECTED → SKIPPED` rule atomically voids `PENDING_CONFIRMATION` links; rejects skipping with `CONFIRMED` links | 5.2 |
| **`DEF-DOM-155`** | Defined `(source, sourceMessageId)` composite identity & required/optional source contract | `INV-15` |
| **`DEF-DOM-156`** | Fixed wording: `CANCELLED` belongs to `transferStatus`, never `Transaction.status` | `INV-15` |
| **`DEF-DOM-157`** | Replaced `CONFIRMED_LINKED` pseudo-status phrasing with *"any `CONFIRMED` reconciliation link"* | 5.2 |
| **`DEF-DOM-158`** | Expanded AC #42 with concrete mixed-state Case 4 numerical example | 12 |
| **`DEF-DOM-159`** | Expanded AC #46 for composite `(source, sourceMessageId)`, missing `BANK_SMS` ID rejection, and cancelled transfer leg | 12 |
| **`DEF-DOM-160`** | Explicitly rejected `C == 0 && T == 0 && freqChanged` with `FrequencyChangeRequiresPositiveTarget` | 5.2, `INV-17` |
| **`DEF-DOM-161`** | Formally defined `nextLocalIdx` (smallest monotonic `k` across all occurrences including `CANCELLED` yielding date `> lastOcc.dueDate`) | 5.2, `INV-17` |
| **`DEF-DOM-162`** | Added ordinary `LIABILITY` edit contract table defining `authorizedNewCount` / `startLocalRecurrenceIndex` per field | 5.3 |
| **`DEF-DOM-163`** | Defined `P == 0` bound: `newStartDate >= today` in `financialZoneId` | 5.2 |
| **`DEF-DOM-164`** | Prohibited extending a settled `ONCE` liability with `frequency == ONCE` (`SettledOnceLiabilityCannotExtend`) | 5.2 |
| **`DEF-DOM-165`** | Explicitly initialized `startLocalRecurrenceIndex = 0`, `authorizedNewCount = initialInstallmentCount`, `generationEnabled = true` in `Create Liability` | 5.2 |
| **`DEF-DOM-166`** | Formalized atomic candidate-index × effective-interval generation rule (no silent under-generation) | 5.2, `INV-17` |
| **`DEF-DOM-167`** | Defined canonical UTF-8/NFC/LF/UTC SMS fallback hash serialization (`sms-fb:` prefix) & duplicate collision note | `INV-15` |
| **`DEF-DOM-168`** | Case 3 requires `newStartDate > max(dueDate in R)` (all retained non-`CANCELLED` incl. `MATCHED`), else `>= today` | 5.2, `INV-17` |
| **`DEF-DOM-169`** | Cases 4a–4c boundary uses `R` (all retained non-`CANCELLED` incl. `MATCHED`), not just `P` | 5.2, `INV-17` |
| **`DEF-DOM-170`** | Ordinary `installmentPaise` / `paymentAccountId` edits preserve exact contractual `dueDate`s in-place; reject interleaved confirmed occurrences (`InterleavedConfirmedOccurrence`) | 5.3 |
| **`DEF-DOM-171`** | Defined `sameCadenceFamily(s)` (`anchorDate == s.anchorDate && frequency == s.frequency`) for `nextLocalIdx` scope | 5.2 |
| **`DEF-DOM-172`** | `nextLocalIdx` selects smallest `k` satisfying BOTH `> lastOcc.dueDate` AND `>= effectiveFromDate` | 5.2 |

---

## 12. Executable Acceptance Criteria

- **1a. Sequential Liability Settlement:** `6` `EXPECTED` occurrences → #1 `MATCHED` gives `5` remaining, `nextDueDate = #2`; reaching `0` stops generation.
- **1b. Out-of-Order Settlement:** #1 `PARTIAL`, #2 `MATCHED` → `5` remaining, `nextDueDate` stays on `#1`.
- **2. Schedule Adjustment (`DEF-DOM-073`, `DEF-DOM-079`):** With `2 SKIPPED + 2 PARTIAL + 2 EXPECTED`, `Adjust(3)` fails; `Adjust(5)` cancels the latest `EXPECTED`. Extending from `0` without `newStartDate` fails.
- **3. Skipped Liability Re-Entry (`DEF-DOM-080`):** Remains excluded from forecast until manual `SKIPPED → EXPECTED` reopen.
- **4. `ONCE` Plan (`DEF-DOM-081`):** Generates 1 occurrence; rescheduling increments `scheduleVersion`, cancels old `EXPECTED`, creates new.
- **5. Parent Identity (`DEF-DOM-082`):** `PlannedOccurrence(planType = LIABILITY, planId = expenseId)` fails.
- **6. Case B Unique Offset & Undo (`DEF-DOM-084`):** Duplicate `conversionSourceTransactionId` fails; `UNDO_EMI_CONVERSION` atomically soft-deletes offset and restores `excludedFromSpending = false`.
- **7. Historical EMI After Archival (`DEF-DOM-085`):** Archiving settled card EMI preserves historical `emiChargeLiabilityId` references; archiving with unsettled occurrences is blocked.
- **8. Effective-Date Interval & Idempotency (`DEF-DOM-094`, `DEF-DOM-095`):** `dueDate == effectiveEndDate` is excluded (`<`); re-running generation returns existing occurrence without duplicating.
- **9. Confirmation Timestamp (`DEF-DOM-088`):** Setting `confirmedAt < openingBalanceCutoffAt` fails.
- **10. Reconciliation Currency & State Table (`DEF-DOM-089`, `DEF-DOM-099`):** Cross-currency reconciliation link fails; `MANUAL_CONFIRMED` with `PENDING_CONFIRMATION` or `confirmedAt = null` fails.
- **11. Card EMI Monthly & Exact Installment (`DEF-DOM-087`, `DEF-DOM-090`, `DEF-DOM-091`):** Non-monthly card EMI, card EMI with non-null `paymentAccountId`, and card EMI charge with `amountPaise != installmentPaise` all fail.
- **12. Archival With Partial Future Occurrence (`DEF-DOM-092`):** Archiving an account referenced by a `PARTIAL` occurrence is blocked.
- **13. Partial Attribution Snapshot (`DEF-DOM-093`, `DEF-DOM-097`):** `₹10k` planned expense partially paid `₹4k` from Account A keeps `₹4k` on A and `₹6k` remainder on the occurrence's snapshot account even if the plan later switches to Account B.
- **14. Unlinked Refund (`DEF-DOM-098`):** Standalone `REFUND` (`originalTransactionId = null`, category `SHOPPING`) reduces `SHOPPING` / net period Spending without touching any expense-level `NetAdjustment` cap.
- **15. Zero-Balance Archival (`DEF-DOM-100`):** Attempting to archive a `BANK` account with `calculatedBalance = ₹50,000` (or `CREDIT_CARD` with `-₹12,000`) is **blocked** until cleared via closure transfer or explicit adjustment; historical balances remain intact afterward.
- **16. Historical `ScheduleVersionSnapshot` & `resolveAccountingRole` (`DEF-DOM-101`, `DEF-DOM-102`):** Editing a v1 plan to v2 creates `ScheduleVersionSnapshot(v2)` while v1 `MATCHED` occurrence validates cleanly against `ScheduleVersionSnapshot(v1)` and its immutable `accountingRole`.
- **17. Adjustment Version Transition (`DEF-DOM-103`):** Increasing `3` v1 `EXPECTED` occurrences to `5` retains the `3` existing under `v1` and adds `2` new occurrences under `v2`.
- **18. Effective-Date Interval Validity (`DEF-DOM-104`):** Setting `effectiveEndDate <= effectiveFromDate` is **rejected** (`InvalidEffectiveInterval`).
- **19. Case B Undo Keeps `VOIDED` Links (`DEF-DOM-105`):** Calling `UNDO_EMI_CONVERSION` restores balance & Spending KPI while previously `VOIDED` links remain `VOIDED`.
- **20. Card EMI Expected Amount & Deletion (`DEF-DOM-106`, `DEF-DOM-107`):** Generating a `CARD_EMI_CHARGE` occurrence with `expectedAmountPaise != snapshot.installmentPaise` is **rejected**. Soft-deleting a posted EMI charge voids its link, returns the occurrence to `EXPECTED`, increments `remainingInstallments`, and blocks liability archival.
- **21. Cross-Version Collision & Derived End Boundary (`DEF-DOM-108`, `DEF-DOM-109`):** After v2 is created starting `2027-03-01`, v1's immutable snapshot is never modified, v1's derived end date becomes `2027-03-01`, and v2 cannot generate duplicate non-`CANCELLED` occurrences for dates already occupied by surviving v1 `EXPECTED` occurrences.
- **22. Expense Category Snapshot (`DEF-DOM-111`):** Changing `PlannedExpense.category` from `RENT` to `HOUSEHOLD` increments `scheduleVersion` while v1 occurrences still resolve `RENT` from `ScheduleVersionSnapshot(v1)`; renaming `name` does not increment `scheduleVersion`.
- **23. Delayed EMI SMS & Type Guard (`DEF-DOM-112`, `DEF-DOM-113`):** An EMI charge occurring `Jan 10` on a liability archived `Jan 12` and imported `Jan 15` **succeeds** (`occurredAt < archivedAt`). Creating `Liability(type = PERSONAL_LOAN, linkedAccountId = cardId)` is **rejected**.
- **24. Liability Creation Bootstrap (`DEF-DOM-115`, `DEF-DOM-117`):** Calling `Create Liability` with `initialInstallmentCount = 24` atomically creates `ScheduleVersionSnapshot(1)` and **all 24** unsettled `EXPECTED` occurrences (`recurrenceIndex = 0..23`), even when forecast view shows 6 months.
- **25. Initial Derived Count (`DEF-DOM-115`, `DEF-DOM-117`):** Immediately after creating the 24-installment liability, derived `remainingInstallments == 24` and `nextDueDate == firstDueDate`.
- **26. Settlement Preserves History (`DEF-DOM-115`):** Settling occurrence `0` (`MATCHED`) updates `remainingInstallments == 23` and advances `nextDueDate` to occurrence `1` without mutating occurrence `0` or its snapshot.
- **27. Archival Creates No Empty Snapshot (`DEF-DOM-116`):** Archiving a settled v1 plan sets `status = ARCHIVED` and `effectiveEndDate = archiveDate` while keeping `scheduleVersion == 1` (zero empty v2 snapshot created).
- **28. Historical Snapshot After Archival (`DEF-DOM-116`, `DEF-DOM-120`):** After both a plan and its referenced account are archived (at `0L` balance), historical `MATCHED` occurrences still resolve their original amount, category, and account reference from their immutable `ScheduleVersionSnapshot`.
- **29. Collision Edit Rejected Atomically (`DEF-DOM-118`):** Editing a plan to `v2` whose recurrence produces a `dueDate` already occupied by a `CONFIRMED_LINKED` v1 occurrence is **rejected** (`OccurrenceDateCollision`) with zero partial changes to `v1`.
- **30. Preserved v1 Occurrences Remain Valid (`DEF-DOM-122`):** Retained v1 `EXPECTED` occurrences due Mar–May remain valid under `ScheduleVersionSnapshot(v1)` after v2 starts Feb 20.
- **31. Extend From Zero With Distinct Sequence vs. Local Index (`DEF-DOM-123`, `DEF-DOM-125`):** After v1 installments `0..11` are settled (`remainingInstallments = 0`), extending with `newStartDate = 2028-01-15` creates v2 with `contractualSequence = 12`, `recurrenceIndex = 0`, and `dueDate = 2028-01-15` (not 12 months later).
- **32. Overdue Occurrence Preserved on Edit (`DEF-DOM-126`):** Editing a plan effective today preserves an overdue `EXPECTED` occurrence from last month under its original snapshot.
- **33. Same-Day Creation & Archival (`DEF-DOM-127`):** Creating and archiving an unused plan on the same date `d` succeeds as terminal state `[d, d)` with zero active occurrences.
- **34. Non-Liability Creation Contract (`DEF-DOM-124`):** Creating `PlannedIncome`/`PlannedExpense`/`PlannedTransfer` atomically creates `v1` snapshot (eager occurrence for `ONCE`, lazy idempotent for recurring).
- **35. `ONCE` Liability Cardinality (`DEF-DOM-128`):** Creating a `Liability(frequency = ONCE, initialInstallmentCount = 2)` is **rejected**; adjusting an `ONCE` liability above `1` without supplying `newFrequency` is **rejected**.
- **36. Preservation Floor With Overdue `EXPECTED` (`DEF-DOM-129`):** Liability with `2` overdue `EXPECTED` + `3` future `EXPECTED` calling `Adjust(target = 1)` is **rejected** (`TargetBelowPreservedFloor`: `1 < 2`) with zero version change or cancellation.
- **37. Overdue `ONCE` Reschedule Blocked (`DEF-DOM-130`):** Rescheduling an overdue `ONCE` expense (`dueDate = Dec 20`, today `Dec 29`) to `Jan 15` is **rejected** until the overdue occurrence is explicitly cancelled/skipped/resolved.
- **38. Same-Day Archival With `SKIPPED` Blocked (`DEF-DOM-131`):** Attempting same-day archival `[d, d)` on a plan that already has a `SKIPPED` occurrence on `d` is **rejected**.
- **39. Month-End Cadence Continuity on Adjustment (`DEF-DOM-132`):** A `MONTHLY` liability anchored on `Jan 31` with occurrences `Jan 31` and `Feb 28` extended via `Adjust(target = 3)` generates **`Mar 31`** (preserving the `anchorDay = 31` cadence, not `Mar 28`).
- **40. `ONCE` → Recurring Atomic Adjustment (`DEF-DOM-133`):** Calling `Adjust(target = 3, newFrequency = MONTHLY, newStartDate = 2027-02-15)` on an `ONCE` liability due `2027-01-15` succeeds atomically (creating 2 new occurrences starting `2027-02-15`); omitting `newStartDate` is **rejected**.
- **41. Cancelled Sequence Never Reused (`DEF-DOM-134`):** With sequences `0 (MATCHED)`, `1 (EXPECTED)`, `2 (CANCELLED)`, extending assigns `contractualSequence = 3` (never `2`).
- **42. Case 4a Mixed-State Exact Arithmetic (`DEF-DOM-148`, `DEF-DOM-158`):** Liability has `2 MATCHED`, `1 PARTIAL`, `1 SKIPPED`, `1 overdue EXPECTED` (`P = 3` preserved unsettled), and `9 future EXPECTED` (`E = 9`, `C = 12`). Calling `Adjust(target = 12, newFrequency = QUARTERLY, newStartDate = validDate)` cancels all `9` eligible future `EXPECTED`, generates exactly `N_new = 12 - 3 = 9` quarterly occurrences (`authorizedNewCount = 9`), and results in `FinalUnsettledCount == 12`.
- **43. Card EMI Adjustment Frequency Guard (`DEF-DOM-136`):** Calling `Adjust(target = 12, newFrequency = QUARTERLY)` on a card EMI liability is **rejected** atomically.
- **44. Case 1 Non-Generating Snapshot (`DEF-DOM-138`, `DEF-DOM-147`):** After reducing a liability from `6` to `4`, the new snapshot has `generationEnabled = false` and `authorizedNewCount = 0`, never regenerating the 2 cancelled dates.
- **45. Delayed SMS on Archived Account (`DEF-DOM-140`):** A delayed SMS matching an `ARCHIVED` card stays `UNASSIGNED_ACCOUNT` (`signedEffect = 0`) so the archived card stays at `0L`.
- **46. Composite `(source, sourceMessageId)` & Pre-Cutoff Query (`DEF-DOM-145`, `DEF-DOM-155`, `DEF-DOM-156`, `DEF-DOM-159`, `DEF-DOM-167`):** Re-importing `(BANK_SMS, "msg-1")` matching a `DELETED_SOFT` row or a leg with `transferStatus = CANCELLED` is **rejected**; `BANK_SMS` with `sourceMessageId = null` is **rejected**; `(MANUAL, "id-1")` and `(BANK_SMS, "id-1")` do not collide. Canonical SMS fallback hash produces identical IDs for CRLF/LF, extra horizontal spaces, composed vs. decomposed Unicode NFC forms, lowercase vs. uppercase/spaced sender headers, and ISO vs. epoch representations of the same UTC instant. Querying `calculatedBalanceAt(a, openingCutoff - 1s)` fails with `BalanceUnavailableBeforeCutoff`.
- **47. `C == 0, T == 0, freqChanged` Rejected (`DEF-DOM-160`):** Calling `Adjust(target = 0, newFrequency = QUARTERLY)` on a fully settled liability fails with `FrequencyChangeRequiresPositiveTarget` without creating a snapshot.
- **48. `nextLocalIdx` Cross-Version Isolation (`DEF-DOM-161`, `DEF-DOM-171`):** v1 (`anchor = 2027-01-15, MONTHLY`) generated indices `0..11` (indices `10, 11` cancelled); v2 changed to `QUARTERLY` (`anchor = 2028-01-01`, index `0..3`); extending on a `MONTHLY` snapshot matching v1's anchor/frequency inspects only `sameCadenceFamily` (ignoring v2's quarterly indices).
- **49. Ordinary Liability Amount Edit Exact Dates & Interleaving Guard (`DEF-DOM-162`, `DEF-DOM-170`):** Changing `installmentPaise` with future `EXPECTED` dates `[Mar 10, Apr 10, May 10, Jun 10]` replaces them at the **exact same dates `[Mar 10, Apr 10, May 10, Jun 10]`** with monotonic `contractualSequence`s (zero schedule shift). If `Apr 10` has a `CONFIRMED` link while `Mar 10` is eligible, the edit is **rejected** (`InterleavedConfirmedOccurrence`).
- **50. Settled `ONCE` & `P == 0` Guard (`DEF-DOM-163`, `DEF-DOM-164`):** Extending a settled `ONCE` liability with `frequency = ONCE` fails (`SettledOnceLiabilityCannotExtend`). In Case 4 with `R` empty, `newStartDate < today` is **rejected**.
- **51. Case 3 Before Latest `MATCHED` Rejected (`DEF-DOM-168`):** Settled liability with latest `MATCHED` due `2027-12-15` rejects `Adjust(target = 2, newStartDate = 2027-11-15)` (`StartDateBeforeLastOccurrence`, zero snapshot created).
- **52. Case 4 Boundary Includes `MATCHED` (`DEF-DOM-169`):** With `MATCHED` due `2027-08-15` and latest `P` row due `2027-05-15`, Case 4 with `newStartDate = 2027-06-15` is **rejected** (`StartDateBeforeLastOccurrence`).
- **53. Overdue Case 2 Skips Past Cadence Date (`DEF-DOM-172`):** Last overdue installment is `Oct 15`, today is `Dec 29`, monthly candidate `Nov 15` is `< today`; Case 2 selects the first candidate `>= today` (`Jan 15`) instead of falsely rejecting.
- **54. Out-of-Interval Quota Atomic Rejection (`DEF-DOM-166`):** When any candidate in `[startLocalRecurrenceIndex, startLocalRecurrenceIndex + authorizedNewCount - 1]` falls `>= derivedEndDate`, the entire operation is **rejected** atomically with zero partial occurrences.

---

## Step 3 Final Freeze Checklist (v4.1 — **FROZEN**)

- [x] Complete independent cross-section inspection of v4.1 (`DEF-DOM-001`–`DEF-DOM-172`).
- [x] Two Section 5.3 errata folded in (`InterleavedRetainedOccurrence` over all of `R`; `generationEnabled = false, authorizedNewCount = 0` on eager in-place replacements).
- [x] **Step 3 frozen** → Step 4 unlocked (`11-LOGICAL-DATA-MODEL.md` & `10-SYSTEM-ARCHITECTURE.md`).
