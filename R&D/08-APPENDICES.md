# Appendices

---

## Appendix A: Glossary, Abbreviations & Units

| Term | Definition |
| :--- | :--- |
| **Paise** | Smallest INR currency unit; `100 paise = ₹1.00`. Stored as signed 64-bit `Long`. |
| **Bps (Basis Points)** | `1 bps = 0.01%`; e.g., `1050 bps = 10.50%` annual interest (`annualInterestRateBps`). |
| **Epoch Day** | Number of days since `1970-01-01` (`LocalDate.toEpochDay()`). Timezone-independent. |
| **Epoch Millis** | Milliseconds since `1970-01-01T00:00:00Z`. Used for `bank_transactions.occurredAtEpochMillis`. |
| **`asOfEpochDay`** | The anchor date on which `FinancialProfile.openingBalancePaise` is considered accurate. |
| **DTI (Debt-to-Income)** | Recorded active monthly debt installments divided by recorded monthly equivalent income (%). Not a credit score. |
| **Anchor-Day Clamping** | Keeping a recurring item's original day-of-month (e.g., 31st) and clamping only for shorter months (Feb 28/29, Apr 30). |
| **KSP** | Kotlin Symbol Processing (used by Room compiler to generate DAO/database implementations and schema JSONs). |
| **UDF** | Unidirectional Data Flow (State flows down from ViewModel; events flow up from Composables). |
| **ADR** | Architecture Decision Record. |

---

## Appendix B: Indian Bank SMS Test Corpus & Expected Parse Matrix

Use these cases to expand `BankSmsParserTest.kt` into a regression suite before releasing Phase 2/3.

| # | Sample SMS Body | Expected Result | Direction | Amount (Paise) | Rail | Category | Notes |
| :---: | :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| 1 | `Your A/c XX1234 is debited by Rs. 450.00 at SWIGGY via UPI` | Parsed | `DEBIT` | `45_000` | `UPI` | `FOOD` | Existing baseline test |
| 2 | `INR 1,250.50 spent on Card ending 9876 at ZOMATO on 28-12-26` | Parsed | `DEBIT` | `125_050` | `null` | `FOOD` | Comma + decimal + card hint |
| 3 | `Rs 25000.00 credited to A/c *4321 by NEFT` | Parsed | `CREDIT` | `2_500_000` | `NEFT` | `INCOME` | Salary/NEFT credit |
| 4 | `₹999 debited from A/c XX0012 towards AIRTEL broadband` | Parsed | `DEBIT` | `99_900` | `null` | `UTILITIES` | Rupee symbol `₹` without decimals |
| 5 | `Rs. 2,000.00 withdrawn from ATM A/c XX5678` | Parsed | `DEBIT` | `200_000` | `ATM` | `CASH_WITHDRAWAL` | ATM withdrawal |
| 6 | `Rs. 15,000.00 paid to LANDLORD towards house rent via IMPS` | Parsed | `DEBIT` | `1_500_000` | `IMPS` | `RENT` | Legitimate rent match |
| 7 | `Rs. 800.00 debited for different services at STORE` | Parsed | `DEBIT` | `80_000` | `null` | `OTHER` *(not `RENT`!)* | Tests **`DEF-006`** word boundary |
| 8 | `Rs. 300.00 refunded to your A/c XX1234 from AMAZON` | Parsed | `CREDIT` | `30_000` | `null` | `REFUND` / `INCOME` | Tests **`DEF-008`** decision |
| 9 | `Your OTP is 123456. Do not share it.` | **Null** | — | — | — | — | Existing OTP rejection test |
| 10 | `Rs. 100.00 available balance in A/c XX1234` | **Null** | — | — | — | — | Existing ambiguous balance test |
| 11 | `Get instant loan offer of Rs. 5,00,000! Zero processing fee.` | **Null** | — | — | — | — | Promotional rejection |
| 12 | `Rs. 500 debited and Rs. 500 credited back as reversal` | **Null** | — | — | — | — | Both debit & credit words → reject |
| 13 | `INR 0.00 debited from A/c XX1234` | **Null** | — | — | — | — | Zero amount rejected |
| 14 | `Avl Bal Rs. 10,000.00. Rs. 450.00 debited at BIGBASKET via UPI` | Parsed (target fix) | `DEBIT` | `45_000` | `UPI` | `GROCERIES` | Balance-first alert edge case |

---

