# Part III — Phase-by-Phase Technical Specifications

---

## Chapter 6: Phase 1 — Foundation & Deterministic Forecast Engine

### 6.1 Phase 1 Scope & Entities
Phase 1 establishes the local-first baseline:
- `FinancialProfile` (singleton `id = 1`, `openingBalancePaise`, `asOfEpochDay`, `emergencyFundTargetPaise`)
- `IncomeSource` (recurring inflows: `WEEKLY`, `MONTHLY`, `QUARTERLY`, `YEARLY`)
- `Liability` (fixed monthly installments, optional `remainingInstallments`, optional `outstandingPaise` & `annualInterestRateBps`)
- `RecurringExpense` (categorized recurring outflows: `WEEKLY`, `MONTHLY`, `QUARTERLY`, `YEARLY`)
- `FinancialGoal` (savings targets; never counted as spending)

### 6.2 `ForecastEngine.project()` Algorithm & Anchor-Day Clamping
Inputs:
- `profile: FinancialProfile`
- `incomes: List<IncomeSource>`
- `liabilities: List<Liability>`
- `expenses: List<RecurringExpense>`
- `months: Int = 6` (`require(months in 1..24)`)

Algorithm:
1. Convert `profile.asOfEpochDay` to `asOfDate: LocalDate`.
2. Initialize `balance = profile.openingBalancePaise`.
3. For each `offset` in `0 until months`:
   - `month = YearMonth.from(asOfDate).plusMonths(offset.toLong())` *(fixed in Phase 2 from `plusMonths(offset)`)*
   - `monthStart = month.atDay(1)`, `monthEnd = month.atEndOfMonth()`
   - `windowStart = if (offset == 0 && asOfDate.isAfter(monthStart)) asOfDate else monthStart`
   - Sum occurrences of all `active == true` incomes, liabilities (forced `Frequency.MONTHLY` with `maxOccurrences = remainingInstallments`), and expenses within `[windowStart, monthEnd]`.
   - `opening = balance`
   - `balance = safeAdd(balance, incomeTotal)`
   - `balance = safeAdd(balance, -liabilityTotal)`
   - `balance = safeAdd(balance, -expenseTotal)`
   - Append `MonthForecast(month, opening, incomeTotal, liabilityTotal, expenseTotal, balance)`.

**Anchor-day clamping rule (`occurrences()`):**
- Captures `anchorDay = firstDate.dayOfMonth` and `anchorMonth = firstDate.monthValue`.
- For `MONTHLY` / `QUARTERLY`: advances `YearMonth` and clamps `anchorDay.coerceAtMost(nextMonth.lengthOfMonth())` so Jan 31 → Feb 28/29 → Mar 31 (never drifts permanently to the 28th).
- For `YEARLY`: `YearMonth.of(date.year + 1, anchorMonth)` clamped so Feb 29 (leap year) → Feb 28 (non-leap) → Feb 29 (next leap year).
- For `WEEKLY`: `date.plusWeeks(1)`.

### 6.3 Recurrence Horizons & Long-Running Occurrence Cap Risk
In `ForecastEngine.occurrences()`, the loop terminates when:
```kotlin
if (occurrenceIndex > 500) break
```
- **Risk (`DEF-004`):** A `WEEKLY` income or expense whose `nextExpectedEpochDay` / `nextDueEpochDay` was entered **> 9.6 years ago** stops generating occurrences silently after index 500.
- **Recommended Fix:** Either validate/fast-forward `firstDate` when it precedes `windowStart` for unbounded (`maxOccurrences == null`) recurrences, or advance stale dates to the first occurrence on/after `windowStart` in $O(1)$ before looping.

### 6.4 Unit Test Contract for Phase 1
Required JVM unit tests (beyond the 2 existing starter tests):
1. Liability installment exhaustion across month boundary *(exists)*.
2. Events strictly before `asOfDate` excluded from month 0 *(exists)*.
3. Event **exactly on** `asOfDate` IS included in month 0.
4. Event **exactly on** `monthEnd` IS included.
5. `WEEKLY` income producing 4 vs 5 occurrences in a month.
6. `QUARTERLY` and `YEARLY` recurrence timing & Feb 29 leap-year handling.
7. Month-end anchor preservation: Jan 31 → Feb 28 (2027) → Mar 31 (2027) → Apr 30 (2027).
8. Inactive (`active = false`) items are excluded across all 3 lists.
9. `remainingInstallments == 0` produces zero liability payments.
10. `months = 0` or `months = 25` throws `IllegalArgumentException`.
11. `Long.MAX_VALUE` overflow triggers `ArithmeticException` (via `Math.addExact`).

---

## Chapter 7: Phase 2 — Transaction Intelligence & SMS Parsing

