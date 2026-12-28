# PaisaPilot — Core R&D v2.0: Approved Financial Domain Model

**Document ID:** `09-FINANCIAL-DOMAIN-MODEL`  
**Review Stage:** **Step 3 — Financial Domain Model** (Precedes Architecture, Data Schema & Coding)  
**Status:** Draft for Approval — Incorporates `D-01` through `D-05` (Approved) and `D-06` through `D-09` (Adopted per Recommendation)  
**Dependency:** Supersedes conflicting flat-balance / v1.0 domain assumptions in `02-PART-I-FOUNDATION-AND-SCOPE.md` and `04-PART-III-PHASE-SPECS.md`.

> **Engineering Rule:** No Room entities, DAOs, ViewModels, or Slice 0 implementation changes should be derived until this document is signed off.

---

## Decision Register Summary

| ID | Decision | Resolution | Status |
| :--- | :--- | :--- | :---: |
| **D-01** | Account model | First-class `Account` entity (`BANK`, `CASH`, `WALLET`, `CREDIT_CARD`) | Approved |
| **D-02** | Emergency fund | Unified `FinancialGoal` with `GoalType` (`GENERAL`, `EMERGENCY_FUND`); remove from `FinancialProfile` | Approved |
| **D-03** | Actual vs. planned | Three separate concepts: **Planned**, **Actual**, and explicit **Reconciliation** record | Approved |
| **D-04** | Transfers & refunds | Explicit transaction types (`INCOME`, `EXPENSE`, `TRANSFER`, `REFUND`, `REVERSAL`, `ADJUSTMENT`) | Approved |
| **D-05** | Liability interest | `outstandingPaise` & `annualInterestRateBps` are **informational-only** snapshots; no amortization engine | Approved |
| **D-06** | Account balances | Support **both** calculated balance (opening + transactions) and manually confirmed balance snapshot | Adopted (pending confirm) |
| **D-07** | Historical records | Edits/deletes on recurring schedules affect **future** occurrences only; historical actuals are immutable | Adopted (pending confirm) |
| **D-08** | Credit cards | Card purchases are **immediate expenses**; card-bill payments are **transfers/settlements** (no double-counting) | Adopted (pending confirm) |
| **D-09** | Multi-currency | INR-only UI & calculations in Core v1, but `currencyCode` is stored explicitly on monetary entities | Adopted (pending confirm) |

---

## 1. Domain Glossary & Definitions

| Term | Exact Domain Definition |
| :--- | :--- |
| **Asset (Liquid)** | Spendable cash value currently owned by the user (`BANK`, `CASH`, `WALLET` positive balances). Excludes unused credit limits. |
| **Credit Limit** | Maximum borrowing capacity on a `CREDIT_CARD`. **Never** counted as cash or spendable assets. |
| **Liability** | Debt owed by the user (`EMI`, `PERSONAL_LOAN`, `BORROWING`, `CREDIT_CARD`, `OTHER`). Represented separately from liquid cash. |
| **Account Balance (Calculated)** | `openingBalancePaise` + signed net effect of all posted actual transactions on that account after `openingBalanceAsOfEpochDay`. |
| **Account Balance (Confirmed)** | A user-verified balance snapshot (`confirmedBalancePaise` at `confirmedAtEpochMillis`), stored independently from the calculated balance. |
| **Reconciliation Drift** | `confirmedBalancePaise - calculatedBalancePaise` at the confirmation instant. Surfaces missing, duplicate, or unrecorded transactions (e.g., cash spend). |
| **Planned Cash Flow** | Expected future inflow or outflow (`IncomeSource`, `Liability` installment, `RecurringExpense`) with a schedule rule. |
| **Actual Transaction** | A real-world financial event (`Transaction`) recorded manually or parsed from a bank alert. |
| **Reconciliation Match** | An explicit link record (`ReconciliationLink`) associating one or more actual transactions with one or more planned occurrences. |
| **Goal Allocation** | Money earmarked inside a liquid account toward a `FinancialGoal` (e.g., Emergency Fund). **Not** an additional asset—it restricts how much of an account's cash is freely spendable. |
| **Protected Reserve** | Sum of active allocations toward `EMERGENCY_FUND` goals (or goal progress designated as protected). Deducted from free cash in affordability checks. |
| **Scheduled Remaining Payments** | `installmentPaise × remainingInstallments`. Total future cash outflow expected—**never** labeled as "outstanding principal." |
| **Outstanding Principal** | User-entered informational snapshot (`outstandingPaise`) from a lender statement. |

