# Part I — Foundation & Scope

---

## Chapter 1: Product Vision, Non-Goals & Compliance Boundaries

### 1.1 Product Thesis
**PaisaPilot** is a **local-first, deterministic personal financial health application** for Android (primarily targeting Indian Rupee / INR users).

Core thesis:
1. **Local-first privacy:** All financial data stays on-device in Room (`paisapilot.db`). There is no backend, no network permission, no analytics SDK, and no cloud sync in Phases 1–3.
2. **Deterministic arithmetic:** Every rupee projection, debt ratio, emergency-fund gap, spending delta, and affordability answer is computed by pure Kotlin integer math—never by an LLM or probabilistic black box.
3. **Progressive ingestion:** Users start with a manual baseline (Phase 1), optionally enrich with parsed bank SMS alerts without storing raw SMS bodies (Phase 2), and receive explainable rule-based financial health insights (Phase 3).

### 1.2 In-Scope (Phases 1–3) vs. Explicit Non-Goals

| In-Scope (Frozen for R&D v1.0 / App v0.3.0) | Explicit Non-Goals (Deferred or Rejected) |
| :--- | :--- |
| Financial baseline profile (INR, opening balance, `asOfEpochDay`, emergency fund target & current) | Live bank API / Account Aggregator (AA) integration |
| Income sources, liabilities, recurring expenses, savings goals (Room entities + full CRUD in app) | Regulated financial, tax, credit-score, or investment advice |
| Deterministic 1–24 month cash-flow forecast (6-month default) | Real-time bank ledger reconciliation or pending card holds |
| On-device Indian bank alert parsing (manual paste in default build; optional `READ_SMS` in `directInbox` build) | Storing raw SMS text, uploading messages, or requesting `INTERNET` permission |
| Deduplicated `bank_transactions` table with review flag and category override | Publishing `directInbox` flavor on Google Play without policy exemption |
| Health snapshot: min closing cash, debt/income ratio, emergency gap, 30/30 debit trend, rule-based insights | LLM-generated arithmetic or unverified AI recommendations |
| Purchase affordability calculator and one-time-cost what-if check | Multi-currency FX conversion |

### 1.3 Regulatory, Privacy & Google Play Policy Boundaries
- **`READ_SMS` restriction:** `READ_SMS` is a **hard-restricted Android permission** and strictly gated by Google Play policy (generally limited to default SMS/Assistant handlers or approved exceptions).
- **Mandatory flavor split:**
  - `manual` (`com.paisapilot`): **Zero dangerous permissions**, zero `READ_SMS` declaration. Safe default for all development and public distribution.
  - `directInbox` (`com.paisapilot.direct`): Declares `READ_SMS` exclusively in `app/src/directInbox/AndroidManifest.xml` for controlled personal/private testing.
- **No backup leakage:** `android:allowBackup="false"` is mandatory in `app/src/main/AndroidManifest.xml` to prevent unencrypted personal finance data from leaving the device via cloud backup.

### 1.4 Honest Disclaimers & User Trust Model
The app must consistently communicate what it **knows** vs. what it **assumes**:
- Forecasts are planning estimates based on user-entered commitments and opening balance—not guarantees.
- SMS-derived spending totals may be incomplete (cash, missed alerts, bank delays, card holds, reversals).
- Debt-to-income ratio covers only **recorded active** installments and **recorded** income—it is **not** a credit score.
- Emergency fund balance is tracked **separately** and is **never** inferred from the general opening balance.

---

## Chapter 2: Financial Modeling Rules & Mathematical Invariants

These invariants are binding contracts across **all** layers (UI validation, Repository, Domain Engines, Tests).

