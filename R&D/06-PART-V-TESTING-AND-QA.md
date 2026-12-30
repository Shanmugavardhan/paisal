# Part X — Quality Engineering, Verification & Starter Code Audit (Core R&D v2.0)

**Document ID:** `06-PART-V-TESTING-AND-QA`  
**Aligned With:** Frozen `09-FINANCIAL-DOMAIN-MODEL.md` (v4.1, 54 ACs), `11-LOGICAL-DATA-MODEL.md` (14 tables, 13 Txs), `10-SYSTEM-ARCHITECTURE.md` (16 use cases), `12-ANDROID-PLATFORM-AND-SECURITY.md` (SQLCipher, `PRAGMA foreign_keys`, `T-1`–`T-10`).

---

## 1. Testing Pyramid & Coverage Targets

| Layer | Tooling | Mandatory Coverage | Target Speed |
| :--- | :--- | :--- | :--- |
| **Pure-Kotlin Domain Unit Tests** | JUnit 4 (JVM) | All **54 Acceptance Criteria** (`09-FINANCIAL-DOMAIN-MODEL.md` Section 12) + `INV-01`–`INV-26` + `ForecastEngine` + `FinancialIntelligenceEngine` | < 2 sec |
| **SMS Parser Corpus & ReDoS Tests** | JUnit 4 (JVM) | 30+ Indian bank templates + OTP/promo/ambiguous rejections + **2,000-char body cap** + canonical `sms-fb:` hash (NFC/LF/sender/UTC) | < 1 sec |
| **Use-Case / Unit-of-Work Tests** | JUnit 4 + `kotlinx-coroutines-test` + in-memory `TransactionRunner` | All **16 use cases**, verifying rollback on **both** exceptions and `DomainResult.Err` (parity with Room adapter) | < 3 sec |
| **Room / SQLCipher Instrumentation Tests** | `AndroidJUnit4` + SQLCipher + `MigrationTestHelper` *(for future `v1 → v2+` upgrades)* | Assert **`PRAGMA foreign_keys` returns `1`**, test all **9 partial unique indexes**, composite FK `planned_occurrences → schedule_version_snapshots`, `RollbackSignal` rollback, and SQLite constraint → `DomainError` mapping | Emulator / Device |
| **Backup & Security Tests** | JVM + Instrumentation | Argon2id/PBKDF2-600k round-trip, **AAD header-tamper rejection**, wrong-passphrase rejection, **zero plaintext staging**, `Wipe All Data` file deletion (`.db`, `-wal`, `-shm`, `-journal`, Keystore alias), **`BiometricManager.canAuthenticate(...)` no-lock-screen fallback**, **merged-manifest zero `INTERNET` / zero `READ_SMS` in `manual` APK**, and **dex/bytecode check** confirming zero `Telephony.Sms` in `manualRelease` | CI / Per release |
| **Compose UI, Lifecycle & Accessibility Tests** | `createComposeRule()` | Onboarding, CRUD, `DomainWarning` rendering, **`AllocationSelectionRequired`** multi-occurrence partial reversal picker, **`dayTick` midnight rollover in `financialZoneId`**, `BiometricPrompt` API-level branch, TalkBack labels, `48dp` targets, `200%` font scale | Emulator |

---

## 2. Realistic Device Benchmark Criteria

Measure on a representative **mid-range Android device (release build, R8 enabled, SQLCipher enabled)**:
- **Forecast (`ForecastEngine`):** 50 incomes, 20 liabilities, 100 expenses over 24 months → **< 50 ms**.
- **SMS Parser:** 10,000 alerts (≤ 2,000 chars each) → **< 2 s**, zero regex stalls.
- **Dashboard Recompute (`DashboardStateAssembler`):** 5,000 posted transactions + 500 occurrences + 500 confirmed links → **< 100 ms** off-main-thread.
- **SQLCipher Cold Open:** Keystore unwrap + DB open → **< 250 ms** perceived startup.

---

## 3. CI / Local Verification Gate Commands