## Appendix C: Architecture Decision Records (ADRs)

| ADR ID | Decision | Rationale | Status |
| :--- | :--- | :--- | :---: |
| **`ADR-001`** | Store all currency as integer paise (`Long`) | Eliminates floating-point rounding drift in financial sums and forecasts | Accepted |
| **`ADR-002`** | Pure-Kotlin `domain/` and `BankSmsParser` | Fast, deterministic JVM testing with zero Android/emulator dependency | Accepted |
| **`ADR-003`** | Never store raw SMS message bodies | Minimizes privacy/security blast radius; only structured metadata persisted | Accepted |
| **`ADR-004`** | Split `manual` and `directInbox` product flavors | Keeps default build compliant with Google Play `READ_SMS` policy | Accepted |
| **`ADR-005`** | Deterministic Kotlin math; no LLM arithmetic | Prevents hallucinated balances, debt ratios, or affordability answers | Accepted |
| **`ADR-006`** | Separate `emergencyFundCurrentPaise` from `openingBalancePaise` | Prevents double-counting or confusing spendable cash with protected reserves | Accepted |
| **`ADR-007`** | `android:allowBackup="false"` and zero `INTERNET` permission | Prevents unencrypted financial DB exfiltration in Phases 1–3 | Accepted |
| **`ADR-008`** | Adopt `ViewModel` + `FinancialRepository` + injected `Clock` before CRUD | Eliminates Compose recomputation bugs (`DEF-003`) and flaky date tests | Accepted (Build Step 2) |

---

## Appendix D: Post-R&D Implementation Roadmap (Vertical Slices to v0.3.0)

| Sprint / Slice | Deliverables | Defects Closed | Exit Verification |
| :--- | :--- | :---: | :--- |
| **Slice 0 — Repo & Toolchain** | Unpack Phase 3 into clean project dir, verify AGP/Kotlin/KSP/SDK, commit `gradlew`, configure `room.schemaLocation`, commit `1.json`–`3.json` | `DEF-001`, `DEF-002` | `assembleManualDebug` & `assembleDirectInboxDebug` green |
| **Slice 1 — Architecture & Domain Fixes** | Wire `FinancialRepository` + `MainViewModel` + `Clock`, fix `allTransactions` key, fix `ForecastEngine` stale-date cap, fix `emergencyGap` INR formatting, add `BuildConfig.DIRECT_SMS_ENABLED` | `DEF-003`, `DEF-004`, `DEF-005`, `DEF-011`, `DEF-013` | Expanded JVM unit test suite green |
| **Slice 2 — SMS Parser Hardening** | Word-boundary regex (`\brent\b`), merchant stop-tokens, optional `sender`, refund tagging decision, expand `BankSmsParserTest` with Appendix B corpus | `DEF-006`, `DEF-008`, `DEF-009`, `DEF-010` | All 14+ corpus tests green |
| **Slice 3 — Navigation & Full CRUD UI** | 5-tab Compose navigation, Onboarding, Income/Liability/Expense/Goal add-edit-delete-toggle forms, Transaction category review UI, Affordability validation, What-If card | `DEF-007`, `DEF-012`, `DEF-014` | Compose UI tests + manual walkthrough green |
| **Slice 4 — Migration & Release QA** | `MigrationTestHelper` tests (`1→2`, `2→3`, `1→3`), Android Lint, device smoke tests (`manualDebug` + `directInboxDebug`) | — | All Ch 11 gates green → **Tag `v0.3.0`** |

---

## Appendix E: Out-of-Scope Future Phases (Phase 4+)

Parked here so they do **not** destabilize the Phase 1–3 R&D freeze:
- **Phase 4 — Security & Data Portability:** SQLCipher database encryption, biometric/PIN app lock, `FLAG_SECURE`, encrypted JSON/CSV export & import, manual bank statement (CSV/PDF) import.
- **Phase 5 — Reconciliation & Smart Categorization:** Linking parsed `BankTransaction` rows to scheduled `RecurringExpense`/`Liability` items, transfer self-matching (avoid double-counting own-account transfers), on-device merchant-to-category learning from user-reviewed edits, optional confirmation for duplicate same-day manual alerts.
- **Phase 6 — Multi-Device / Ecosystem (Optional):** Daily cash-timing calendar view, budget envelopes, variable expense forecasting (moving averages), and optional regulated Account Aggregator (AA) integration if product direction evolves.

