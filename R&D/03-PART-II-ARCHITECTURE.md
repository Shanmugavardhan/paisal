# Part II — Architecture, Data & Security

---

## Chapter 3: System Architecture & Target Layering

### 3.1 Current Starter Architecture vs. Target Production Architecture
In the Phase 1–3 starter ZIPs:
- `MainActivity.kt` directly holds a `PaisaPilotDatabase` reference, collects 7 separate DAO `Flow`s with `LaunchedEffect`, runs domain engines inside `remember {}`, handles SMS permission results, and renders all UI in one file.
- `FinancialRepository.kt` exists but is unused and does not include `goals` or `transactions`.

**Target architecture (required before scaling beyond starter):**

```mermaid
flowchart TD
    UI["Compose Screens & Components (ui/)"] --> VM["ViewModels + StateFlow (ui/viewmodel/)"]
    VM --> REPO["FinancialRepository (data/)"]
    VM --> FORECAST["ForecastEngine (domain/)"]
    VM --> INTEL["FinancialIntelligenceEngine (domain/)"]
    UI -.->|directInbox flavor only| IMPORTER["SmsInboxImporter (sms/)"]
    IMPORTER --> PARSER["BankSmsParser (sms/)"]
    IMPORTER --> REPO
    REPO --> DB["PaisaPilotDatabase (Room v3)"]
    DB --> DAOS["ProfileDao / IncomeDao / LiabilityDao / ExpenseDao / GoalDao / TransactionDao"]
```

### 3.2 Unidirectional Data Flow (UDF)
- **Single source of truth:** Room DAOs emit `Flow<T>`.
- **`FinancialRepository`** exposes combined reactive streams and suspend CRUD methods for all 6 tables.
- **`MainViewModel` (or feature ViewModels)** combine DAO flows into a single immutable `PaisaPilotUiState` exposed via `StateFlow` using `SharingStarted.WhileSubscribed(5_000)`.
- **One-shot UI events** (snackbar/import result messages, validation errors, navigation) travel via state or event channel—never mutated inside composable bodies.
- **No direct DB calls from Composables.**

### 3.3 Dependency Graph & Pure-Kotlin Domain Isolation
- `com.paisapilot.domain.*` (`ForecastEngine`, `FinancialIntelligenceEngine`) must have **zero Android framework imports** (`android.*`, `androidx.*`). This guarantees fast JVM unit tests.
- `com.paisapilot.sms.BankSmsParser` must also remain **pure Kotlin** (zero Android imports) so the entire Indian bank SMS test corpus runs in milliseconds on JVM.
- `com.paisapilot.sms.SmsInboxImporter` is the only SMS class that depends on Android `Context`, `ContentResolver`, and `Telephony.Sms`.

### 3.4 Clock Injection (`java.time.Clock`) for Deterministic Testing
Currently, `MainActivity.kt` calls `LocalDate.now()` directly inside Compose, and `FinancialIntelligenceEngine.analyze()` defaults `nowMillis: Long = System.currentTimeMillis()`.
- **R&D Standard:** Inject `clock: Clock = Clock.systemDefaultZone()` into ViewModels/Repositories and pass explicit `asOfDate` / `nowMillis` into domain engines. This eliminates flaky midnight/timezone/30-day-window tests.

---

## Chapter 4: Data Schema Evolution (v1 → v2 → v3) & Migrations

### 4.1 Complete Entity-Relationship Specification (6 Tables)

All monetary columns are `INTEGER NOT NULL` (or nullable `INTEGER`) storing **paise**.