### 7.1 Dual Ingestion Paths
1. **`manual` flavor (default, no `READ_SMS`):**
   - User pastes a single bank alert string + enters transaction date (`YYYY-MM-DD`).
   - Parsed in memory by `BankSmsParser.parse(pastedSms)`.
   - Dedupe key: `"manual:" + sha256(pastedSms.trim()) + ":" + transactionDate.toEpochDay()`.
   - Saved with `source = TransactionSource.MANUAL`.
2. **`directInbox` flavor (restricted, requires `READ_SMS`):**
   - `SmsInboxImporter.importRecent(days = 90)` checks `READ_SMS` permission (`SecurityException` if denied).
   - Queries `Telephony.Sms.Inbox.CONTENT_URI` with columns `_id`, `address`, `body`, `date` filtered by `date >= since`.
   - Parses each body in memory; never stores `body`.
   - Dedupe key: SMS provider `_id.toString()`.
   - Saved with `source = TransactionSource.BANK_SMS`.

### 7.2 `BankSmsParser` Grammar, Filtering & Confidence Scoring
Pipeline inside `BankSmsParser.parse(body: String): ParsedBankAlert?`:
1. Normalize whitespace: `val text = " ${body.replace('\n', ' ')} "`, `lower = text.lowercase(Locale.ROOT)`.
2. **Reject list (returns `null`):** `otp`, `one time password`, `do not share`, `offer`, `cashback`, `loan offer`.
3. **Amount extraction:** `(?i)(?:INR|Rs\.?|₹)\s*([0-9,]+(?:\.[0-9]{1,2})?)` → strip commas → `BigDecimal` → integer paise (`HALF_UP`, must be `> 0`).
4. **Direction classification (mutually exclusive):**
   - Debit keywords: `debited`, `spent`, `purchase of`, `withdrawn`, ` sent `, `paid to`, `payment of`.
   - Credit keywords: `credited`, `received`, `deposited`, `refund`, `reversed`.
   - **Rule:** If `isDebit == isCredit` (neither matched or both matched), return `null` (do not guess).
5. **Payment rail extraction:** `\b(UPI|IMPS|NEFT|RTGS|ATM|POS|NACH|ECS|BBPS)\b` (uppercase).
6. **Account hint extraction:** `(?:a/c|ac|account|card)\s*(?:xx|x|\*|ending)?\s*([0-9]{2,6})`.
7. **Merchant extraction:** Two regexes:
   - `(?i)(?:to|at|towards)\s+([A-Z0-9][A-Z0-9 .&_-]{2,35})`
   - `(?i)UPI[- ](?:DR|PAY)[ -]?([A-Z0-9 ._-]{3,25})`
   - Trim whitespace and trailing `.`, cap at 40 chars.
8. **Heuristic confidence score:**
   - `92`: both `rail != null` and `merchant != null`
   - `85`: `rail != null` only
   - `78`: `merchant != null` only
   - `65`: neither

### 7.3 Category Classification Rules & Known Ambiguities
- All `CREDIT` transactions currently map to `TransactionCategory.INCOME` *(note: refunds/reversals should eventually be distinguished from income—see `DEF-008`)*.
- `DEBIT` transactions use first-match keyword ordering:
  `FOOD` → `GROCERIES` → `TRANSPORT` → `MEDICAL` → `UTILITIES` → `CASH_WITHDRAWAL` → `RENT` → `TRANSFER` → `SHOPPING` → `OTHER`.
- **Known edge cases to guard in R&D:**
  - False positive `rent` substring matching words like `parent`, `current`, `different` (`DEF-006`) — must use word boundaries `\brent\b`.
  - `"Rs. 500 debited ... Avl Bal Rs. 10,000"` works only because `amountRegex.find()` picks the first match; if an alert leads with balance before amount, it will mis-extract (`DEF-007`).
  - Sender header (`address` in `SmsInboxImporter`) is queried in the cursor projection but **never passed** to `BankSmsParser` for spam/bank verification (`DEF-009`).
  - Multi-line or greedy merchant regex (`to SWIGGY via UPI`) can capture `"SWIGGY via UPI"` as the merchant name instead of `"SWIGGY"` (`DEF-010`).

### 7.4 Deduplication Strategy
- Primary protection: Room `UNIQUE` index on `bank_transactions.sourceMessageId` + `OnConflictStrategy.IGNORE` returning `-1L` on conflict.
- **Limitation:** For manual paste, two distinct real-world alerts with identical text on the same date produce the same SHA-256 key and the second is ignored. Documented and acceptable for Phase 2; Phase 4 can add optional user confirmation ("Force save as separate transaction").

### 7.5 `SmsInboxImporter` Permission & Cursor Handling
- Runs on `Dispatchers.IO`.
- Uses `.use { cursor -> ... }` so the cursor is always closed.
- Counts `scanned`, `imported`, `ignored` into `ImportSummary`.
- **Improvement needed:** Wrap individual cursor rows safely and report progress for large inboxes.