---

## 2. Entity Catalogue (Conceptual Domain Model)

No Room annotations or SQL types here—these are pure domain concepts.

| # | Domain Entity | Core Purpose | Key Attributes |
| :---: | :--- | :--- | :--- |
| 1 | **`UserProfile`** | User identity, default locale/currency & preferences | `id`, `displayName`, `defaultCurrency` (`"INR"`), `createdAt` |
| 2 | **`Account`** | First-class container of liquid cash or card debt | `id`, `name`, `type` (`BANK`/`CASH`/`WALLET`/`CREDIT_CARD`), `providerName?`, `currencyCode`, `openingBalancePaise`, `openingBalanceDate`, `confirmedBalancePaise?`, `confirmedAt?`, `creditLimitPaise?` (card only), `accountHint?`, `status` (`ACTIVE`/`ARCHIVED`) |
| 3 | **`PlannedIncome`** | Scheduled recurring or one-off expected inflow | `id`, `name`, `amountPaise`, `currencyCode`, `frequency`, `anchorDate`, `endDate?`, `targetAccountId?`, `active`, `effectiveFromDate` |
| 4 | **`Liability`** | Debt obligation snapshot & installment schedule | `id`, `name`, `type` (`EMI`/`PERSONAL_LOAN`/`BORROWING`/`CREDIT_CARD`/`OTHER`), `outstandingPaise?` *(info only)*, `annualInterestRateBps?` *(info only)*, `installmentPaise`, `remainingInstallments?`, `nextDueDate`, `paymentAccountId?`, `currencyCode`, `active` |
| 5 | **`PlannedExpense`** | Scheduled recurring non-debt outflow | `id`, `name`, `category`, `amountPaise`, `currencyCode`, `frequency`, `anchorDate`, `endDate?`, `sourceAccountId?`, `active`, `effectiveFromDate` |
| 6 | **`PlannedOccurrence`** | Logical/materialized single instance of a planned item for a period | `id`, `planType` (`INCOME`/`LIABILITY`/`EXPENSE`), `planId`, `dueDate`, `expectedAmountPaise`, `status` (`EXPECTED`/`PARTIAL`/`MATCHED`/`SKIPPED`/`CANCELLED`) |
| 7 | **`Transaction`** | Real financial event (actual ledger entry) | `id`, `accountId?`, `type` (`INCOME`/`EXPENSE`/`TRANSFER`/`REFUND`/`REVERSAL`/`ADJUSTMENT`), `direction` (`INFLOW`/`OUTFLOW`), `amountPaise`, `currencyCode`, `category`, `merchant?`, `paymentRail?`, `accountHint?`, `occurredAt`, `occurredOnDate`, `source` (`MANUAL`/`BANK_SMS`), `sourceMessageId?`, `confidence`, `reviewed`, `linkedTransactionId?` *(for transfer pair / refund / reversal)*, `transferGroupId?`, `status` (`POSTED`/`DELETED_SOFT`) |
| 8 | **`ReconciliationLink`** | Explicit N:M bridge between actuals and planned occurrences | `id`, `transactionId`, `occurrenceId`, `allocatedAmountPaise`, `matchType` (`AUTO_SUGGESTED`/`MANUAL_CONFIRMED`/`PARTIAL`), `confirmedAt`, `notes?` |
| 9 | **`FinancialGoal`** | Savings or emergency-fund target | `id`, `name`, `goalType` (`GENERAL`/`EMERGENCY_FUND`), `targetPaise`, `currencyCode`, `targetDate?`, `priority`, `active` |
| 10 | **`GoalAllocation`** | Earmarks part of a liquid account toward a goal | `id`, `goalId`, `accountId`, `allocatedPaise`, `updatedAt` *(note: total allocated per account ≤ liquid balance)* |

> **Core v1 Simplification Note:** `GoalAllocation` defines the exact conceptual truth now so `EMERGENCY_FUND` is never double-counted as an asset. In UI v1, users can record a single allocation per goal against a chosen liquid account (or an explicit manual progress amount marked "unlinked allocation").

---

## 3. Entity Relationships

