# Part V — Testing, QA & Starter Code Audit

---

## Chapter 11: Testing Pyramid & Verification Matrix

### 11.1 Layer-by-Layer Testing Strategy

| Layer | Framework / Tool | Target Coverage | Speed |
| :--- | :--- | :--- | :--- |
| **Pure-Kotlin Domain Unit Tests** | JUnit 4 (JVM) | `ForecastEngine`, `FinancialIntelligenceEngine` — 100% branch coverage on math & rules | < 1 sec |
| **SMS Parser Corpus Tests** | JUnit 4 (JVM) | `BankSmsParser` — 30+ real-world Indian bank alert formats + adversarial OTP/promo/ambiguous rejections (Appendix B) | < 1 sec |
| **Repository & ViewModel Tests** | JUnit 4 + `kotlinx-coroutines-test` + fake/in-memory DAOs | `StateFlow` emission, CRUD round-trips, clock injection, `allTransactions` reactive recomputation | < 2 sec |
| **Room Migration Tests** | `MigrationTestHelper` (AndroidX Room Testing) | `1 → 2`, `2 → 3`, and chained `1 → 3` preserving existing rows & unique index | Emulator / Robolectric |
| **Compose UI Tests** | `createComposeRule()` | Onboarding validation, CRUD add/edit/delete, affordability error states, flavor button gating | Emulator |
| **Manual Device Smoke Tests** | Physical Android device (API 26+ & API 34+) | `manualDebug` (no permission prompt), `directInboxDebug` (permission grant/deny/re-scan dedupe) | Per release |

### 11.2 Room Migration Test Specification
Before shipping any schema change:
1. Enable `room.schemaLocation` in KSP (`app/build.gradle.kts`) so `1.json`, `2.json`, and `3.json` exist under `app/schemas/`.
2. Add `androidTestImplementation("androidx.room:room-testing:2.8.5")`.
3. Verify:
   - **`migrate1To2()`**: Insert a Phase 1 `financial_profile` and `income_sources` row; run `MIGRATION_1_2`; assert `bank_transactions` table exists, `UNIQUE` index rejects duplicate `sourceMessageId`, and Phase 1 rows are intact.
   - **`migrate2To3()`**: Insert a Phase 2 `financial_profile` (without `emergencyFundCurrentPaise`) and a `bank_transactions` row; run `MIGRATION_2_3`; assert `emergencyFundCurrentPaise == 0L` and transaction row is intact.
   - **`migrate1To3()`**: Validate chained migration directly from v1 to v3.

### 11.3 Performance, Scale & Fuzz Test Targets
- **Forecast latency:** `project()` with 50 incomes, 20 liabilities, 100 expenses over 24 months completes in `< 50 ms` on JVM.
- **SMS parser throughput:** 10,000 messages parsed in `< 2 s` on JVM with zero `Regex` catastrophic backtracking (ReDoS check on merchant patterns).
- **Transaction history scale:** `FinancialIntelligenceEngine.analyze()` with 5,000 `BankTransaction` rows completes in `< 50 ms`.

### 11.4 CI / Local Verification Gate Commands
Once the Gradle wrapper is generated and toolchain versions are verified:
```bash
# 1. Pure-Kotlin unit tests (manual flavor)
./gradlew testManualDebugUnitTest

# 2. Compile both flavors to ensure manifest/flavor isolation stays clean
./gradlew assembleManualDebug assembleDirectInboxDebug

# 3. Migration & Compose instrumentation tests (when emulator/device available)
./gradlew connectedManualDebugAndroidTest

# 4. Android Lint check
./gradlew lintManualDebug
```

---

## Chapter 12: Phase 1–3 Starter Code Defect & Gap Register

Every item below was found by directly auditing the source files in `PaisaPilot-Phase1.zip`, `PaisaPilot-Phase2.zip`, and `PaisaPilot-Phase3.zip`.

### 12.1 Summary by Severity
- **P0 (Build / Data Correctness Blockers):** 2 items
- **P1 (Functional Bugs & Critical Missing Slices):** 5 items
- **P2 (Parser Edge Cases & Architecture Debt):** 5 items
- **P3 (Polish & Future-Readiness):** 2 items

### 12.2 Full Defect Register (`DEF-001` – `DEF-014`)