### 2.1 Monetary Representation (Integer Paise `Long`)
- **Rule M-1:** Every monetary amount stored in Room or processed in `domain/` **must** be `Long` integer **paise** (1 ₹ = 100 paise). Floating-point (`Float`, `Double`) arithmetic is forbidden for calculations.
- **Rule M-2:** String-to-paise conversion uses `BigDecimal`:
  ```kotlin
  trim().toBigDecimalOrNull()
      ?.movePointRight(2)
      ?.setScale(0, RoundingMode.HALF_UP)
      ?.longValueExact()
  ```
  Invalid strings, overflow, or negative values (where disallowed) must be rejected at input validation.
- **Rule M-3:** Formatting for UI uses `Locale("en", "IN")` with ₹ prefix and Indian grouping (`₹1,00,000.00`). Using `BigDecimal` for display formatting (or integer quotient/remainder) is preferred over `paise / 100.0` for very large amounts to avoid `Double` precision loss.
- **Rule M-4:** All additions and subtractions in domain engines use `Math.addExact` / `Math.subtractExact` so silent `Long` wrap-around never occurs.

### 2.2 Cash-Flow Timing & `asOfEpochDay` Semantics
- **Rule T-1:** `FinancialProfile.asOfEpochDay` represents the anchor date on which `openingBalancePaise` is accurate.
- **Rule T-2:** In forecast month `offset == 0`, the counting window starts at `max(monthStart, asOfDate)` so events already in the past for the current month are **not** double-counted.
- **Rule T-3:** Subsequent months (`offset >= 1`) always count the full calendar month `[month.atDay(1), month.atEndOfMonth()]`.
- **Rule T-4:** Closing balance invariant for every `MonthForecast`:
  $$\text{closingBalance} = \text{openingBalance} + \text{income} - \text{liabilityPayments} - \text{recurringExpenses}$$
  And for every `offset >= 1`:
  $$\text{month}[k].\text{openingBalance} = \text{month}[k-1].\text{closingBalance}$$

### 2.3 Liability Installments vs. Recurring Expenses (Zero Double-Counting)
- **Rule L-1:** Active liabilities (`EMI`, `PERSONAL_LOAN`, `BORROWING`, `CREDIT_CARD`, `OTHER`) are modeled as monthly installments starting at `nextDueEpochDay` for `remainingInstallments` (if non-null) or indefinitely (if null).
- **Rule L-2:** Liability payments **must not** be duplicated as `RecurringExpense` rows. UI onboarding and CRUD forms must explicitly warn users about this rule.
- **Rule L-3:** Inactive entities (`active == false`) remain in Room for history/toggle but are excluded from forecasts and debt/income calculations.

### 2.4 Savings Goals & Separate Emergency Fund Tracking
- **Rule G-1:** `FinancialGoal` entries are **targets**, not expenses. They never reduce `closingBalancePaise` in `ForecastEngine`.
- **Rule G-2:** Emergency fund gap is strictly:
  $$\text{emergencyFundGap} = \max(0,\; \text{emergencyFundTargetPaise} - \text{emergencyFundCurrentPaise})$$
- **Rule G-3:** In `affordability()`, `protectedReservePaise` defaults to `profile.emergencyFundCurrentPaise` (or a user-entered reserve floor) and is compared against cash remaining **after** both the purchase and upcoming commitments.

### 2.5 Overflow & Input Validation Invariants
- `ForecastEngine.project(..., months)` requires `months in 1..24`.
- `SmsInboxImporter.importRecent(days)` requires `days in 1..365`.
- `FinancialIntelligenceEngine.affordability(...)` requires all 4 monetary arguments `>= 0`.
- `FinancialIntelligenceEngine.whatIfClosingBalance(...)` requires `oneTimeCostPaise >= 0`.
- `BankSmsParser.parse(body)` rejects `paise <= 0`.
- All user-entered profile amounts (`openingBalancePaise`, `emergencyFundTargetPaise`, `emergencyFundCurrentPaise`) must be `>= 0`.
- **Note on negative balance projection:** `closingBalancePaise` *is allowed* to go negative—that is precisely what triggers `InsightType.CASHFLOW_RISK` (`CRITICAL`).