```mermaid
erDiagram
    UserProfile ||--o{ Account : owns
    UserProfile ||--o{ FinancialGoal : tracks
    Account ||--o{ Transaction : records
    Account ||--o{ GoalAllocation : earmarks
    FinancialGoal ||--o{ GoalAllocation : funded_by
    PlannedIncome ||--o{ PlannedOccurrence : generates
    Liability ||--o{ PlannedOccurrence : generates
    PlannedExpense ||--o{ PlannedOccurrence : generates
    Transaction ||--o{ ReconciliationLink : satisfies
    PlannedOccurrence ||--o{ ReconciliationLink : matched_by
    Transaction ||--o| Transaction : "refunds / reverses / transfer_pair"
```

---

## 4. Account & Balance Semantics

### 4.1 Consistent Sign Convention (**Mandatory**)
To eliminate sign bugs across domain engines, storage, and UI:

| Account Type | Balance Meaning | `0` Paise Means | Positive (`> 0`) Means | Negative (`< 0`) Means |
| :--- | :--- | :--- | :--- | :--- |
| **`BANK`** | Cash owned | Empty | Cash available | Overdraft (owed) |
| **`CASH`** | Cash on hand | Empty | Cash available | Invalid (blocked by validation) |
| **`WALLET`** | Stored value | Empty | Balance available | Invalid (blocked by validation) |
| **`CREDIT_CARD`** | **Net position (Asset − Debt)** | Zero owed | Overpaid credit balance | **Amount owed** (e.g., `-₹12,500` = ₹12,500 due) |

**Why this single sign convention works:**
- **Total Liquid Cash** = sum of balances of active `BANK`, `CASH`, `WALLET` accounts (clamped or net of overdraft).
- **Total Credit Card Debt Owed** = sum of `abs(balance)` for active `CREDIT_CARD` accounts where `balance < 0`.
- **Net Cash Position** = `Total Liquid Cash + sum(CREDIT_CARD balances)` — works with simple `Math.addExact` and zero special-case sign flipping!
- **UI Presentation:** Display credit-card balance `-1_250_000L` clearly as **"Amount due: ₹12,500.00"** (never confusingly as "-₹12,500.00 available").
- **Credit Limit Rule:** `availableCredit = (creditLimitPaise ?: 0) + balancePaise` (only if `creditLimitPaise != null`). Displayed separately as **"Credit available"**—**never** added to liquid cash or affordability cash!

### 4.2 Calculated Balance vs. Confirmed Balance (`D-06`)
- **`calculatedBalance`** is always derived deterministically:
  $$\text{calculatedBalance}(a) = a.\text{openingBalancePaise} + \sum_{t \in \text{posted}(a,\; > \text{openingDate})} \text{signedEffect}(t)$$
  Where `INFLOW` = `+amountPaise` and `OUTFLOW` = `-amountPaise`.
- **`confirmedBalance`** is entered by the user (e.g., after checking their bank app) with timestamp `confirmedAt`.
- **Never overwrite `openingBalancePaise` silently** when confirming a balance.
- If `drift = confirmedBalance - calculatedBalance != 0`:
  - Surface a non-blocking **Reconciliation Notice**: *"Your bank balance differs from recorded transactions by ₹X."*
  - Offer two explicit actions:
    1. Create a missing `ADJUSTMENT` transaction for `drift` (which brings calculated balance in sync and is **never** counted as income or expense).
    2. Keep investigating (add missing transactions manually).

### 4.3 Credit-Card Purchase & Bill Payment Semantics (`D-08`)
| Event | Account(s) Affected | Transaction Type | Affects Spending? | Affects Liquid Cash? |
| :--- | :--- | :--- | :---: | :---: |
| Buy groceries on card (`₹1,500`) | `CREDIT_CARD` (`-150_000`) | `EXPENSE` (`OUTFLOW`) | **Yes (`+₹1,500`)** | No (card debt increases) |
| Pay card bill from bank (`₹1,500`) | `BANK` (`-150_000`) + `CREDIT_CARD` (`+150_000`) | `TRANSFER` (paired) | **No** | Yes (`-₹1,500` cash, `-₹1,500` debt) |

Result: Spending is counted **exactly once** (`₹1,500`), liquid cash drops **once** (`₹1,500`), and card debt returns to `₹0`.

---

## 5. Planned vs. Actual Cash-Flow Lifecycle

```mermaid
stateDiagram-v2
    [*] --> EXPECTED : Schedule generates occurrence
    EXPECTED --> PARTIAL : Partial actual matched
    EXPECTED --> MATCHED : Full actual matched
    PARTIAL --> MATCHED : Remaining amount matched
    EXPECTED --> SKIPPED : User marks skipped (one occurrence)
    EXPECTED --> CANCELLED : Future schedule ended/edited
```