| Table | Entity Class | Primary Key | Key Columns | Indexes / Constraints | Introduced |
| :--- | :--- | :--- | :--- | :--- | :---: |
| `financial_profile` | `FinancialProfile` | `id` (`Long`, singleton `1`) | `displayName`, `currencyCode` (`"INR"`), `openingBalancePaise`, `asOfEpochDay`, `emergencyFundTargetPaise`, `emergencyFundCurrentPaise` *(v3)*, `createdAtEpochMillis` | Singleton row `id = 1` | v1 (extended v3) |
| `income_sources` | `IncomeSource` | `id` (autoGenerate) | `name`, `amountPaise`, `frequency`, `nextExpectedEpochDay`, `active` | — | v1 |
| `liabilities` | `Liability` | `id` (autoGenerate) | `name`, `type`, `outstandingPaise?`, `installmentPaise`, `remainingInstallments?`, `nextDueEpochDay`, `annualInterestRateBps?`, `active` | — | v1 |
| `recurring_expenses` | `RecurringExpense` | `id` (autoGenerate) | `name`, `category`, `amountPaise`, `frequency`, `nextDueEpochDay`, `active` | — | v1 |
| `financial_goals` | `FinancialGoal` | `id` (autoGenerate) | `name`, `targetPaise`, `currentPaise`, `targetEpochDay?`, `priority`, `active` | — | v1 |
| `bank_transactions` | `BankTransaction` | `id` (autoGenerate) | `sourceMessageId?`, `amountPaise`, `direction`, `category`, `merchant?`, `paymentRail?`, `accountHint?`, `occurredAtEpochMillis`, `confidence`, `source`, `reviewed`, `createdAtEpochMillis` | `UNIQUE(sourceMessageId)`<br>`INDEX(occurredAtEpochMillis)` | v2 |

> **SQLite note on `UNIQUE(sourceMessageId)`:** SQLite allows multiple `NULL` values in a `UNIQUE` index, which is useful if future manual transactions omit `sourceMessageId`. Non-null `sourceMessageId` values (SMS `_id` or `manual:<sha256>:<epochDay>`) are strictly deduplicated via `OnConflictStrategy.IGNORE`.

### 4.2 Enum TypeConverters & Persistence Compatibility Rules
`Converters.kt` maps 7 enums via `.name` / `Enum.valueOf(value)`:
- `Frequency`: `WEEKLY`, `MONTHLY`, `QUARTERLY`, `YEARLY`
- `LiabilityType`: `EMI`, `PERSONAL_LOAN`, `BORROWING`, `CREDIT_CARD`, `OTHER`
- `ExpenseCategory`: `RENT`, `FOOD`, `NUTRITION`, `MEDICAL`, `UTILITIES`, `TRANSPORT`, `FAMILY`, `HOUSEHOLD`, `ENTERTAINMENT`, `PERSONAL`, `OTHER`
- `GoalPriority`: `LOW`, `MEDIUM`, `HIGH`
- `TransactionDirection`: `DEBIT`, `CREDIT`
- `TransactionCategory`: `FOOD`, `GROCERIES`, `TRANSPORT`, `MEDICAL`, `UTILITIES`, `SHOPPING`, `RENT`, `TRANSFER`, `CASH_WITHDRAWAL`, `INCOME`, `ENTERTAINMENT`, `OTHER`
- `TransactionSource`: `BANK_SMS`, `MANUAL`

**Compatibility Rule:** Never rename or delete an existing enum constant without a Room migration that updates persisted string values.

### 4.3 Migration Contracts (`MIGRATION_1_2`, `MIGRATION_2_3`)

| Migration | SQL Actions | Data Preserved |
| :--- | :--- | :--- |
| **`MIGRATION_1_2`** | Creates `bank_transactions` table with all 12 columns + `UNIQUE` index on `sourceMessageId` + index on `occurredAtEpochMillis` | All Phase 1 rows across 5 tables |
| **`MIGRATION_2_3`** | `ALTER TABLE financial_profile ADD COLUMN emergencyFundCurrentPaise INTEGER NOT NULL DEFAULT 0` | All Phase 1 & Phase 2 rows; existing profile gets `0` paise |
| **Chained `1 → 3`** | Room executes `MIGRATION_1_2` then `MIGRATION_2_3` automatically | Full upgrade path verified by test |

