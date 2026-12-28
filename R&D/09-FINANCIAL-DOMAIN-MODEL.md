# PaisaPilot — Core R&D v2.4: Financial Domain Model

**Document ID:** `09-FINANCIAL-DOMAIN-MODEL`  
**Review Stage:** **Step 3 — Financial Domain Model** (Revised v2.4 — Final Domain Integrity Corrections)  
**Status:** Revised Baseline — `DEF-DOM-001`–`DEF-DOM-026` Integrated for Final Cross-Section Inspection  
**Scope:** Conceptual domain model only. **No Room entities, SQL schemas, or application code.**

---

## Decision Register Summary

| ID | Decision | Resolution | Status |
| :--- | :--- | :--- | :---: |
| **D-01** | Account model | First-class `Account` entity (`BANK`, `CASH`, `WALLET`, `CREDIT_CARD`) | Approved |
| **D-02** | Emergency fund | Unified `FinancialGoal` with `GoalType` (`GENERAL`, `EMERGENCY_FUND`); removed from `FinancialProfile` | Approved |
| **D-03** | Actual vs. planned | Three separate concepts: **Planned**, **Actual**, and explicit **Reconciliation** record | Approved |
| **D-04** | Transfers & refunds | Explicit transaction types (`INCOME`, `EXPENSE`, `TRANSFER`, `REFUND`, `REVERSAL`, `ADJUSTMENT`) | Approved |
| **D-05** | Liability interest | `outstandingPaise` & `annualInterestRateBps` are **informational-only** snapshots; no amortization engine | Approved |
| **D-06** | Account balances | Maintain **both** calculated balance and manually confirmed balance snapshot separately; never silently overwrite one with the other | Approved |
| **D-07** | Historical records | Recurring-item edits affect **future** occurrences only; historical actual transactions remain unchanged | Approved |
| **D-08** | Credit cards | Purchases count as **immediate expenses**; card-bill settlements are **transfers**, not additional expenses | Approved |
| **D-09** | Multi-currency | INR-only UI & calculations for Core v1, with explicit `currencyCode` stored in the domain model | Approved |
| **D-10** | Emergency fund cardinality | At most **one active `EMERGENCY_FUND` goal** in Core v1 (enforced in the **domain layer**); archived/closed history preserved | Approved |

---

## 1. Domain Glossary & Definitions

| Term | Exact Domain Definition |
| :--- | :--- |
| **Total Liquid Cash** | Exact signed sum of active `BANK`, `CASH`, and `WALLET` account balances: $\sum_{a \in \{\text{BANK},\text{CASH},\text{WALLET}\}} \text{balance}(a)$. Negative `BANK` overdraft balances reduce this total directly (`DEF-DOM-007`). Excludes unused credit limits. |
| **Total Overdraft** | Reported separately as $\sum \lvert\text{balance}(a)\rvert$ for active `BANK` accounts where `balance(a) < 0`. |
| **Credit Limit** | Maximum borrowing capacity on a `CREDIT_CARD` (`creditLimitPaise`). **Never** counted as cash or spendable assets. |
| **Available Credit (Calculated)** | `(creditLimitPaise ?: 0) + balancePaise` for a `CREDIT_CARD`. Can be `< 0` (over-limit) or `> creditLimitPaise` (overpaid). Distinct from **Issuer-Reported Available Credit** (`reportedAvailableCreditPaise?`). |
| **Credit-Card Debt Owed** | $\sum \lvert\text{balance}(a)\rvert$ for active `CREDIT_CARD` accounts where `balance(a) < 0`. Represented **exclusively** by `Account(type = CREDIT_CARD)` (`DEF-DOM-001`). |
| **Non-Card Liability** | Separately tracked installment/loan obligation (`EMI`, `PERSONAL_LOAN`, `BORROWING`, `OTHER`). Never duplicates a credit-card revolving balance (`DEF-DOM-001`). |
| **Opening Balance Cutoff** | Exact instant (`openingBalanceCutoffAt: Instant`, UTC) paired with `openingBalanceZoneId`. Only posted transactions with `occurredAt > openingBalanceCutoffAt` (strictly after cutoff) enter the calculated balance (`DEF-DOM-004`). |
| **Account Balance (Calculated)** | `openingBalancePaise` + signed net effect of all posted transactions assigned to that account with `occurredAt > openingBalanceCutoffAt`. |
| **Account Balance (Confirmed)** | User-verified balance snapshot (`confirmedBalancePaise` at `confirmedAt: Instant`), stored independently from calculated balance (`D-06`). |
| **Reconciliation Drift** | `confirmedBalancePaise - calculatedBalancePaise` at the confirmation instant. |
| **Planned Cash Flow** | Expected future inflow or outflow (`PlannedIncome`, `Liability`, `PlannedExpense`) with a schedule rule and effective date range. |
| **Actual Transaction** | A real-world financial event (`Transaction`) recorded manually or parsed from a bank alert. |
| **Reconciliation Link** | Explicit N:M allocation record (`ReconciliationLink`) tying a `Transaction` to a `PlannedOccurrence`, capped on **both** sides (`DEF-DOM-003`). |
| **Goal Allocation (`ACCOUNT_LINKED`)** | Money earmarked inside a tracked liquid `Account` toward a `FinancialGoal`. Deducts from `Free Spendable Cash`; **never** creates an extra asset (`DEF-DOM-005`). |
| **Goal Allocation (`EXTERNAL_TRACKED`)** | Savings held **outside** tracked app accounts (e.g., an FD or cash envelope not entered as an `Account`) counted toward goal progress. **Never** deducts from tracked `Total Liquid Cash` and **never** increases `Total Liquid Cash` (`DEF-DOM-005`). |
| **Total Account-Linked Allocations** | Sum of all active `ACCOUNT_LINKED` allocations across **all active goals** (`GENERAL` and `EMERGENCY_FUND`), excluding `ARCHIVED` and `COMPLETED` goals (`DEF-DOM-016`). |
| **Emergency Fund Allocated** | Separate goal-progress metric: sum of active `ACCOUNT_LINKED` + `EXTERNAL_TRACKED` allocations on the single active `EMERGENCY_FUND` goal. |
| **Protected Reserve** | Synonym for the **Emergency Fund Allocated (`ACCOUNT_LINKED` subset)** when reporting emergency protection; **not** used in place of `Total Account-Linked Allocations` when computing `Free Spendable Cash` (`DEF-DOM-016`). |
| **Free Spendable Cash** | Exact formula: $\text{Total Liquid Cash} - \text{Total Account-Linked Allocations}$ (`DEF-DOM-016`). Every active goal allocation earmarked in a liquid account protects that money from ordinary spending. |
| **Scheduled Remaining Payments** | `installmentPaise × remainingInstallments`. Total future expected cash outflow—**never** labeled as "outstanding principal." |
| **Outstanding Principal Snapshot** | User-entered informational snapshot (`outstandingPaise`) from a lender statement. |

---

## 2. Entity Catalogue (Conceptual Domain Model)

Pure domain entities—no Room annotations, SQL types, or framework dependencies.