### Key Rules
1. **Forecast Double-Counting Prevention (`D-03`):**
   - For any `PlannedOccurrence` in status `MATCHED`, its expected amount is **already reflected** in actuals/confirmed balance and **must be excluded** from future projected outflows/inflows.
   - For status `PARTIAL`, only the **unmatched remainder** (`expectedAmountPaise - sum(allocatedAmountPaise)`) remains in the forecast.
   - Status `SKIPPED` or `CANCELLED` contributes `0` to the forecast.
2. **Schedule Edits Affect Future Only (`D-07`):**
   - Editing or deleting a `PlannedIncome`, `PlannedExpense`, or `Liability` creates a new effective start date (or marks `active = false` from today forward).
   - Past `PlannedOccurrence` rows that are already `MATCHED`/`PARTIAL` and **all** historical `Transaction` rows remain intact.

---

## 6. Transfer, Refund, Reversal & Adjustment Lifecycle

| `Transaction.type` | Allowed `direction` | Affects Income KPI? | Affects Spending KPI? | Account Balance Effect | Pairing / Linkage Rule |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **`INCOME`** | `INFLOW` | **Yes (`+`)** | No | `+amount` on target account | Optional reconciliation to `PlannedIncome` |
| **`EXPENSE`** | `OUTFLOW` | No | **Yes (`+`)** | `-amount` on source account | Optional reconciliation to `PlannedExpense` / `Liability` |
| **`TRANSFER`** | Both (1 `OUTFLOW` + 1 `INFLOW`) | **No** | **No** | `-amount` on A, `+amount` on B | Linked via shared `transferGroupId`; zero net effect on total cash position |
| **`REFUND`** | `INFLOW` | **No** | **Yes (`-`, reduces spending)** | `+amount` on refund account | Optional `linkedTransactionId` → original `EXPENSE`. If unmatched, stays `REFUND` (never reclassified as `INCOME`!) |
| **`REVERSAL`** | Opposite of original | Reverses original | Reverses original | Undoes original movement | References original transaction via `linkedTransactionId` |
| **`ADJUSTMENT`** | `INFLOW` or `OUTFLOW` | **No** | **No** | Brings calculated balance closer to confirmed | Reported separately as "Balance adjustments" |

**Incomplete Transfer Rule (e.g., only one bank SMS imported):**
- If an outgoing transfer SMS is imported without the matching incoming SMS yet, mark it `TRANSFER` (pending pair) so it is **still excluded from spending**. Surface an optional prompt: *"Select destination account to complete transfer."*

---

## 7. Liability & Debt Semantics (`D-05`)

- **Core v1 Tracks:**
  - `installmentPaise`: fixed scheduled periodic payment (monthly in v1).
  - `remainingInstallments`: optional integer (`null` = open-ended/unknown).
  - `nextDueDate`: anchor date for future scheduled payments.
  - `outstandingPaise`: **informational-only** user-entered snapshot (e.g., principal balance from lender statement).
  - `annualInterestRateBps`: **informational-only** snapshot (e.g., `1050` = `10.50%`).
- **Explicit Distinction (Mandatory UI Copy):**
  - **Remaining Scheduled Payments** = `installmentPaise × remainingInstallments` (includes interest + principal).
  - **Outstanding Principal Snapshot** = `outstandingPaise` (user-provided).
  - These two figures **must never be labeled interchangeably** or merged in KPIs.
- **Zero Duplication Rule:** A `Liability` installment must **never** also exist as a `PlannedExpense`.
- **Non-Goal in Core v1:** No amortization schedules, accrued-interest calculations, prepayment savings math, or dynamic payoff dates.

---

## 8. Emergency Fund & Goal Semantics (`D-02`)

- **Unified Entity:** `FinancialGoal` replaces the duplicate emergency-fund fields on `FinancialProfile`.
  - `GoalType.GENERAL`: standard savings target (e.g., laptop, travel, education).
  - `GoalType.EMERGENCY_FUND`: special protected reserve goal.
- **Multiple Emergency-Fund Goals:** Allowed (or constrained to 1 active default in UI—see open question below). Total `emergencyFundTarget` = sum of active `EMERGENCY_FUND` goal targets; total `emergencyFundAllocated` = sum of their `GoalAllocation` amounts.
- **Non-Asset Rule:** Goal allocations **do not create money**. They partition existing liquid cash:
  $$\text{Free Spendable Cash} = \text{Total Liquid Cash} - \text{Protected Reserve Allocations}$$