### 4.4 Room Schema Export & KSP Configuration
`PaisaPilotDatabase` declares `exportSchema = true`, **but** `app/build.gradle.kts` currently omits the KSP argument `room.schemaLocation`.
- **Required Fix (see `DEF-001`):**
  ```kotlin
  ksp {
      arg("room.schemaLocation", "$projectDir/schemas")
  }
  ```
  Commit generated `1.json`, `2.json`, `3.json` schemas under `app/schemas/com.paisapilot.data.PaisaPilotDatabase/` so `MigrationTestHelper` can validate every migration automatically.

---

## Chapter 5: Build Flavors, Toolchain Audit & Security/Privacy

### 5.1 Product Flavors (`manual` vs. `directInbox`)

| Attribute | `manual` Flavor (Default) | `directInbox` Flavor (Restricted) |
| :--- | :--- | :--- |
| `applicationId` | `com.paisapilot` | `com.paisapilot.direct` |
| `versionNameSuffix` | `-manual` | `-direct` |
| `READ_SMS` permission | **NOT declared** | Declared in `app/src/directInbox/AndroidManifest.xml` |
| UI Ingestion Control | Paste single bank alert + date field | "Scan recent bank SMS" button + runtime permission launcher |
| Side-by-side install | Yes (distinct `applicationId`) | Yes (distinct `applicationId`) |
| Google Play safe? | **Yes** | **No** (restricted policy) |

**Flavor Detection Improvement:** Currently `MainActivity.kt` detects the flavor via `activity.packageName.endsWith(".direct")`. Target standard: use a `BuildConfig.DIRECT_SMS_ENABLED` boolean field per flavor (with `buildFeatures { buildConfig = true }`) or flavor-specific source set implementations to avoid brittle string matching.

### 5.2 Toolchain & Dependency Version Verification Checklist
The starter ZIPs specify very bleeding-edge versions:
- Gradle Wrapper: `9.6.0`
- AGP: `9.4.0`
- Kotlin / Compose Plugin: `2.4.10`
- KSP: `2.4.10-2.0.2`
- Compose BOM: `2026.09.00`
- Room: `2.8.5`
- `compileSdk` / `targetSdk`: `37`, `minSdk`: `26`, JDK `17`
- Note: **No `gradlew` / `gradlew.bat` / `gradle-wrapper.jar` is included in the ZIPs.**

Before running the first build:
1. Open in Android Studio and verify whether AGP `9.4.0` + Kotlin `2.4.10` + KSP `2.4.10-2.0.2` + `compileSdk 37` resolve cleanly from configured repositories (`google()`, `mavenCentral()`).
2. Generate and commit the Gradle wrapper (`gradle wrapper`) if building from CLI/CI.
3. Confirm `room.schemaLocation` KSP arg produces `3.json` cleanly.

### 5.3 Privacy-by-Design Threat Model

| Asset / Risk | Threat | Mitigation in Phases 1–3 |
| :--- | :--- | :--- |
| Raw bank SMS bodies | OTPs, balances, account numbers leaked or persisted | Parsed strictly in memory; **never** written to DB or logs |
| Network exfiltration | Third-party SDK or accidental upload | **No `INTERNET` permission** declared in any manifest |
| Cloud backup leakage | Sensitive DB backed up unencrypted | `android:allowBackup="false"` in main manifest |
| Duplicate SMS replay | Double-counting transactions on re-scan | `UNIQUE` index on `sourceMessageId` + `OnConflictStrategy.IGNORE` |
| Same-day manual paste collisions | Two identical alerts pasted intentionally vs. accidentally | SHA-256 of trimmed body + `epochDay` (documented limitation: two identical real purchases of exact same amount & wording on same day collide—see Ch 7.4) |
| Sensitive screen visibility | Shoulder-surfing / unlocked phone | *Out of scope for Phase 1–3; planned for Phase 4 (App Lock / SQLCipher)* |

### 5.4 Backup & App-Lock Readiness
Phases 1–3 do **not** yet include encrypted backup/export or biometric app-lock. Before storing full real-world financial history long-term, **Phase 4** must add:
- SQLCipher or Android Keystore-wrapped backup export/import
- Biometric / PIN app lock with `FLAG_SECURE` option for recents thumbnail masking.

