# Part IV — UI, Navigation & Workflows

---

## Chapter 9: Navigation, Screen Map & CRUD Specifications

### 9.1 Information Architecture & Proposed Navigation Graph
The Phase 3 starter puts everything in one scrollable `LazyColumn` inside `MainActivity.kt`. For a production-grade app covering Phases 1–3, organize into **5 bottom-navigation destinations** (plus onboarding when `profile == null`):

```mermaid
flowchart LR
    ONB["Onboarding (if profile == null)"] --> DASH["Dashboard & Health"]
    DASH --> PLAN["Plan / Commitments (Income, Liabilities, Expenses, Goals)"]
    DASH --> TXN["Transactions & Import"]
    DASH --> FCST["Forecast (6–24 mo) & What-If"]
    DASH --> SET["Profile & Settings"]
```

| Screen | Key Sections | Phase |
| :--- | :--- | :---: |
| **Onboarding** | Name, opening balance (`₹`), `asOfDate` (defaults today), emergency fund target & current (`₹`) | P1/P3 |
| **Dashboard & Health** | Projected month-end hero card, `HealthSnapshot` KPIs, rule-based insights, quick Affordability check | P1/P3 |
| **Plan (CRUD Tabs)** | 4 tabs: **Income**, **Liabilities**, **Expenses**, **Goals** — full add, edit, active toggle, delete | P1 |
| **Transactions & Import** | Manual paste form (`manual`) or SMS scan button (`directInbox`), unreviewed filter, category editor, delete | P2 |
| **Forecast & What-If** | Horizon picker (6/12/24 mo), month-by-month cards, interactive one-time-cost what-if slider/input | P1/P3 |
| **Profile & Settings** | Edit opening balance / `asOfDate` / emergency fund, data disclaimers, build flavor info | P1–P3 |

### 9.2 Complete CRUD Contracts (Closing Starter Gaps)

| Entity | Required Fields | Validation Rules | Special UX Notes |
| :--- | :--- | :--- | :--- |
| **FinancialProfile** | `displayName`, `openingBalancePaise`, `asOfEpochDay`, `emergencyFundTargetPaise`, `emergencyFundCurrentPaise` | Non-blank name; all amounts `>= 0` | Editing `openingBalancePaise` must prompt updating `asOfEpochDay` |
| **IncomeSource** | `name`, `amountPaise`, `frequency`, `nextExpectedEpochDay`, `active` | Non-blank name; `amountPaise > 0` | Date picker for next expected date |
| **Liability** | `name`, `type`, `installmentPaise`, `nextDueEpochDay`, `remainingInstallments?`, `outstandingPaise?`, `annualInterestRateBps?`, `active` | Non-blank name; `installmentPaise > 0`; `remainingInstallments >= 0` if set | Inline reminder: *"Do not duplicate this payment under Recurring Expenses"* |
| **RecurringExpense** | `name`, `category`, `amountPaise`, `frequency`, `nextDueEpochDay`, `active` | Non-blank name; `amountPaise > 0` | Date picker for next due date |
| **FinancialGoal** | `name`, `targetPaise`, `currentPaise`, `targetEpochDay?`, `priority`, `active` | Non-blank name; `targetPaise > 0`; `currentPaise >= 0` | Inline note: *"Goals are tracked as targets, not spending"* |
| **BankTransaction** | `category`, `reviewed`, delete | Category must be valid `TransactionCategory` | Allow tapping any row to edit category & mark `reviewed = true` (`TransactionDao.reviewCategory`) |

### 9.3 Formatting & Input Parsing Rules (INR `en-IN` Locale)
- Currency display: `₹` prefix, Indian comma grouping (`₹1,23,456.78`), using `Locale("en", "IN")`.
- Debit amounts displayed with typographic minus `−` (`\u2212`); credit amounts with `+`.
- Input fields: use `KeyboardType.Decimal` for rupee amounts; strip commas/spaces before parsing with `BigDecimal` (`HALF_UP`).
- Dates: use Material 3 `DatePickerDialog` in CRUD forms rather than raw free-text `YYYY-MM-DD` where possible (keep text input only if quick-entry is desired).

---

## Chapter 10: Error Handling, Edge Cases & UX Guardrails

### 10.1 Empty, Loading, Partial-Data & Permission-Denied States

| State | Expected UI Behavior |
| :--- | :--- |
| **Initial DB Load** | Centered progress indicator; do not flash Onboarding card before Room emits |
| **Profile Exists, 0 Commitments** | Forecast shows flat opening balance; `INCOMPLETE_DATA` warning prompts user to add income & expenses |
| **0 Transactions** | Friendly empty state explaining manual paste (`manual`) or inbox scan (`directInbox`) |
| **`READ_SMS` Denied** | Clear inline message explaining SMS access was denied + fallback guidance (use manual paste / `manual` flavor) |
| **Invalid Manual Paste** | Reject silently-wrong parse; show *"Could not confidently parse this alert. Check format or enter manually."* |
| **Duplicate Alert Import** | Non-error confirmation: *"This alert was already imported."* |
| **Unparseable Affordability Input** | Show inline validation error instead of silently doing nothing *(currently `AffordabilityCard` ignores invalid input silently — see `DEF-012`)* |

### 10.2 Date Handling, Timezone & Locale Edge Cases
- `LocalDate.ofEpochDay(epochDay)` is timezone-independent for forecast dates (`asOfEpochDay`, `nextDueEpochDay`, `nextExpectedEpochDay`).
- `BankTransaction.occurredAtEpochMillis` is an instant; manual paste converts `transactionDate.atStartOfDay(ZoneId.systemDefault())`. Be aware that changing device timezone can shift midnight transactions by ±1 day; storing `occurredOnEpochDay` as an optional companion column is a recommended Phase 4 improvement.
- Always use `Locale.ROOT` for lowercase/regex comparisons inside `BankSmsParser` (already done correctly).

### 10.3 Financial Warning Hierarchy & Non-Alarmist Copy
- `CRITICAL` (`CASHFLOW_RISK`): error color container, specific call-to-action ("Review Forecast").
- `WARNING` (`DEBT_BURDEN`, `SPENDING_SPIKE`, missing income): amber/tertiary tone with explicit disclaimer of incomplete data.
- `INFO` (`EMERGENCY_FUND_GAP`, `GOAL_PROGRESS`, empty history): neutral tone with rupee-formatted numbers (never raw paise).