- **Over-Allocation Guard:** For any liquid account $a$, total `GoalAllocation` rows on $a$ should not exceed $a$'s positive liquid balance. If a withdrawal drops balance below total allocations, show a **Reserve Breached Warning** rather than blocking the real-world transaction!
- **Goals Are Not Spending:** Creating or funding a goal is neither an `EXPENSE` nor a cash outflow in `ForecastEngine`.

---

## 9. Reconciliation Rules

1. **Matching Is Always Explicit (`ReconciliationLink`):**
   - Never auto-delete or silently merge a `Transaction` into a `PlannedOccurrence`.
   - `AUTO_SUGGESTED` matches require user confirmation before changing occurrence status from `EXPECTED` to `MATCHED` *(or clear undo if one-tap confirmed)*.
2. **Matching Heuristics (Core v1 Spec):**
   - Candidate `Transaction` and `PlannedOccurrence` match when:
     - Compatible direction (`EXPENSE` ↔ `LIABILITY`/`EXPENSE`, `INCOME` ↔ `INCOME`)
     - Amount matches exactly (or within user-configured tolerance for variable utility bills)
     - Date within `±7 days` of `dueDate`
     - Optional matching `accountId` / `accountHint` boosts confidence.
3. **Partial Payments (N:M Support):**
   - One `PlannedOccurrence` (`₹10,000` rent) can be satisfied by two `Transaction` rows (`₹6,000` + `₹4,000`) via two `ReconciliationLink` records.
   - One `Transaction` (`₹15,000` lump payment) can satisfy two `PlannedOccurrence` rows via two `ReconciliationLink` records.
4. **Sum Cap Invariant:**
   - For any `Transaction`, `sum(allocatedAmountPaise)` across all `ReconciliationLink` rows `<= transaction.amountPaise`.
5. **Unmatched Transactions:**
   - Remain fully valid in account balances, spending totals, and insights.

---

## 10. Domain Invariants & Edge Cases

| ID | Invariant | Violation Handling |
| :--- | :--- | :--- |
| **INV-01** | Every monetary value is integer `Long` paise in its declared `currencyCode`. | Reject floats/doubles at domain boundary; use `Math.addExact` / `Math.subtractExact`. |
| **INV-02** | `currencyCode` must match across an account and its transactions in Core v1 (`"INR"`). | Reject mismatched currency operations with typed domain error. |
| **INV-03** | Unused `creditLimitPaise` is never included in `Total Liquid Cash` or `Free Spendable Cash`. | Enforced inside domain balance calculator; verified by unit test. |
| **INV-04** | Every `TRANSFER` pair shares a `transferGroupId` and sums to `0` across total net cash position. | Excluded from Income & Spending KPIs regardless of whether pair is complete. |
| **INV-05** | `REFUND` never increases Income KPI. | Reduces Spending KPI (floored at `0` for period net spend display if refunds exceed debits; raw refund shown separately). |
| **INV-06** | `GoalAllocation` never increases total assets. | Subtracts from free cash only. |
| **INV-07** | Editing/deleting a planned schedule never alters posted `Transaction` rows or `MATCHED` past occurrences. | Soft-deactivate / end-date schedule from effective date forward. |
| **INV-08** | A `ReconciliationLink` cannot allocate more than the source `Transaction.amountPaise`. | Reject with validation error. |
| **INV-09** | `ForecastEngine` excludes `MATCHED` occurrences and reduces `PARTIAL` occurrences by already-matched amount. | Zero double-counting between actuals and forecast. |
| **INV-10** | Deleting/archiving an `Account` with posted transactions is soft-archive (`ARCHIVED`), never cascade hard-delete of history. | Preserves historical balances and spending integrity (explicit "Wipe All Data" is a separate security flow). |

---

## Step 3 Sign-Off Questions (Quick Confirm Before Step 4)

Before deriving the **System Architecture & Room Data Model (Step 4)** from this document, please confirm:
1. Are the 4 adopted recommendations **`D-06`–`D-09`** approved as written?
2. Should Core v1 enforce **at most 1 active `EMERGENCY_FUND` goal** in the UI (simpler UX), or allow **multiple** `EMERGENCY_FUND` goals?
3. Are you ready to approve **`09-FINANCIAL-DOMAIN-MODEL.md`** and proceed to **Step 4 (Derive Architecture & Data Model)**?