---

## Chapter 8: Phase 3 — Financial Intelligence Engine

### 8.1 `HealthSnapshot` Inputs & Data Completeness Guarantees
`FinancialIntelligenceEngine.analyze(...)` produces a deterministic `HealthSnapshot`:
- `projectedMinimumPaise: Long`
- `monthlyIncomePaise: Long`
- `monthlyLiabilityPaise: Long`
- `debtToIncomePercent: Int?`
- `emergencyFundGapPaise: Long`
- `spending: SpendingPeriod` (`current30DayDebitPaise`, `previous30DayDebitPaise`, `byCategoryPaise`)
- `insights: List<FinancialInsight>`

### 8.2 KPI Formulas

| KPI | Exact Formula | Edge-Case Behavior |
| :--- | :--- | :--- |
| **Lowest projected month-end** | `forecast.minOfOrNull { it.closingBalancePaise } ?: profile.openingBalancePaise` | Falls back to opening balance if forecast list empty |
| **Monthly equivalent income** | `WEEKLY`: `(amount / 12) * 52 + ((amount % 12) * 52) / 12`<br>`MONTHLY`: `amount`<br>`QUARTERLY`: `amount / 3`<br>`YEARLY`: `amount / 12` | Uses integer math only (avoids overflow for large `WEEKLY` amounts) |
| **Monthly debt payments** | Sum of `installmentPaise` for `active && (remainingInstallments == null \|\| remainingInstallments > 0)` | Excludes paid-off (`remainingInstallments == 0`) and inactive liabilities |
| **Debt-to-income %** | `if (monthlyIncome > 0) ((monthlyDebt * 100L) / monthlyIncome).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null` | Returns `null` (rendered as `"Not available"`) when income is `0` |
| **Emergency-fund gap** | `(profile.emergencyFundTargetPaise - profile.emergencyFundCurrentPaise).coerceAtLeast(0)` | Clamped to `0` when target is met or exceeded |
| **Current 30-day debits** | Sum of `DEBIT` transactions where `occurredAtEpochMillis in (nowMillis - 30d) until nowMillis` | Half-open interval prevents boundary double-counting |
| **Previous 30-day debits** | Sum of `DEBIT` transactions where `occurredAtEpochMillis in (nowMillis - 60d) until (nowMillis - 30d)` | Paired with category breakdown of current 30-day window |

### 8.3 Rule-Based Insight Engine (6 Insight Types & 3 Severities)

| InsightType | Severity | Trigger Condition | Copy / Fix Note |
| :--- | :--- | :--- | :--- |
| `INCOMPLETE_DATA` | `WARNING` | `incomes.none { it.active }` | Prompt user to add reliable income sources |
| `CASHFLOW_RISK` | `CRITICAL` | `minimumClosing < 0` | Forecast month ends below zero |
| `DEBT_BURDEN` | `WARNING` | `debtRatio != null && debtRatio >= 40` | Debt installments ≥ 40% of recorded income |
| `EMERGENCY_FUND_GAP` | `INFO` | `emergencyGap > 0` | **Starter Bug (`DEF-005`):** Currently prints raw `"${emergencyGap} paise"` instead of formatted `₹` string! |
| `SPENDING_SPIKE` | `WARNING` | `previousTotal > 0 && currentTotal > previousTotal * 125 / 100` | Latest 30-day debits > 25% above prior 30 days |
| `INCOMPLETE_DATA` | `INFO` | `transactions.isEmpty()` | No imported transaction history yet |
| `GOAL_PROGRESS` | `INFO` | `goals.any { it.active && it.currentPaise < it.targetPaise }` | Active savings goals below target |

### 8.4 Purchase Affordability Calculator & What-If Analysis
- **`affordability(availableCashPaise, purchasePaise, protectedReservePaise, commitmentsBeforeNextIncomePaise)`**
  - Requires all 4 inputs `>= 0`.
  - `after = Math.subtractExact(Math.subtractExact(availableCashPaise, purchasePaise), commitmentsBeforeNextIncomePaise)`
  - `affordable = after >= protectedReservePaise`
  - Returns `AffordabilityResult(purchasePaise, after, protectedReservePaise, affordable, explanation)`.
- **`whatIfClosingBalance(currentProjectedClosingPaise, oneTimeCostPaise)`**
  - Requires `oneTimeCostPaise >= 0`.
  - Returns `Math.subtractExact(currentProjectedClosingPaise, oneTimeCostPaise)`.
  - *Note:* `whatIfClosingBalance` is tested in `FinancialIntelligenceEngineTest.kt` but **not yet wired into the UI** (see Ch 9.1).