```bash
# 1. Pure-Kotlin JVM unit & use-case tests (both flavors)
./gradlew testManualDebugUnitTest testDirectInboxDebugUnitTest

# 2. Build both flavors (verify flavor isolation & R8 keep rules)
./gradlew assembleManualDebug assembleDirectInboxDebug assembleManualRelease

# 3. Verify merged manifests (zero INTERNET in both; zero READ_SMS in manual; Telephony optional in directInbox)
./gradlew processManualReleaseMainManifest processDirectInboxDebugMainManifest

# 4. Instrumentation tests (SQLCipher, PRAGMA foreign_keys, RollbackSignal, Backup AAD, UI)
./gradlew connectedManualDebugAndroidTest connectedDirectInboxDebugAndroidTest

# 5. Android Lint & release dex check (confirm zero Telephony.Sms in manualRelease)
./gradlew lintManualDebug
```

---

## 4. Phase 1–3 Starter Code Defect & Gap Register (`DEF-001` – `DEF-014`)

Audited from `PaisaPilot-Phase1.zip`, `PaisaPilot-Phase2.zip`, and `PaisaPilot-Phase3.zip`:

| ID | Sev | Area / File | Finding | v2.0 Resolution |
| :--- | :---: | :--- | :--- | :--- |
| **`DEF-001`** | **P0** | `app/build.gradle.kts`, `PaisaPilotDatabase.kt` | `exportSchema = true` without KSP `room.schemaLocation` | Configured in Slice 0; clean Room `v1` Core v2.0 baseline (`12` Section 1) |
| **`DEF-002`** | **P0** | `build.gradle.kts`, `gradle-wrapper.properties` | Bleeding-edge versions (`AGP 9.4.0`, `Kotlin 2.4.10`, `compileSdk 37`), missing `gradlew` | Pin verified stable matrix in `libs.versions.toml` + commit wrapper (`12` Section 1) |
| **`DEF-003`** | **P1** | `MainActivity.kt` (P3) | `remember(...)` keyed on `transactions` (100) instead of `allTransactions` | Replaced by anti-tearing `DashboardStateAssembler` in `ViewModel` (`10` Section 5) |
| **`DEF-004`** | **P1** | `ForecastEngine.kt` | `occurrenceIndex > 500` silent cap | Finite quotas govern `LIABILITY` snapshots; non-liability recurring plans materialize lazily over `[effectiveFromDate, horizonEnd]` from their anchors (`09` Section 5.2) |
| **`DEF-005`** | **P1** | `FinancialIntelligenceEngine.kt` | `EMERGENCY_FUND_GAP` prints raw `"${emergencyGap} paise"` | Formatted INR in UI layer via `BigDecimal` |
| **`DEF-006`** | **P1** | `BankSmsParser.kt` | Substring `"rent"` false-matches `"different"`/`"parent"` | Word-boundary regex `\brent\b` |
| **`DEF-007`** | **P1** | `MainActivity.kt` | No CRUD / reconciliation UI | 5-tab v2.0 navigation (`05-PART-IV-UI-AND-WORKFLOWS.md`) |
| **`DEF-008`** | **P2** | `BankSmsParser.kt` | Credits containing `"refund"`/`"reversed"` mapped to `INCOME` | Separate `REFUND` / `REVERSAL` types (`09` Section 6) |
| **`DEF-009`** | **P2** | `SmsInboxImporter.kt` | Cursor `address` queried but never passed to parser | Sender-ID header heuristic check (`12` `T-5`) |
| **`DEF-010`** | **P2** | `BankSmsParser.kt` | Greedy merchant regex captures `"SWIGGY via UPI"` | Stop tokens (`\bvia\b`, `\bon\b`, `\bref\b`, `\bavl\b`) |
| **`DEF-011`** | **P2** | `MainActivity.kt` | Unused `FinancialRepository`, direct DB access, `packageName.endsWith(".direct")` | `AppContainer` + `DirectInboxSmsPort` flavor split (`10` Section 7) |
| **`DEF-012`** | **P2** | `AffordabilityCard` | Invalid input silently ignored | Typed `DomainError` inline validation (`10` Section 4) |
| **`DEF-013`** | **P3** | `formatRupees` | `paise / 100.0` (`Double`) formatting | `BigDecimal.valueOf(paise, 2)` (`en-IN`) |
| **`DEF-014`** | **P3** | `FinancialIntelligenceEngine.kt` | `whatIfClosingBalance()` unused in UI | Wired on Forecast screen |