| # | Domain Entity | Core Purpose | Key Attributes |
| :---: | :--- | :--- | :--- |
| 1 | **`UserProfile`** | Identity, default currency & preferences | `id`, `displayName`, `defaultCurrency` (`"INR"`), `createdAt` |
| 2 | **`Account`** | First-class container of liquid cash or revolving card debt | `id`, `name`, `type` (`BANK`/`CASH`/`WALLET`/`CREDIT_CARD`), `providerName?`, `currencyCode`, `openingBalancePaise`, `openingBalanceCutoffAt: Instant`, `openingBalanceZoneId`, `confirmedBalancePaise?`, `confirmedAt?`, `creditLimitPaise?` (card only), `reportedAvailableCreditPaise?` (card only), `reportedAvailableCreditAt?`, `accountHint?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 3 | **`PlannedIncome`** | Scheduled recurring or one-off expected inflow | `id`, `name`, `amountPaise`, `currencyCode`, `frequency`, `anchorDate`, `scheduleVersion` *(starts at `1`)*, `effectiveFromDate`, `effectiveEndDate?`, `targetAccountId?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 4 | **`Liability`** | Non-revolving debt/installment obligation | `id`, `name`, `type` (`EMI`/`PERSONAL_LOAN`/`BORROWING`/`OTHER`), `linkedAccountId?` *(card account receiving EMI billing — see Section 7)*, `outstandingPaise?` *(info only)*, `annualInterestRateBps?` *(info only)*, `installmentPaise`, `remainingInstallments?`, `nextDueDate`, `scheduleVersion` *(starts at `1`)*, `effectiveFromDate`, `effectiveEndDate?`, `paymentAccountId?` *(settlement account for non-card liabilities; see Section 7)*, `currencyCode`, `status` (`ACTIVE`/`ARCHIVED`) |
| 5 | **`PlannedExpense`** | Scheduled recurring non-debt outflow | `id`, `name`, `category`, `amountPaise`, `currencyCode`, `frequency`, `anchorDate`, `scheduleVersion` *(starts at `1`)*, `effectiveFromDate`, `effectiveEndDate?`, `sourceAccountId?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 6 | **`PlannedOccurrence`** | Single expected instance of a planned item | `id`, `planType` (`INCOME`/`LIABILITY`/`EXPENSE`), `planId`, `dueDate`, `expectedAmountPaise`, `currencyCode`, `targetAccountId?` *(optional billing/payment account — see Section 7)*, `accountingRole` (`INCOME_INFLOW`/`EXPENSE_OUTFLOW`/`LIABILITY_DIRECT_PAYMENT`/`CARD_EMI_CHARGE`), `status` (`EXPECTED`/`PARTIAL`/`MATCHED`/`SKIPPED`/`CANCELLED`), `scheduleVersion` *(captures parent plan version at generation)* |
| 7 | **`Transaction`** | Real financial event (actual ledger entry) | `id`, `accountId?` *(strict bidirectional rule: `null` iff `assignmentStatus = UNASSIGNED_ACCOUNT`)*, `assignmentStatus` (`ASSIGNED`/`UNASSIGNED_ACCOUNT`), `type` (`INCOME`/`EXPENSE`/`TRANSFER`/`REFUND`/`REVERSAL`/`ADJUSTMENT`), `direction` (`INFLOW`/`OUTFLOW`), `amountPaise`, `currencyCode`, `category`, `merchant?`, `paymentRail?`, `accountHint?`, `occurredAt: Instant`, `occurredZoneId`, `source` (`MANUAL`/`BANK_SMS`), `sourceMessageId?`, `confidence`, `reviewed`, `originalTransactionId?` *(for `REFUND`/`REVERSAL`)*, `transferGroupId?` *(for `TRANSFER`)*, `transferStatus?` (`PENDING_PAIR`/`PAIRED`/`REVIEW_REQUIRED`/`CANCELLED`), `correctionGroupId?` *(required for paired transfer `REVERSAL` legs — see `DEF-DOM-018`, `DEF-DOM-026`)*, `reversesTransferGroupId?` *(references original `transferGroupId` for paired transfer `REVERSAL` legs)*, `status` (`POSTED`/`DELETED_SOFT`) |
| 8 | **`ReconciliationLink`** | Explicit N:M bridge between actuals and planned occurrences | `id`, `transactionId`, `occurrenceId`, `allocatedAmountPaise`, `matchType` (`AUTO_SUGGESTED`/`MANUAL_CONFIRMED`), `status` (`PENDING_CONFIRMATION`/`CONFIRMED`/`VOIDED`), `confirmedAt?`, `notes?` |
| 9 | **`FinancialGoal`** | Savings or emergency-fund target (`D-02`, `D-10`) | `id`, `name`, `goalType` (`GENERAL`/`EMERGENCY_FUND`), `targetPaise`, `currencyCode`, `targetDate?`, `priority`, `status` (`ACTIVE`/`COMPLETED`/`ARCHIVED`) |
| 10 | **`GoalAllocation`** | Tracks funded progress for a goal (`DEF-DOM-005`) | `id`, `goalId`, `allocationMode` (`ACCOUNT_LINKED`/`EXTERNAL_TRACKED`), `accountId?` *(required iff `ACCOUNT_LINKED`; must be `null` iff `EXTERNAL_TRACKED`)*, `allocatedPaise`, `externalLabel?`, `updatedAt` |

---

## 3. Entity Relationships

```mermaid
erDiagram
    UserProfile ||--o{ Account : owns
    UserProfile ||--o{ FinancialGoal : tracks
    Account ||--o{ Transaction : "posts (optional if unassigned)"
    Account ||--o{ GoalAllocation : "earmarks (ACCOUNT_LINKED only)"
    Account ||--o{ Liability : "optional billing reference (card EMI)"
    FinancialGoal ||--o{ GoalAllocation : "funded_by (linked or external)"
    PlannedIncome ||--o{ PlannedOccurrence : "generates (planType=INCOME)"
    Liability ||--o{ PlannedOccurrence : "generates (planType=LIABILITY)"
    PlannedExpense ||--o{ PlannedOccurrence : "generates (planType=EXPENSE)"
    Transaction ||--o{ ReconciliationLink : "allocated_to (sum <= tx.amount)"
    PlannedOccurrence ||--o{ ReconciliationLink : "satisfied_by (sum <= expected)"
    Transaction ||--o{ Transaction : "originalTransactionId (REFUND / REVERSAL)"
```

---

## 4. Account & Balance Semantics

### 4.1 Sign Convention & Credit-Card Representation (`DEF-DOM-001`)

| Account Type | `balancePaise` Meaning | `0` Means | Positive (`> 0`) Means | Negative (`< 0`) Means |
| :--- | :--- | :--- | :--- | :--- |
| **`BANK`** | Cash owned | Empty | Cash available | **Overdraft** (included signed in liquid cash) |
| **`CASH`** | Cash on hand | Empty | Cash available | Disallowed by validation (warning if import-induced) |
| **`WALLET`** | Stored value | Empty | Balance available | Disallowed by validation (warning if import-induced) |
| **`CREDIT_CARD`** | Net card position | Zero owed | **Overpaid** credit balance | **Amount owed** (e.g., `-₹12,500` = ₹12,500 due) |

**Credit-Card Available Credit Rules:**
- **Calculated Available Credit** = `(creditLimitPaise ?: 0) + balancePaise` (only defined when `creditLimitPaise != null`).
  - If `balancePaise = -2_700_000` and `creditLimitPaise = 2_500_000`, Calculated Available Credit = **`-200_000` (`₹2,000` over limit)**.
  - If `balancePaise = +100_000` (overpayment) and `creditLimitPaise = 2_500_000`, Calculated Available Credit = **`+2_600_000` (`₹26,000`)**.
- **Issuer-Reported Available Credit** (`reportedAvailableCreditPaise?`, e.g., from a bank SMS) is stored and displayed **separately** because pending pre-authorizations/holds may cause it to differ from the calculated figure.
- **Neither credit limit nor available credit is ever added to `Total Liquid Cash` or affordability cash.**

**No Credit-Card Debt Double-Counting (`DEF-DOM-001`):**
- `LiabilityType` **excludes** `CREDIT_CARD`. Revolving card debt lives **exclusively** on `Account(type = CREDIT_CARD)`.
- If a user converts a card purchase into a **Credit Card EMI**, it is modeled as `Liability(type = EMI, linkedAccountId = cardAccount.id)`:
  - Monthly EMI installments **are** projected as scheduled cash outflows on the card/payment account.
  - Because `linkedAccountId` points to an active `CREDIT_CARD` account, any principal **already billed** into the card's current statement balance must **never** be summed twice into Total Debt snapshots.

### 4.2 Opening Balance Cutoff Semantics & `signedEffect(t)` (`DEF-DOM-004`)
- Every `Account` stores `openingBalanceCutoffAt: Instant` (UTC) + `openingBalanceZoneId`.
- **Exact Rule (Strictly Exclusive):**
  $$\text{calculatedBalance}(a) = a.\text{openingBalancePaise} + \sum_{\substack{t \in \text{posted}(a) \\ t.\text{occurredAt} > a.\text{openingBalanceCutoffAt}}} \text{signedEffect}(t)$$
- **Formal `signedEffect(t)` Definition:**
  - Returns **`0`** if `t.assignmentStatus == UNASSIGNED_ACCOUNT`, `t.status == DELETED_SOFT`, or `t.transferStatus == CANCELLED`.
  - Otherwise, returns **`+t.amountPaise`** when `t.direction == INFLOW` and **`-t.amountPaise`** when `t.direction == OUTFLOW`.
  - Applies uniformly to `BANK`, `CASH`, `WALLET`, and `CREDIT_CARD` accounts under the Section 4.1 sign convention (e.g., an `OUTFLOW` on `CREDIT_CARD` decreases `balancePaise`, making debt more negative).
- A transaction occurring **at or before** `openingBalanceCutoffAt` (`occurredAt <= cutoff`) is considered **already included** in `openingBalancePaise` and is **not** re-applied.
- **UX Default When User Enters Only a Date:**
  - *"Balance at start of day (before today's transactions)"* → `localDate.atStartOfDay(zoneId).minusNanos(1)` (so all transactions on `localDate` **are** counted).
  - *"Balance right now / end of day (after today's transactions)"* → `nowInstant` or `localDate.plusDays(1).atStartOfDay(zoneId).minusNanos(1)` (so earlier transactions on `localDate` are **not** double-counted).
  - Manual entries with date-only input store `occurredAt` at noon (`12:00`) local time by default unless the user specifies an exact time, avoiding midnight boundary drift.

### 4.3 Calculated vs. Confirmed Balance & Operational Balance Policy (`D-06`, `DEF-DOM-009`)
- **Single Authoritative Balance Policy (`DEF-DOM-009`):** **`calculatedBalance` is the sole authoritative operational balance** used across **all** financial calculators:
  - `Total Liquid Cash`
  - `Free Spendable Cash`
  - `Protected Reserve` validation & account-level allocation caps
  - Emergency-fund over-allocation warnings
  - `ForecastEngine` opening balance
- **`confirmedBalancePaise` and `confirmedAt`** are stored independently as a **verification snapshot** only. Confirming a balance **never** silently overwrites `openingBalancePaise` or `calculatedBalance`.
- `drift = confirmedBalancePaise - calculatedBalancePaise` (computed at `confirmedAt`).
- If `drift != 0`, surface a non-blocking **Reconciliation Warning** with two explicit user actions:
  1. Post an explicit `ADJUSTMENT` transaction for `drift` (which brings `calculatedBalance` into alignment and is excluded from income/spending KPIs).
  2. Investigate and add missing transactions.
- **No calculator may independently switch between calculated and confirmed balances.** Any future "reset baseline" action must be an explicit domain operation that updates `openingBalancePaise` and `openingBalanceCutoffAt` together.

### 4.4 Total Liquid Cash & Free Spendable Cash (`DEF-DOM-007`, `DEF-DOM-016`)
- **Total Liquid Cash** (exact, no ambiguity):
  $$\text{Total Liquid Cash} = \sum_{a \in \text{active } \{\text{BANK},\text{CASH},\text{WALLET}\}} \text{balance}(a)$$
  Negative `BANK` overdraft balances **net downward** directly.
- **Total Account-Linked Allocations:**
  $$\text{Total Account-Linked Allocations} = \sum_{\substack{g \in \text{ACTIVE goals} \\ \text{alloc.mode} = \text{ACCOUNT\_LINKED}}} \text{alloc.allocatedPaise}$$
- **Free Spendable Cash (`DEF-DOM-016`):**
  $$\text{Free Spendable Cash} = \text{Total Liquid Cash} - \text{Total Account-Linked Allocations}$$
  `EmergencyFundAllocated` is reported separately as a goal-progress metric.
- **Credit-Card Purchases & Settlements (`D-08`):**
  - Card purchase → `EXPENSE` (`OUTFLOW`) on `CREDIT_CARD` → counts as spending immediately, decreases card net position.
  - Card bill payment → `TRANSFER` (`OUTFLOW` from `BANK`, `INFLOW` to `CREDIT_CARD`) → **zero** spending impact, reduces bank liquid cash by the payment amount, and reduces card debt simultaneously.

---

## 5. Planned vs. Actual Cash-Flow Lifecycle & Referential Integrity (`DEF-DOM-008`)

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

### Referential Integrity & Schedule-Edit Rules (`DEF-DOM-008`, `DEF-DOM-010`, `DEF-DOM-014`)
1. **Plan Reference Validity:** Every `PlannedOccurrence` carries `(planType, planId)`.
   - `planType = INCOME` → must reference an existing `PlannedIncome.id`.
   - `planType = LIABILITY` → must reference an existing `Liability.id`.
   - `planType = EXPENSE` → must reference an existing `PlannedExpense.id`.
2. **Never Hard-Delete Referenced Plans:** Once a plan has any `PlannedOccurrence` row with status `MATCHED`, `PARTIAL`, or `SKIPPED`, it **cannot** be hard-deleted. Deleting it sets `status = ARCHIVED` and `effectiveEndDate = today`.
3. **Schedule Versioning (`DEF-DOM-010`):**
   - `PlannedIncome`, `Liability`, and `PlannedExpense` each carry `scheduleVersion: Int`, initialized to `1` on creation.
   - Editing amount, frequency, or anchor date increments `scheduleVersion` (`v → v + 1`) on the plan record and sets `effectiveFromDate` (defaults to today).
   - Newly generated `PlannedOccurrence` rows capture the generating `scheduleVersion`.
   - Existing `MATCHED`, `PARTIAL`, and `SKIPPED` occurrences **retain their original `scheduleVersion`** forever (never mutated).
   - Only unlinked `EXPECTED` occurrences with `dueDate >= effectiveFromDate` are marked `CANCELLED`, and new `EXPECTED` occurrences are generated under the new version.
4. **Reopening & Guarded Reconciliation (`DEF-DOM-014`):**
   - `MATCHED` occurrences **can** be reopened (`MATCHED → PARTIAL` or `MATCHED → EXPECTED`) by voiding or reducing a confirmed `ReconciliationLink`—never by silently altering the underlying `Transaction`.
   - `SKIPPED` and `CANCELLED` occurrences **cannot** receive new `CONFIRMED` `ReconciliationLink`s. A `SKIPPED` occurrence must first be explicitly reopened (`SKIPPED → EXPECTED`); `CANCELLED` occurrences are terminal.
5. **Zero Double-Counting in Forecast (`D-03`):**
   - `MATCHED`, `SKIPPED`, and `CANCELLED` occurrences contribute `0` to forecast.
   - `PARTIAL` occurrences contribute `expectedAmountPaise - confirmedAllocatedPaise`.
   - `EXPECTED` occurrences contribute `expectedAmountPaise`.

---

## 6. Transaction Matrix, Transfers, Refunds & Reversals

### 6.1 Permitted `type × direction` Combination Matrix

| `Transaction.type` | Allowed `direction` | `accountId` Required? | `originalTransactionId` | `transferGroupId` / `transferStatus` | `correctionGroupId` / `reversesTransferGroupId` | Affects Income KPI? | Affects Spending KPI? |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **`INCOME`** | **`INFLOW` only** | Optional* | `null` | `null` | `null` | **Yes (`+`)** | No |
| **`EXPENSE`** | **`OUTFLOW` only** | Optional* | `null` | `null` | `null` | No | **Yes (`+`)** |
| **`TRANSFER`** | `INFLOW` **or** `OUTFLOW` | Required for `PAIRED` | `null` | **Required** (`PENDING_PAIR` / `PAIRED` / `REVIEW_REQUIRED`) | `null` | **No** | **No** |
| **`REFUND`** | **`INFLOW` only** | Optional* | Optional (must be `EXPENSE`) | `null` | `null` | **No** | **Yes (`-`)** |
| **`REVERSAL`** *(non-transfer)* | **Opposite of original** | Optional* | **Required** (non-`REVERSAL`, non-`PAIRED` `TRANSFER`) | `null` | `null` | Reverses original | Reverses original |
| **`REVERSAL`** *(paired transfer leg)* | **Opposite of original leg** | **Required** | **Required** (leg of `PAIRED` `TRANSFER`) | `null` | **Both Required** (`DEF-DOM-018`) | **No** | **No** |
| **`ADJUSTMENT`** | `INFLOW` **or** `OUTFLOW` | **Required** | `null` | `null` | `null` | **No** | **No** |

*\*Bidirectional Account Assignment Rule: `accountId == null` **if and only if** `assignmentStatus == UNASSIGNED_ACCOUNT`; `accountId != null` **if and only if** `assignmentStatus == ASSIGNED`. Accountless transactions are permitted only for unmapped SMS/manual entries (including single-leg `PENDING_PAIR`/`REVIEW_REQUIRED` transfers per `DEF-DOM-024`). They contribute `0` to every account balance until assigned, **cannot** transition to `PAIRED` until both legs are assigned to distinct accounts, **cannot** create `CONFIRMED` `ReconciliationLink`s, and **are** included in spending/income analytics (except transfers/adjustments) with an explicit "Unassigned account" completeness notice.*

### 6.2 Transfer Lifecycle States (`DEF-DOM-002`, `DEF-DOM-023`, `DEF-DOM-024`)

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAIR : Single-leg SMS imported
    [*] --> PAIRED : User creates 2-leg transfer manually
    PENDING_PAIR --> PAIRED : Matching opposite leg linked (equal amount, both assigned)
    PENDING_PAIR --> REVIEW_REQUIRED : Amount mismatch or duplicate leg found
    PENDING_PAIR --> CANCELLED : User cancels misclassified pending transfer
    REVIEW_REQUIRED --> PAIRED : User resolves legs & confirms match
    REVIEW_REQUIRED --> CANCELLED : User cancels invalid pending transfer
```

- **`PAIRED`:** Exactly **2** posted transactions sharing `transferGroupId`: one `OUTFLOW` on account A, one `INFLOW` on account B, equal `amountPaise`, `A.id != B.id`, **both `ASSIGNED`**. **A paired transfer has equal and opposite ledger effects across its two participating accounts. The sum of the signed ledger effects is zero. Its impact on `Total Liquid Cash` depends on the account types involved** (`DEF-DOM-017` — e.g., `BANK → CREDIT_CARD` decreases `Total Liquid Cash` by `amountPaise` while reducing card debt by the same amount; `BANK → BANK` leaves `Total Liquid Cash` unchanged).
- **`PENDING_PAIR`:** Exactly **1** recorded leg. Updates its assigned account's balance (`0` if `UNASSIGNED_ACCOUNT` per `DEF-DOM-024`) and remains **excluded** from Income and Spending KPIs.
- **`REVIEW_REQUIRED`:** Flagged mismatch (e.g., unequal fee-deducted legs or ambiguous pairing). Still excluded from Income/Spending KPIs until resolved or cancelled.
- **`CANCELLED` (`DEF-DOM-023`):** Explicit cancellation state for a misclassified single-leg `PENDING_PAIR` or `REVIEW_REQUIRED` transfer. Contributes `0` to `calculatedBalance` (`signedEffect = 0`), remains preserved in history, **cannot** be paired after cancellation, and creates **no** Income or Spending event. Posted `PAIRED` transfers **cannot** be `CANCELLED`—they must use paired `REVERSAL` corrections.

### 6.3 Refund, Reversal & Paired Transfer Correction Semantics (`DEF-DOM-006`, `DEF-DOM-011`, `DEF-DOM-013`)
- **`REFUND`:**
  - Always `INFLOW`, **never** counted as `INCOME` (reduces period spending instead).
  - Multiple **partial refunds** may reference the same original `EXPENSE`.
  - Unmatched refunds (`originalTransactionId == null`) remain `REFUND` and reduce total net spending without attaching to a single expense.
- **`REVERSAL`:**
  - **Required** `originalTransactionId` pointing to a posted non-`REVERSAL` transaction (**prevents reversal chains/loops**).
  - Represents a partial or full correction/undo of the original transaction (not limited to full cancellation).
  - `direction` **must** be strictly opposite to `original.direction`.
  - KPI effect strictly mirrors and negates `original`: reversing an `EXPENSE` reduces Spending; reversing an `INCOME` reduces Income; reversing a `REFUND` increases Spending back.
- **Net Effective Refund + Reversal Atomic Cap (`DEF-DOM-011`, `DEF-DOM-019`):**
  - For an original `EXPENSE` $e$, partial refunds and partial reversals may coexist using the **net effective adjustment** (so a reversed refund frees up refund capacity):
    $$\text{NetAdjustment}(e) = \sum_{\text{posted } r \in \text{REFUND}(e)} r.\text{amountPaise} \;+\; \sum_{\text{posted } v \in \text{DirectREVERSAL}(e)} v.\text{amountPaise} \;-\; \sum_{\text{posted } rv \in \text{ReversalOfRefund}(e)} rv.\text{amountPaise}$$
    where each `ReversalOfRefund` traces back to $e$ via its `originalTransactionId` pointing to refund $r$, and $r$'s `originalTransactionId` pointing to $e$.
  - **Enforced atomically:**
    $$0 \;\le\; \text{NetAdjustment}(e) \;\le\; e.\text{amountPaise}$$
  - For an original `INCOME` or `REFUND` $x$:
    $$0 \;\le\; \sum_{\text{posted } v \in \text{REVERSAL}(x)} v.\text{amountPaise} \;\le\; x.\text{amountPaise}$$
  - Breaching either bound fails atomically with a typed error (`RefundReversalCapExceeded`).
- **Paired Transfer Correction Rule (`DEF-DOM-013`, `DEF-DOM-018`, `DEF-DOM-026`):**
  - Individual legs of a **`PAIRED`** `TRANSFER` **cannot** be reversed with a single-leg `REVERSAL`.
  - Correcting a `PAIRED` transfer creates **two** new `Transaction(type = REVERSAL)` rows forming a `correctionGroupId`. For **every** `correctionGroupId`, all 7 integrity rules must hold atomically:
    1. **Exactly two** reversal legs belong to the `correctionGroupId`.
    2. Both legs reference the **same** `reversesTransferGroupId`.
    3. Each leg references **one distinct** original leg via `originalTransactionId` (duplicate references to the same leg are **rejected**).
    4. Both legs have **equal `amountPaise`** (`> 0`).
    5. Both legs have `direction` strictly **opposite** to their respective original leg's direction.
    6. Both original legs belong to the **same posted `PAIRED`** transfer (`transferStatus == PAIRED`).
    7. Both legs have `transferGroupId = null` and `transferStatus = null` (reversal rows, not a new transfer), and cumulative corrections across **all** `correctionGroupId`s for `reversesTransferGroupId` never exceed `original.amountPaise`.
  - The original `PAIRED` transfer remains unchanged in history.
  - Single-leg `PENDING_PAIR` or `REVIEW_REQUIRED` transfers are cancelled via `transferStatus = CANCELLED` (`DEF-DOM-023`), never leaving orphan half-pairs.

---

## 7. Liability & Debt Semantics — Including Card EMI Policy (`D-05`, `DEF-DOM-001`, `DEF-DOM-021`)

- `Liability` covers **non-revolving obligations only**: `EMI`, `PERSONAL_LOAN`, `BORROWING`, `OTHER`.
- Revolving credit-card debt lives strictly in `Account(type = CREDIT_CARD)`.
- `outstandingPaise` and `annualInterestRateBps` are **informational-only** snapshots—no amortization, interest accrual, or early-payoff calculations in Core v1.
- **Remaining Scheduled Payments** (`installmentPaise × remainingInstallments`) is **never** labeled or summed as "outstanding principal."
- **Authoritative Core v1 Card EMI Accounting & KPI Policy (`DEF-DOM-021` — Installment-Recognition Model):**
  1. **Original financed purchase:** **Not** recognized as a standalone `EXPENSE` on the credit card when tracked as a `Liability(type = EMI)`. (If an initial full-amount debit alert was imported before EMI conversion, it must be reversed or re-classified out of Spending.)
  2. **Monthly EMI installment & Spending KPI:** Each monthly EMI installment billed to the card **is** the single Spending KPI event (`installmentPaise` includes principal + interest as billed).
  3. **Actual transaction type:** Billed EMI posts as `Transaction(type = EXPENSE, direction = OUTFLOW, accountId = linkedAccountId)` on the `CREDIT_CARD` account.
  4. **Reconciliation:** The `PlannedOccurrence` carries `targetAccountId = linkedAccountId` and `accountingRole = CARD_EMI_CHARGE`, reconciling 1:1 with that monthly card `EXPENSE` transaction.
  5. **Card bill settlement:** Paying the credit-card statement from `BANK` is a `PAIRED` `TRANSFER` (`OUTFLOW` from `BANK`, `INFLOW` to `CREDIT_CARD`) — **never** a second `EXPENSE` and **never** increases Spending KPI.
  6. **Forecast separation:** Forecast explicitly separates **Projected Card-Debt Changes** (card EMI charge raises debt owed on `CREDIT_CARD`) from **Projected Liquid-Cash Outflows** (direct non-card obligations and planned card-bill settlement `TRANSFER`s from `BANK`). Both are **never** summed together as two independent expenses.
- A `Liability` installment must **never** also exist as a `PlannedExpense`.

---

## 8. Emergency Fund & Goal Semantics (`D-02`, `D-10`, `DEF-DOM-005`)

- **Single Active `EMERGENCY_FUND` Goal (`D-10`):** Enforced in the **domain layer** (`INV-11`) on create/reactivate. Archiving/closing an emergency-fund goal preserves history and allows creating a new active one.
- **Two Explicit Allocation Modes (`DEF-DOM-005`):**

| `allocationMode` | `accountId` | Counts Toward Goal Progress & Gap? | Deducts from `Free Spendable Cash`? | Increases `Total Liquid Cash`? |
| :--- | :---: | :---: | :---: | :---: |
| **`ACCOUNT_LINKED`** | **Required** (liquid account) | **Yes** | **Yes** *(all active goals; `EMERGENCY_FUND` subset also reported as `Protected Reserve`)* | **No** |
| **`EXTERNAL_TRACKED`** | **Must be `null`** | **Yes** | **No** (money is outside tracked accounts) | **No** |

- **Global Account-Level Allocation Cap & Lifecycle Authority (`DEF-DOM-015`, `DEF-DOM-025`):**
  - Every `GoalAllocation` requires `allocatedPaise >= 0` and matching `currencyCode` with its parent `FinancialGoal` (and linked `Account` when `ACCOUNT_LINKED`).
  - For any liquid `Account` $a$, the cap applies across **all active `ACCOUNT_LINKED` allocations across ALL active goals** (`GENERAL` and `EMERGENCY_FUND`), **excluding** `ARCHIVED` and `COMPLETED` goals:
    $$\sum_{\substack{g \in \text{ACTIVE goals} \\ \text{alloc.accountId} = a.\text{id} \\ \text{alloc.mode} = \text{ACCOUNT\_LINKED}}} \text{alloc.allocatedPaise} \;\le\; \max(0,\; \text{calculatedBalance}(a))$$
  - **Strict Cap vs. Real-World Outflow:** Adding or increasing an `ACCOUNT_LINKED` allocation beyond available unallocated balance is **rejected** with a typed domain error (`AllocationExceedsBalance`). A real-world outflow that drops `calculatedBalance(a)` below existing active allocations is **accepted** and emits a non-blocking `ReserveBreachedWarning`.
  - **Single Authoritative Release Rule (`DEF-DOM-025`):** **`FinancialGoal.status` is the sole authority** for whether an allocation is active. Allocations belonging to `ARCHIVED` or `COMPLETED` goals are automatically excluded from active caps and `Total Account-Linked Allocations` calculations, **while preserving their original `allocatedPaise` values for historical reporting** (never zeroed!).
  - **No Double-Counting Boundary (`EXTERNAL_TRACKED`):** Because external accounts are outside PaisaPilot's visibility, the domain enforces structural separation (`accountId == null`) while the UI requires explicit user attestation: *"Only record savings held outside accounts you track in PaisaPilot."*
- **Emergency Fund Gap:**
  $$\text{emergencyFundGap} = \max\!\left(0,\; \text{activeEF.targetPaise} - \sum_{\text{all active allocations on activeEF}} \text{allocatedPaise}\right)$$
- **Goals Are Not Spending:** Creating or funding a goal is neither an `EXPENSE` nor a cash outflow in `ForecastEngine`.

---

## 9. Reconciliation Rules (`DEF-DOM-003`, `DEF-DOM-012`, `DEF-DOM-014`)

### 9.1 Transaction × PlannedOccurrence Compatibility Matrix (`DEF-DOM-012`)

| `Transaction.type` | Compatible `PlannedOccurrence.planType` | Notes |
| :--- | :--- | :--- |
| **`INCOME`** | `INCOME` only | Reject matching against `EXPENSE` or `LIABILITY` |
| **`EXPENSE`** | `EXPENSE` or `LIABILITY` | Reject matching against `INCOME` |
| **`TRANSFER`** | **Disallowed** for `INCOME`/`EXPENSE`; `LIABILITY` only for explicit non-card debt payment leg | Card-bill settlement transfers never reconcile to `EXPENSE` or `INCOME` |
| **`REFUND`** | **Disallowed** | Reduces spending via `originalTransactionId`; does not satisfy a planned occurrence |
| **`REVERSAL`** | **Disallowed** | Reverses original transaction; if original was reconciled, user must review/void its `ReconciliationLink` |
| **`ADJUSTMENT`** | **Disallowed** | Balance drift correction only |

**Accountless Transactions (`assignmentStatus = UNASSIGNED_ACCOUNT`):**
- **Disallowed** from creating `CONFIRMED` `ReconciliationLink`s until assigned to an `Account`.
- May still appear as `AUTO_SUGGESTED` candidates with a prompt: *"Assign an account to confirm this match."*

### 9.2 Allocation Caps, Atomicity & Status Derivation

1. **Both Allocation Caps Enforced Atomically:**
   - **Transaction cap:** For every `Transaction` $t$,
     $$\sum_{\substack{r \in \text{CONFIRMED links} \\ r.\text{transactionId} = t.\text{id}}} r.\text{allocatedAmountPaise} \;\le\; t.\text{amountPaise}$$
   - **Occurrence cap:** For every `PlannedOccurrence` $o$,
     $$\sum_{\substack{r \in \text{CONFIRMED links} \\ r.\text{occurrenceId} = o.\text{id}}} r.\text{allocatedAmountPaise} \;\le\; o.\text{expectedAmountPaise}$$
2. **Atomic Concurrency Guarantee:** Confirming, updating, or voiding a `ReconciliationLink` executes inside a single serialized atomic transaction that re-reads both current sums before committing. Concurrent attempts that would breach either cap fail with a typed domain error (`AllocationCapExceeded`).
3. **Occurrence Status Derivation (Deterministic):**
   - `confirmedSum == 0` → `EXPECTED` (unless manually `SKIPPED`/`CANCELLED`)
   - `0 < confirmedSum < expectedAmountPaise` → `PARTIAL`
   - `confirmedSum == expectedAmountPaise` → `MATCHED`
4. **Soft-Delete Effect on Reconciliation:** Soft-deleting a `Transaction` (`status = DELETED_SOFT`) **atomically marks all of its `CONFIRMED` `ReconciliationLink`s as `VOIDED`** and deterministically recomputes each affected `PlannedOccurrence.status` (`MATCHED → PARTIAL / EXPECTED`, `PARTIAL → EXPECTED`).
5. **Candidate-Generation Heuristic Only:** The `±7 day` date window + amount/direction/accountHint check **only generates `AUTO_SUGGESTED` candidates**. It **never** silently confirms a match without explicit user action.

---

## 10. Domain Invariants & Edge Cases

| ID | Invariant | Enforcement |
| :--- | :--- | :--- |
| **INV-01** | Every monetary value is integer `Long` paise in its declared `currencyCode`. | Pure Kotlin math; `Math.addExact` / `Math.subtractExact` |
| **INV-02** | `currencyCode` must match across account & transactions in Core v1 (`"INR"`). | Typed domain error on mismatch |
| **INV-03** | Unused `creditLimitPaise` and available credit are never included in `Total Liquid Cash` or `Free Spendable Cash`. | Domain balance calculator + unit tests |
| **INV-04a** | Every **`PAIRED`** `TRANSFER` has exactly 2 posted legs (`OUTFLOW` + `INFLOW`) with distinct `accountId`s, shared `transferGroupId`, equal `amountPaise`, and equal-and-opposite ledger effects summing to `0`. Its impact on `Total Liquid Cash` depends on the participating account types (`DEF-DOM-002`, `DEF-DOM-017`). | Atomic create/pair validation |
| **INV-04b** | Every **`PENDING_PAIR`** or **`REVIEW_REQUIRED`** `TRANSFER` has 1 leg (or flagged legs), updates its assigned account balance (`0` if `UNASSIGNED_ACCOUNT`), and is excluded from Income & Spending KPIs. A **`CANCELLED`** pending transfer contributes `0` to balances and cannot be paired (`DEF-DOM-002`, `DEF-DOM-023`, `DEF-DOM-024`). | KPI aggregator & balance calculator |
| **INV-05** | `REFUND` never increases Income KPI; reduces Spending KPI. Expense-level cumulative refunds and direct reversals obey $0 \le \text{NetAdjustment}(e) \le e.\text{amountPaise}$ (`INV-18`), and reversals of any individual refund $r$ obey $0 \le \sum \text{Reversal}(r) \le r.\text{amountPaise}$ (`DEF-DOM-020`). | Atomic check on link (`DEF-DOM-006`, `DEF-DOM-019`, `DEF-DOM-020`) |
| **INV-06** | Neither `ACCOUNT_LINKED` nor `EXTERNAL_TRACKED` `GoalAllocation` ever increases `Total Liquid Cash`. **All active `ACCOUNT_LINKED` allocations across all active goals** deduct from `Total Liquid Cash` to produce `Free Spendable Cash` (`DEF-DOM-005`, `DEF-DOM-016`). | Domain reserve calculator |
| **INV-07** | Editing/archiving a planned schedule never alters posted `Transaction` rows or `MATCHED`/`PARTIAL` past occurrences. | Future-only effective dates (`DEF-DOM-008`) |
| **INV-08a** | `sum(CONFIRMED allocations for transaction) <= transaction.amountPaise`. | Atomic transaction check (`DEF-DOM-003`) |
| **INV-08b** | `sum(CONFIRMED allocations for occurrence) <= occurrence.expectedAmountPaise`. | Atomic transaction check (`DEF-DOM-003`) |
| **INV-09** | `ForecastEngine` excludes `MATCHED`/`SKIPPED`/`CANCELLED` occurrences and reduces `PARTIAL` occurrences by `confirmedAllocatedPaise`. | Forecast occurrence filter |
| **INV-10** | Archiving an `Account` with posted transactions is soft-archive (`ARCHIVED`); never cascade hard-deletes history. | Repository + domain guard |
| **INV-11** | At most **one active `EMERGENCY_FUND` goal** exists at any time (`D-10`); archived/completed history preserved. | Domain check on create/reactivate |
| **INV-12** | Only transactions with `occurredAt > openingBalanceCutoffAt` contribute to `calculatedBalance` (`DEF-DOM-004`). | Balance calculator strict-after predicate |
| **INV-13** | Revolving credit-card debt lives exclusively in `Account(type = CREDIT_CARD)`; `LiabilityType` excludes `CREDIT_CARD` (`DEF-DOM-001`). | Domain type system + aggregation guard |
| **INV-14** | `REVERSAL` must reference a posted non-`REVERSAL` transaction, have opposite `direction`, and cumulative reversals `<= original.amountPaise` (`DEF-DOM-006`). | Domain guard (no loops) |
| **INV-15** | Every `Transaction` obeys the Section 6.1 `type × direction` matrix. | Constructor / domain validator |
| **INV-16** | `calculatedBalance` is the sole authoritative operational balance for cash, reserve, warning, and forecast calculations (`DEF-DOM-009`). | Domain service contract |
| **INV-17** | Every `PlannedOccurrence` retains the `scheduleVersion` of the parent plan that generated it (`DEF-DOM-010`). | Schedule generator & edit guard |
| **INV-18** | For an original `EXPENSE` $e$, $0 \le \text{NetAdjustment}(e) \le e.\text{amountPaise}$ atomically, where reversed refunds restore refund capacity (`DEF-DOM-011`, `DEF-DOM-019`). | Atomic transaction guard |
| **INV-19** | Every `CONFIRMED` `ReconciliationLink` obeys the Section 9.1 compatibility matrix and requires an `ASSIGNED` transaction on an `EXPECTED`/`PARTIAL` occurrence (`DEF-DOM-012`, `DEF-DOM-014`). | Reconciliation domain validator |
| **INV-20** | Legs of a `PAIRED` `TRANSFER` cannot be reversed individually. Every `correctionGroupId` contains **exactly 2** equal-amount opposite-direction `REVERSAL` legs referencing **distinct** original legs of the **same posted `PAIRED`** transfer via `originalTransactionId` and `reversesTransferGroupId`, with `transferGroupId = null` / `transferStatus = null`, and cumulative corrections `<= original.amountPaise` (`DEF-DOM-013`, `DEF-DOM-018`, `DEF-DOM-026`). | Atomic transfer-correction guard |
| **INV-21** | Global active `ACCOUNT_LINKED` allocations on liquid account $a$ across **all active goals** are capped at `max(0, calculatedBalance(a))` (`allocatedPaise >= 0`, matching `currencyCode`). `FinancialGoal.status` is the sole activity authority; archived/completed goal allocations are preserved historically (`DEF-DOM-015`, `DEF-DOM-025`). | Goal allocation validator |

---

## 11. Domain Consistency Corrections (`DEF-DOM-001` – `DEF-DOM-008`)

### `DEF-DOM-001` — Credit-Card Liability Duplication
1. **Problem statement:** Having both `Account(type = CREDIT_CARD)` and `Liability(type = CREDIT_CARD)` allows the same debt to be counted twice in debt totals.
2. **Existing conflicting definitions:** v2.0 draft had `CREDIT_CARD` in both `Account.type` and `Liability.type`.
3. **Approved resolution:** Revolving card balance lives **exclusively** on `Account(type = CREDIT_CARD)`. `LiabilityType` excludes `CREDIT_CARD`. Credit-card EMIs use `Liability(type = EMI, linkedAccountId = cardAccount.id)` without double-counting billed card balance.
4. **Affected entities:** `Account`, `Liability`.
5. **Affected invariants:** `INV-03`, `INV-13`.
6. **Testable acceptance criteria:**
   - Given a `CREDIT_CARD` account with balance `-2_500_000L` (`₹25,000` due), Total Credit-Card Debt Owed equals `2_500_000L` and cannot be paired with a duplicate `LiabilityType.CREDIT_CARD` row.
   - `Liability` creation rejects `type = CREDIT_CARD`.

### `DEF-DOM-002` — Incomplete Transfer Contradiction
1. **Problem statement:** `INV-04` required every transfer to be a zero-sum pair, while Section 6 permitted single-leg incomplete transfers.
2. **Existing conflicting definitions:** v2.0 `INV-04` vs. v2.0 Section 6 ("Incomplete Transfer Rule").
3. **Approved resolution:** Added `transferStatus` (`PENDING_PAIR`, `PAIRED`, `REVIEW_REQUIRED`) and split `INV-04` into `INV-04a` (paired zero-sum) and `INV-04b` (pending/review single-leg excluded from income/spending).
4. **Affected entities:** `Transaction`.
5. **Affected invariants:** `INV-04a`, `INV-04b`, `INV-15`.
6. **Testable acceptance criteria:**
   - Single-leg `TRANSFER` (`PENDING_PAIR`) reduces its source account balance by `amountPaise` while contributing `0` to Income and Spending KPIs.
   - `PAIRED` transfer with unequal legs or identical `accountId`s is rejected by domain validation.

### `DEF-DOM-003` — Reconciliation Allocation Cap Incomplete
1. **Problem statement:** Only transaction allocations were capped; multiple transactions could over-allocate a single planned occurrence.
2. **Existing conflicting definitions:** v2.0 `INV-08` capped transaction sum only; omitted occurrence sum cap and concurrency rule.
3. **Approved resolution:** Added `INV-08b` capping occurrence allocations at `expectedAmountPaise`, serialized both checks inside an atomic unit of work, and defined deterministic status derivation (`EXPECTED` / `PARTIAL` / `MATCHED`).
4. **Affected entities:** `ReconciliationLink`, `PlannedOccurrence`, `Transaction`.
5. **Affected invariants:** `INV-08a`, `INV-08b`, `INV-09`.
6. **Testable acceptance criteria:**
   - Given a `₹10,000` planned rent occurrence already allocated `₹8,000` from Transaction A, attempting to confirm `₹8,000` from Transaction B fails with `AllocationCapExceeded`; allocating `₹2,000` succeeds and transitions occurrence to `MATCHED`.

### `DEF-DOM-004` — Opening Balance Date Ambiguity
1. **Problem statement:** Strict greater-than on `openingBalanceAsOfEpochDay` left same-day transactions ambiguous across time zones.
2. **Existing conflicting definitions:** v2.0 Section 4.2 used date-only `openingBalanceDate` with `>`.
3. **Approved resolution:** Replaced with `openingBalanceCutoffAt: Instant` + `openingBalanceZoneId` and strict-after predicate (`occurredAt > cutoff`). Documented explicit UX defaults for date-only input.
4. **Affected entities:** `Account`, `Transaction`.
5. **Affected invariants:** `INV-12`.
6. **Testable acceptance criteria:**
   - A transaction with `occurredAt == openingBalanceCutoffAt` is **excluded** from `calculatedBalance`.
   - A transaction 1 ms after `openingBalanceCutoffAt` is **included**.

### `DEF-DOM-005` — Emergency-Fund Allocation Inconsistency
1. **Problem statement:** Unlinked manual progress was mentioned in prose without a model or reserve-calculation rule.
2. **Existing conflicting definitions:** v2.0 Section 1 (protected reserve = active `GoalAllocation`) vs. Section 2 note ("unlinked allocation").
3. **Approved resolution:** Added `allocationMode` (`ACCOUNT_LINKED` vs. `EXTERNAL_TRACKED`) to `GoalAllocation`. Only `ACCOUNT_LINKED` deducts from `Free Spendable Cash`; both count toward goal progress; neither creates an asset.
4. **Affected entities:** `GoalAllocation`, `FinancialGoal`, `Account`.
5. **Affected invariants:** `INV-06`.
6. **Testable acceptance criteria:**
   - Liquid cash `₹40,000`, `ACCOUNT_LINKED` allocation `₹25,000`, `EXTERNAL_TRACKED` FD `₹15,000`, target `₹60,000` → Emergency Fund Progress = `₹40,000`, Gap = `₹20,000`, Total Liquid Cash = `₹40,000`, Free Spendable Cash = `₹15,000`.

### `DEF-DOM-006` — Refund & Reversal Semantics
1. **Problem statement:** Missing rules for partial refunds, cumulative caps, reversal directions, and reversal loops.
2. **Existing conflicting definitions:** v2.0 Section 6 summarized refund/reversal in one sentence each.
3. **Approved resolution:** Defined strict `REFUND` & `REVERSAL` rules in Section 6.3 (`originalTransactionId`, opposite direction, non-`REVERSAL` target preventing loops, cumulative cap `<= original.amountPaise`, exact KPI negation).
4. **Affected entities:** `Transaction`.
5. **Affected invariants:** `INV-05`, `INV-14`, `INV-15`.
6. **Testable acceptance criteria:**
   - Attempting to reverse a `REVERSAL` fails with domain error.
   - Two refunds of `₹600` + `₹500` against a `₹1,000` expense fail on the second refund (`CapExceeded`).

### `DEF-DOM-007` — Total Liquid Cash & Overdraft Formula
1. **Problem statement:** "Clamped or net of overdraft" left two conflicting formulas.
2. **Existing conflicting definitions:** v2.0 Section 4.1 phrased liquid cash ambiguously.
3. **Approved resolution:** Committed to exact signed net sum of active `BANK`, `CASH`, and `WALLET` accounts (negative `BANK` overdraft nets downward). `Total Overdraft` reported separately as a positive figure.
4. **Affected entities:** `Account`.
5. **Affected invariants:** `INV-03`, `INV-06`.
6. **Testable acceptance criteria:**
   - `BANK #1 = +₹10,000`, `BANK #2 = -₹2,000` (overdraft), `CASH = +₹1,000`, `CREDIT_CARD = -₹5,000` → `Total Liquid Cash = ₹9,000`, `Total Overdraft = ₹2,000`, `Credit-Card Debt Owed = ₹5,000`.

### `DEF-DOM-008` — Planned Occurrence Referential Integrity
1. **Problem statement:** `planType` + `planId` lacked deletion/archive and schedule-edit integrity rules.
2. **Existing conflicting definitions:** v2.0 Section 2 listed `planType`/`planId` without lifecycle guarantees.
3. **Approved resolution:** Referenced plans can never be hard-deleted (archived via `status = ARCHIVED` + `effectiveEndDate`). Edits increment `scheduleVersion` and only cancel/regenerate unlinked future `EXPECTED` occurrences (`dueDate >= effectiveFromDate`).
4. **Affected entities:** `PlannedIncome`, `Liability`, `PlannedExpense`, `PlannedOccurrence`, `ReconciliationLink`.
5. **Affected invariants:** `INV-07`, `INV-09`.
6. **Testable acceptance criteria:**
   - Editing a `PlannedExpense` amount from `₹10,000` to `₹12,000` effective next month leaves last month's `MATCHED` `₹10,000` occurrence intact, cancels future unlinked `EXPECTED` `₹10,000` occurrences, and generates future `₹12,000` occurrences.

---

## Step 3 Completion Checklist (Ready for Re-Inspection)

- [x] `DEF-DOM-001` — Credit-card account & liability representation cannot double-count debt.
- [x] `DEF-DOM-002` — Pending, review, and paired transfer invariants are distinct.
- [x] `DEF-DOM-003` — Both transaction and planned-occurrence reconciliation caps + concurrency defined.
- [x] `DEF-DOM-004` — Opening-balance cutoff instant (`>`) & timezone UX rules unambiguous.
- [x] `DEF-DOM-005` — `ACCOUNT_LINKED` vs. `EXTERNAL_TRACKED` goal allocation semantics defined.
- [x] `DEF-DOM-006` — Refund & reversal lifecycle (caps, direction, no loops) fully specified.
- [x] `DEF-DOM-007` — Exact `Total Liquid Cash` and `Total Overdraft` formulas defined.
- [x] `DEF-DOM-008` — Planned occurrence referential integrity & schedule-edit behavior defined.
- [x] Additional observations integrated: credit-card over-limit/overpayment vs. issuer-reported available credit, `type × direction` matrix, accountless transaction rules, ±7-day candidate heuristic disclaimer.

---

## 12. Final Domain Consistency Corrections (`DEF-DOM-009` – `DEF-DOM-015`)

### `DEF-DOM-009` — Authoritative Operational Balance Policy
- **Resolution:** `calculatedBalance` is the single authoritative balance for `Total Liquid Cash`, `Free Spendable Cash`, `Protected Reserve` validation, allocation warnings, and `ForecastEngine` opening balance. `confirmedBalance` is an independent snapshot; drift triggers a warning only.
- **Affected entities & invariants:** `Account`, `INV-16`.
- **Testable acceptance criterion:** With `calculated = ₹20,000`, `confirmed = ₹18,000`, and `ACCOUNT_LINKED` EF allocation `₹15,000`, `Free Spendable Cash = ₹5,000` **and** a non-blocking Reconciliation Warning reports `drift = -₹2,000`.

### `DEF-DOM-010` — Parent Plan `scheduleVersion`
- **Resolution:** Added `scheduleVersion: Int` (initial `1`) to `PlannedIncome`, `Liability`, and `PlannedExpense`. Edits increment version (`v → v + 1`) and generate new `EXPECTED` occurrences tagged with the new version; historical `MATCHED`/`PARTIAL`/`SKIPPED` occurrences retain their original version.
- **Affected entities & invariants:** `PlannedIncome`, `Liability`, `PlannedExpense`, `PlannedOccurrence`, `INV-17`.
- **Testable acceptance criterion:** After editing a v1 `PlannedExpense` to v2 effective next month, past `MATCHED` occurrence retains `scheduleVersion = 1` and new future `EXPECTED` occurrences carry `scheduleVersion = 2`.

### `DEF-DOM-011` — Combined Refund + Reversal Cumulative Cap
- **Resolution:** Enforced atomically that for any original `EXPENSE`, `sum(REFUND) + sum(REVERSAL) <= original.amountPaise`. Partial refunds and partial reversals may coexist only within that combined limit.
- **Affected entities & invariants:** `Transaction`, `INV-18`.
- **Testable acceptance criterion:** On a `₹1,000` expense with a posted `₹600` refund, attempting a `₹600` reversal fails with `RefundReversalCapExceeded`; a `₹400` reversal succeeds and yields net spending `₹0`.

### `DEF-DOM-012` — Reconciliation Compatibility Matrix
- **Resolution:** Added Section 9.1 compatibility matrix preventing cross-direction matches (e.g., `EXPENSE` ↔ `INCOME`), disallowing `REFUND`/`REVERSAL`/`ADJUSTMENT` reconciliation, restricting `TRANSFER` from matching ordinary `INCOME`/`EXPENSE`, and blocking `UNASSIGNED_ACCOUNT` transactions from `CONFIRMED` links until assigned.
- **Affected entities & invariants:** `ReconciliationLink`, `Transaction`, `PlannedOccurrence`, `INV-19`.
- **Testable acceptance criterion:** Attempting to confirm a link between `Transaction(type = EXPENSE)` and `PlannedOccurrence(planType = INCOME)` fails with a typed compatibility error.

### `DEF-DOM-013` — Paired Transfer Correction Rules *(Updated to v2.3/v2.4 Model — `DEF-DOM-022`)*
- **Resolution:** Single-leg reversal of a `PAIRED` transfer is forbidden. Corrections create **two** new `Transaction(type = REVERSAL)` legs sharing a new `correctionGroupId` and referencing the original group via `reversesTransferGroupId` (with `transferGroupId = null` and `transferStatus = null`), obeying all 7 group-integrity rules in Section 6.3 (`DEF-DOM-026`) and preserving the original transfer history.
- **Affected entities & invariants:** `Transaction`, `INV-20`.
- **Testable acceptance criterion:** Attempting to reverse only the `OUTFLOW` leg of a `PAIRED` transfer fails; a paired correction creates two equal opposite `REVERSAL` legs referencing distinct original legs with shared `correctionGroupId` and `reversesTransferGroupId = original.transferGroupId`.

### `DEF-DOM-014` — Complete Reconciliation Occurrence State Diagram
- **Resolution:** Added `MATCHED → PARTIAL`, `MATCHED → EXPECTED`, `PARTIAL → EXPECTED`, and `SKIPPED → EXPECTED` transitions. Disallowed confirming links on `SKIPPED`/`CANCELLED` occurrences.
- **Affected entities & invariants:** `PlannedOccurrence`, `ReconciliationLink`, `INV-19`.
- **Testable acceptance criterion:** Voiding the sole `CONFIRMED` link on a `MATCHED` occurrence transitions it back to `EXPECTED`; attempting to confirm a link on a `SKIPPED` occurrence fails until reopened.

### `DEF-DOM-015` — Global Goal Allocation Cap & Release Rules
- **Resolution:** Account-level `ACCOUNT_LINKED` cap applies across **all active goals** referencing that liquid account (excluding `ARCHIVED`/`COMPLETED`). Closing/archiving a goal releases its linked allocations back to `Free Spendable Cash`. Added explicit user attestation boundary for `EXTERNAL_TRACKED`.
- **Affected entities & invariants:** `GoalAllocation`, `FinancialGoal`, `Account`, `INV-21`.
- **Testable acceptance criterion:** On a liquid account with `calculatedBalance = ₹20,000` and `₹12,000` already allocated to `GENERAL` Goal A, attempting to allocate `₹10,000` to `EMERGENCY_FUND` Goal B breaches the global cap (`₹22,000 > ₹20,000`); archiving Goal A releases `₹12,000` back to `Free Spendable Cash`.

---

## Step 3 Final Checklist (v2.2)

- [x] `DEF-DOM-009` — Single authoritative operational balance policy (`calculatedBalance`).
- [x] `DEF-DOM-010` — `scheduleVersion` modeled on all three parent plans & preserved on occurrences.
- [x] `DEF-DOM-011` — Combined refund/reversal cap (refined to net effective formula in `DEF-DOM-019`).
- [x] `DEF-DOM-012` — Reconciliation compatibility matrix & accountless-transaction rule.
- [x] `DEF-DOM-013` — Paired transfer correction rule (model fields added in `DEF-DOM-018`).
- [x] `DEF-DOM-014` — Full occurrence state diagram including reopening & `SKIPPED`/`CANCELLED` guards.
- [x] `DEF-DOM-015` — Global account-level `ACCOUNT_LINKED` cap across all active goals + release rule.

---

## 13. Final Financial Consistency Corrections (`DEF-DOM-016` – `DEF-DOM-019` & Card EMI Flow)

### `DEF-DOM-016` — Goal Allocation vs. Free Spendable Cash Contradiction
- **Resolution:** Separated `Total Account-Linked Allocations` (all active `ACCOUNT_LINKED` allocations across **all active goals**) from `Emergency Fund Allocated` (goal-progress metric). Defined `Free Spendable Cash = Total Liquid Cash - Total Account-Linked Allocations`.
- **Affected sections & invariants:** Section 1 Glossary, Section 4.4, Section 8, `INV-06`.
- **Testable acceptance criterion:** `BANK = ₹30,000`, `GENERAL` goal allocation `₹10,000`, `EMERGENCY_FUND` allocation `₹5,000` → `Total Liquid Cash = ₹30,000`, `Total Account-Linked Allocations = ₹15,000`, `Free Spendable Cash = ₹15,000`, `Emergency Fund Allocated = ₹5,000`.

### `DEF-DOM-017` — Paired Transfer Zero-Sum Wording
- **Resolution:** Replaced *"zero net cash effect"* with exact accounting phrasing: equal and opposite ledger effects summing to `0`; impact on `Total Liquid Cash` depends on the participating account types.
- **Affected sections & invariants:** Section 6.2, `INV-04a`, `DEF-DOM-002`.
- **Testable acceptance criterion:** `BANK → CREDIT_CARD` transfer of `₹5,000` → `Total Liquid Cash` decreases by `₹5,000`, `Credit-Card Debt Owed` decreases by `₹5,000`, signed ledger sum = `0`, and `Income`/`Spending` KPIs remain unchanged.

### `DEF-DOM-018` — Paired Transfer Reversal Entity & Matrix Alignment
- **Resolution:** Added `correctionGroupId?` and `reversesTransferGroupId?` to `Transaction`, added a dedicated `REVERSAL (paired transfer leg)` row in Section 6.1, kept `transferGroupId = null` / `transferStatus = null` on reversal rows, preserved the original paired transfer, and capped cumulative partial paired corrections at `original.amountPaise`.
- **Affected sections & invariants:** Section 2 (`Transaction`), Section 6.1, Section 6.3, `INV-20`.
- **Testable acceptance criterion:** Reversing a `PAIRED` `₹5,000` transfer creates two equal `REVERSAL` legs with opposite directions, shared `correctionGroupId`, and `reversesTransferGroupId = original.transferGroupId`. Attempting a `₹6,000` cumulative paired correction fails.

### `DEF-DOM-019` — Net Effective Refund & Reversal Cap (Reversed Refund Edge Case)
- **Resolution:** Defined $\text{NetAdjustment}(e) = \sum \text{Refunds}(e) + \sum \text{DirectReversals}(e) - \sum \text{ReversalsOfRefunds}(e)$ with atomic invariant $0 \le \text{NetAdjustment}(e) \le e.\text{amountPaise}$. `ReversalOfRefund` traces back to $e$ via the refund's `originalTransactionId`.
- **Affected sections & invariants:** Section 6.3, `INV-18`.
- **Testable acceptance criteria:**
  - Expense `₹1,000` → Refund `₹600` → Reversal of that refund `₹600` → Net adjustment = `0` → New refund `₹600` **succeeds**.
  - Expense `₹1,000` → Refund `₹600` → Direct expense reversal `₹400` → Net adjustment = `₹1,000` → Additional `₹100` refund **fails**.
  - Multiple partial refunds/reversals within `[0, 1000]` succeed; any attempt breaching `> 1000` or `< 0` fails atomically.

### Liability Payment Flow Clarification (Card EMI `linkedAccountId` vs. `paymentAccountId`)
- **Resolution:** Documented in Section 7 that `linkedAccountId` identifies the `CREDIT_CARD` receiving an EMI charge while `paymentAccountId` identifies the liquid settlement account. A card EMI occurrence posts to the card account only; paying the card bill from a bank account is a `TRANSFER` settlement and never creates a second forecast expense.
- **Affected sections:** Section 2 (`Liability`), Section 7.
- **Testable acceptance criterion:** A `₹3,000` card EMI linked to `CREDIT_CARD` produces `₹3,000` scheduled outflow on the card account only; a subsequent `₹3,000` `BANK → CREDIT_CARD` bill payment is recorded as `TRANSFER` with `₹0` additional Spending impact.

---

## Step 3 Final Checklist (v2.3)

- [x] `DEF-DOM-016` — `Total Account-Linked Allocations` separated from `Emergency Fund Allocated`; `Free Spendable Cash` formula exact.
- [x] `DEF-DOM-017` — Paired transfer zero-sum ledger semantics corrected for `BANK → CREDIT_CARD`.
- [x] `DEF-DOM-018` — `correctionGroupId` & `reversesTransferGroupId` added to `Transaction`, matrix & rules aligned.
- [x] `DEF-DOM-019` — Net effective refund + reversal cap handles reversed refunds atomically.
- [x] Liability `linkedAccountId` vs. `paymentAccountId` forecast flow clarified (completed in `DEF-DOM-021`).

---

## 14. Final Domain Integrity Corrections (`DEF-DOM-020` – `DEF-DOM-026`)

1. **`DEF-DOM-020` (P0 — `INV-05` aligned with `NetAdjustment`):** Replaced stale gross-sum wording in `INV-05` with exact `NetAdjustment(e)` rule (`INV-18`), distinguishing expense-level net adjustment from individual refund-level reversal cap (`<= r.amountPaise`).
2. **`DEF-DOM-021` (P0 — Card EMI accounting & KPI policy):** Locked Core v1 to **Installment-Recognition Model** in Section 7 and added `targetAccountId?` + `accountingRole` to `PlannedOccurrence`. Original financed purchase is not double-counted as an `EXPENSE`; monthly EMI charge is the single `EXPENSE` on `CREDIT_CARD`; bill settlement is a `TRANSFER`; forecast separates card-debt changes from liquid-cash outflows.
3. **`DEF-DOM-022` (P0 — Section 12 `DEF-DOM-013` updated):** Rewrote `DEF-DOM-013` in Section 12 to match the v2.3/v2.4 `correctionGroupId` / `reversesTransferGroupId` model (`transferGroupId = null`, `transferStatus = null`).
4. **`DEF-DOM-023` (P0 — Pending transfer cancellation):** Added `transferStatus = CANCELLED` to `Transaction` and Section 6.2 state diagram. Cancelled pending transfers remain in history, contribute `0` to `calculatedBalance`, cannot be paired, and affect no KPIs.
5. **`DEF-DOM-024` (P1 — Accountless pending transfers):** Explicitly allowed `UNASSIGNED_ACCOUNT` on `PENDING_PAIR`/`REVIEW_REQUIRED` transfers while strictly enforcing `signedEffect = 0` until assigned and forbidding `PAIRED` until both legs are assigned to distinct accounts.
6. **`DEF-DOM-025` (P1 — Goal allocation release & wording):** `FinancialGoal.status` is now the sole authoritative flag for active allocations; archived/completed allocations preserve original `allocatedPaise` historically (never zeroed). Updated Section 8 table wording to *"Deducts from Free Spendable Cash."*
7. **`DEF-DOM-026` (P1 — Paired correction-group integrity):** Added all 7 atomic integrity rules to Section 6.3 and `INV-20` (exact count = 2, same `reversesTransferGroupId`, distinct `originalTransactionId` legs, equal amounts, opposite directions, same posted `PAIRED` transfer, cumulative cap `<= original.amountPaise`). **Acceptance test:** A correction group where both reversal legs reference the same original `OUTFLOW` leg is **rejected**.

**Additional Clarifications Integrated (v2.4):**
- Formal `signedEffect(t)` definition added in Section 4.2.
- `GoalAllocation` requires `allocatedPaise >= 0` and matching `currencyCode`.
- Strict cap rejection for new/increased `ACCOUNT_LINKED` allocations vs. accept + `ReserveBreachedWarning` for real-world outflows.
- Soft-deleting a `Transaction` atomically voids its `CONFIRMED` `ReconciliationLink`s and recomputes occurrence status.
- Bidirectional `accountId == null ↔ assignmentStatus == UNASSIGNED_ACCOUNT` rule added to Section 6.1.

---

## Step 3 Final Checklist (v2.4 — Pending Final Cross-Section Inspection)

- [ ] `DEF-DOM-020` — `INV-05` aligned with `NetAdjustment(e)` (awaiting reviewer sign-off).
- [ ] `DEF-DOM-021` — Card EMI installment-recognition, KPI, reconciliation & forecast policy (awaiting reviewer sign-off).
- [ ] `DEF-DOM-022` — Section 12 `DEF-DOM-013` aligned with v2.3/v2.4 correction-group model (awaiting reviewer sign-off).
- [ ] `DEF-DOM-023` — `CANCELLED` state for pending/review transfers (awaiting reviewer sign-off).
- [ ] `DEF-DOM-024` — Unassigned pending transfer balance & pairing rules (awaiting reviewer sign-off).
- [ ] `DEF-DOM-025` — `FinancialGoal.status` authority & historical allocation preservation (awaiting reviewer sign-off).
- [ ] `DEF-DOM-026` — 7-rule paired correction-group integrity & duplicate-leg rejection test (awaiting reviewer sign-off).