| ID | Sev | Area / File | Finding | Required Fix Before Build Freeze / Release |
| :--- | :---: | :--- | :--- | :--- |
| **`DEF-001`** | **P0** | `app/build.gradle.kts`, `PaisaPilotDatabase.kt` | `exportSchema = true` is set, but KSP `room.schemaLocation` is not configured. No schema JSONs exist for migration verification. | Add `ksp { arg("room.schemaLocation", "$projectDir/schemas") }` and commit `1.json`–`3.json`. |
| **`DEF-002`** | **P0** | `build.gradle.kts`, `gradle-wrapper.properties` | Bleeding-edge versions (AGP `9.4.0`, Gradle `9.6.0`, Kotlin `2.4.10`, KSP `2.4.10-2.0.2`, `compileSdk 37`) and missing `gradlew` / `gradle-wrapper.jar`. | Verify sync in Android Studio; adjust to installed stable versions if needed; commit Gradle wrapper. |
| **`DEF-003`** | **P1** | `MainActivity.kt` (Phase 3) | `remember(profile, income, liabilities, expenses, goals, transactions, forecast)` keys on `transactions` (latest 100) instead of `allTransactions`. Older transaction updates or initial load race can leave `healthSnapshot` stale! | Replace key `transactions` with `allTransactions` (better: compute in `ViewModel` via `combine`). |
| **`DEF-004`** | **P1** | `ForecastEngine.kt` | `if (occurrenceIndex > 500) break` silently stops generating occurrences if a recurring item's start date is > 9.6 years ago (weekly). | Fast-forward stale unbounded recurrence start dates to `windowStart` before looping. |
| **`DEF-005`** | **P1** | `FinancialIntelligenceEngine.kt` | `EMERGENCY_FUND_GAP` insight text displays raw `"${emergencyGap} paise"` instead of formatted rupees (`₹`). | Store structured parameters in `FinancialInsight` or format `emergencyGap` cleanly in INR in UI layer. |
| **`DEF-006`** | **P1** | `BankSmsParser.kt` | `listOf("rent").any(text::contains)` causes false positives on words like `"parent"`, `"current"`, `"different"`. | Replace substring match with word-boundary regex `Regex("\\brent\\b")`. |
| **`DEF-007`** | **P1** | `MainActivity.kt` | No CRUD screens exist for Income, Liabilities, Expenses, Goals, or Transaction category review/delete. `goalDao().upsert()` and `transactionDao().reviewCategory()` are unreachable from UI. | Implement the 5-tab navigation & CRUD forms specified in Ch 9. |
| **`DEF-008`** | **P2** | `BankSmsParser.kt` | `CREDIT` alerts containing `"refund"` or `"reversed"` are classified as `TransactionCategory.INCOME`, inflating income perception. | Add `REFUND` or tag credit reversals separately from salary/income. |
| **`DEF-009`** | **P2** | `SmsInboxImporter.kt`, `BankSmsParser.kt` | SMS sender `address` is queried in `SmsInboxImporter` cursor projection but never used for bank header filtering or confidence adjustment. | Pass `sender: String?` optionally to `parse(body, sender)` for future sender allowlist/scoring. |
| **`DEF-010`** | **P2** | `BankSmsParser.kt` | Merchant regex `to\s+([A-Z0-9][A-Z0-9 .&_-]{2,35})` can greedily capture trailing prepositions like `"SWIGGY via UPI"`. | Stop capture at boundary tokens (`\bvia\b`, `\bon\b`, `\bref\b`, `\bavl\b`, `\bupi\b`, period/comma). |
| **`DEF-011`** | **P2** | `MainActivity.kt`, `FinancialRepository.kt` | `FinancialRepository` is unused; `MainActivity` directly accesses Room DB, runs `LocalDate.now()` in Compose, and detects flavor via `packageName.endsWith(".direct")`. | Wire `FinancialRepository` + `ViewModel` + injected `Clock` + `BuildConfig.DIRECT_SMS_ENABLED`. |
| **`DEF-012`** | **P2** | `MainActivity.kt` (`AffordabilityCard`) | Invalid or negative input in `AffordabilityCard` is silently ignored when button is tapped (no error message shown). | Add explicit inline validation error message matching `ProfileSetupCard`. |
| **`DEF-013`** | **P3** | `MainActivity.kt` (`formatRupees`) | `paise / 100.0` converts `Long` to `Double` for formatting; loses exact paise precision for extreme balances. | Format via `BigDecimal.valueOf(paise, 2)` with `NumberFormat.getCurrencyInstance(Locale("en", "IN"))`. |
| **`DEF-014`** | **P3** | `FinancialIntelligenceEngine.kt` | `whatIfClosingBalance()` exists and is unit-tested, but has no UI control yet. | Add interactive one-time-cost what-if card on the Forecast screen (Ch 9.1). |

