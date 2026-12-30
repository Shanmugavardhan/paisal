# PaisaPilot — Core R&D v2.0: System Architecture

**Document ID:** `10-SYSTEM-ARCHITECTURE`  
**Review Stage:** **Step 4.2 — System Architecture** (Derived from Frozen `09-FINANCIAL-DOMAIN-MODEL.md` v4.1 & `11-LOGICAL-DATA-MODEL.md`)  
**Status:** **FROZEN** — Step 4.2 Approved Baseline (All 6 Targeted Contract Fixes Applied)  
**Scope:** Persistence-agnostic software architecture — layer boundaries, dependency rules, repository contracts, result-aware `TransactionRunner` unit-of-work, application/use-case services, typed error & warning taxonomies, reactive UDF data-flow, `Clock` / timezone injection, flavor-isolated SMS ingestion boundary, and ADRs.  
**Non-Scope:** **No Room annotations, no Hilt/Koin boilerplate, no Compose UI implementation code.**

---

## 1. Architectural Principles

1. **Strict Clean Layering (Inward Dependencies Only):** Domain logic depends on **zero** Android/UI/DB frameworks. All pure financial math, parsing, and validation run in milliseconds on the JVM.
2. **Deterministic Integer Math:** All amounts are `Long` paise; overflow guarded with `Math.addExact` / `Math.subtractExact`. No LLM ever computes financial numbers.
3. **Single Source of Truth (Derived Read-Models):** Balances (`calculatedBalance`, `calculatedBalanceAt`), KPIs (`Total Liquid Cash`, `Free Spendable Cash`, DTI), and `Liability.remainingInstallments`/`nextDueDate` are **computed from authoritative ledger/occurrence tables**—never cached independently as mutable truth.
4. **Atomic Cross-Row Integrity (Identical Prod/Test Rollback):** All multi-table invariants execute inside `TransactionRunner.inTransactionResult { ... }`, rolling back on **both** thrown exceptions and `DomainResult.Err`.
5. **Flavor-Isolated Capabilities:** The `manual` flavor contains **zero `READ_SMS` permission and zero `Telephony.Sms` query code** in its compiled bytecode, while still supporting manual SMS paste/import in `src/main/`.

---

## 2. Layer Boundaries & Dependency Rule

```mermaid
flowchart TD
    UI["Presentation / Compose UI (ui/)"] --> VM["ViewModels & UiState (ui/viewmodel/)"]
    VM --> UC["Application / Use-Case Services (application/)"]
    UC --> DOM["Pure-Kotlin Domain Calculators & Validators (domain/)"]
    UC --> REPO["Repository Interfaces + TransactionRunner (domain/ports/)"]
    UC --> SMS_API["DirectInboxSmsPort Interface (domain/ports/)"]
    UC --> PARSER["Pure-Kotlin BankSmsParser (sms/core/)"]
    UC --> CLK["TimeProvider / FinancialZoneProvider"]
    VM --> CLK
    DATA["Persistence Adapters (data/ — Room v2.0+)"] -.->|implements| REPO
    SMS_MANUAL["NoOpDirectInboxSmsAdapter (src/manual/)"] -.->|implements| SMS_API
    SMS_DIRECT["DirectInboxSmsImporter (src/directInbox/)"] -.->|implements| SMS_API
```

| Layer | Package | Allowed Dependencies | Forbidden Dependencies |
| :--- | :--- | :--- | :--- |
| **Domain** | `com.paisapilot.domain` | Kotlin stdlib, `java.time` | Android SDK, Room, Compose, Coroutines UI |
| **Domain Ports** | `com.paisapilot.domain.ports` | Domain types, `kotlinx.coroutines.flow.Flow` | Room, SQLite, Android Context |
| **Application / Use Cases** | `com.paisapilot.application` | Domain, Domain Ports, `TimeProvider`, `BankSmsParser` | Android Context, Room DAOs, Compose |
| **SMS Core Parser** | `com.paisapilot.sms.core` | Domain types, Kotlin stdlib | Android SDK (`Telephony.Sms`), Room |
| **Data Adapters** | `com.paisapilot.data` | Domain Ports, Room/SQLite | Compose, ViewModels |
| **Presentation / UDF** | `com.paisapilot.ui` | Application Use Cases, Read-Model `StateFlow`s, Compose | Room DAOs directly, raw SQL |

---

## 3. Repository Contracts & `TransactionRunner` (Unit-of-Work)

### 3.1 Result-Aware `TransactionRunner` Abstraction (Prod/Test Parity)
```kotlin
interface TransactionRunner {
    /**
     * Atomically executes [block] inside a serialized write transaction.
     * Rolls back on ANY thrown exception OR returned [DomainResult.Err].
     */
    suspend fun <T> inTransactionResult(
        block: suspend () -> DomainResult<T>
    ): DomainResult<T>
}
```
- **Room/SQLite Adapter Contract:**
  - Executes `db.withTransaction { ... }` wrapped in a **process-wide write `Mutex`** (or SQLite `BEGIN IMMEDIATE`) so concurrent read-then-write checks on caps (`AllocationCapExceeded`, `NetAdjustment`, `TargetBelowPreservedFloor`) cannot race.
  - When `block()` returns `DomainResult.Err(err)`, the adapter throws a private internal `RollbackSignal(err)` **inside** `db.withTransaction` so Room rolls back **all** partial writes, catches `RollbackSignal` **outside**, and returns `DomainResult.Err(err)`.
  - **Constraint-violation mapping:** SQLite `UNIQUE` / `CHECK` / `FOREIGN KEY` exceptions from partial indexes are caught inside the data adapter and mapped directly to typed `DomainError` subtypes (`DuplicateSourceMessageId`, `DuplicateActiveEmergencyFund`, `OccurrenceDateCollision`, `DuplicateConversionOffset`, `DeletionBlockedByReferences`)—raw `SQLiteConstraintException`s never leak past the repository port.
- **JVM Test Fake Contract:** Uses an in-memory snapshot + `Mutex` with identical rollback semantics on both exceptions and `DomainResult.Err`.

### 3.2 Repository Port Interfaces (Complete Method Contract)

Every interface returns immutable domain models (never raw DB entities) and exposes reactive `Flow` streams for reads:

| Interface | Read Streams / Queries | Write Methods (invoked inside `inTransactionResult`) |
| :--- | :--- | :--- |
| **`ProfileRepository`** | `observeProfile()`, `getProfile()` | `saveProfile(profile)`, `updateFinancialZoneId(zoneId)` |
| **`AccountRepository`** | `observeAllAccounts()`, `getAccountById(id)`, `findAccountsByHint(hint)` *(active + archived)* | `insertAccount`, `updateMetadata`, `updateAccountConfirmation`, `archiveAccount` |
| **`PlanRepository`** | `observePlans(planType)`, `getSnapshotsForPlan(planType, planId)`, `getSnapshot(planType, planId, version)`, `observeOccurrences(filter)`, `getAllOccurrencesForPlan(planType, planId)` *(incl. `CANCELLED`)*, `getOccurrenceById(id)`, `hasActivePlanOrUnsettledOccurrenceForAccount(accountId)` | `insertPlanHeader`, `insertSnapshot`, `updatePlanHeader`, `updateDisplayOnlyFields`, `insertOccurrences`, `updateOccurrenceStatus`, `cancelFutureExpected` |
| **`LedgerRepository`** | `observePostedTransactions()`, `observeTransactionsByAccount(id)`, `observeTransferGroups()`, `getTransactionById(id)`, `getBySourceMessageId(source, sourceMessageId)` *(all statuses incl. `DELETED_SOFT` & cancelled transfer legs)*, `getRefundsAndReversalsFor(txId)`, `getConversionOffsetFor(purchaseId)`, `getPurchasesReferencingReversal(txId)`, `getTransferGroup(id)`, `getCorrectionGroupsFor(groupId)` | `insertTransaction`, `assignAccount`, `updateMetadata`, `softDeleteTransaction`, `upsertTransferGroup`, `cancelTransferGroup`, `insertCorrectionGroup`, `updateEmiConversionFields` |
| **`ReconciliationRepository`** | `observeConfirmedLinks()` *(bulk stream — avoids N+1)*, `observeLinksForOccurrence(id)`, `observeLinksForTransaction(id)`, `observeLinksForTransferGroup(id)` | `insertLink`, `confirmLink`, `voidLink`, `voidConfirmedLinksForTransaction`, `updateLinkAmount` |
| **`GoalRepository`** | `observeGoals()`, `observeAllocations()`, `getActiveEmergencyFundGoal()`, `getActiveAccountLinkedAllocationsForAccount(accountId)` | `insertGoal`, `updateGoalStatus`, `upsertAllocation`, `deleteAllocation` |

### 3.3 Application / Use-Case Services (Complete Catalog)

| # | Use-Case Service / Operations | Primary Domain Validators Called | Atomic Unit-of-Work |
| :---: | :--- | :--- | :--- |
| 1 | `CreateLiabilityWithScheduleUseCase` | Card EMI `MONTHLY`-only, `ONCE == 1`, anchor consistency, initial quota `0..N-1` | Tx #1 |
| 2 | `CreateNonLiabilityPlanUseCase` | Positive amount, anchor consistency, account types (+ eager `k=0` if `ONCE`) | Tx #2 |
| 3 | `AdjustLiabilityScheduleUseCase` | Exhaustive 8-row state machine, `T >= P`, `R` boundary, `sameCadenceFamily`, `authorizedNewCount` interval | Tx #3 |
| 4 | `EditLiabilityOrdinaryFieldUseCase` | `InterleavedRetainedOccurrence` over all `R`, in-place dates, `generationEnabled = false` | Tx #4 |
| 5 | `EditNonLiabilityPlanUseCase` (`EditSchedule` / `UpdateDisplayOnlyFields`) | Amount/category/anchor/account edits, overdue preservation, `OccurrenceDateCollision`; display-only skips version bump | Tx #13 |
| 6 | `MaterializeRecurringPlansUseCase` | Explicit write command for recurring `INCOME`/`EXPENSE`/`TRANSFER` over `[effectiveFromDate, horizonEnd]` (invoked on startup, plan save, or horizon change—kept outside read-only `Flow.combine`) | Idempotent batch |
| 7 | `ArchivePlanUseCase` | Liability 0-unsettled guard; non-liability cancels future `EXPECTED` (no empty snapshot) | Tx #5 |
| 8 | `TransferLifecycleUseCase` (`PostPaired` / `PairPendingTransfer` / `FlagReviewRequired` / `ResolveReviewToPaired` / `CancelPending` / `PostCorrection`) | `PAIRED` 2-leg equality, 1–2 leg `REVIEW_REQUIRED`, 7-rule `correctionGroup`, terminal `CANCELLED` | Tx #6 |
| 9 | `CardEmiConversionUseCase` (`ConvertCaseA` / `ConvertCaseB` / `Undo`) | 7-point card/currency/full-amount identity, unique offset `ADJUSTMENT`, terminal `VOIDED` | Tx #7 |
| 10 | `ReconciliationUseCase` (`Suggest` / `Confirm` / `Void` / `Skip` / `ReopenSkippedOccurrence`) | Strict XOR, compatibility matrix, currency, `effectiveAmount`/`effectiveGroupAmount` caps, `SKIPPED`/`CANCELLED` precedence | Tx #8 |
| 11 | `LedgerMutationUseCase` (`Post` / `PostReversal` / `SoftDelete` / `AssignAccountToTransaction` / `UpdateTransactionMetadata`) | `type × direction`, `NetAdjustment`, deletion guards, `occurredAt` EMI check, auto-void links | Tx #9 |
| 12 | `ImportBankSmsUseCase` | **Per-message** transactions (1 duplicate never rolls back 19 valid imports); canonical `sms-fb:` ID; matches `ACTIVE` accounts only (`ARCHIVED` → `UNASSIGNED_ACCOUNT` + warning) | Per-item Tx #9 |
| 13 | `GoalAllocationUseCase` (`Upsert` / `Release` / `CreateGoal` / `ArchiveGoal`) | Single active `EMERGENCY_FUND`, global liquid account admission cap | Tx #10 |
| 14 | `CreateAccountUseCase` & `UpdateAccountMetadataUseCase` | Account type/sign rules, `name`, `providerName`, `creditLimitPaise`, `reportedAvailableCreditPaise`, `accountHint` | Single-row Tx |
| 15 | `ArchiveAccountUseCase` | `calculatedBalance == 0`, 0 active allocations, 0 active plans, 0 unsettled occurrences | Tx #11 |
| 16 | `ConfirmAccountBalanceUseCase` | `confirmedAt >= openingBalanceCutoffAt`, paired nullability, historical drift calculation | Tx #12 |

---

## 4. Typed Domain Error & Warning Taxonomies

No raw exceptions or silent failures cross the Use-Case → ViewModel boundary. Every fallible operation returns **`DomainResult<T>`** (`Ok(value, warnings)` | `Err(error: DomainError)`).

### 4.1 `DomainError` (Blocking Failures)
| Error Group | Specific `DomainError` Subtypes | Trigger |
| :--- | :--- | :--- |
| **Lookup / Bootstrap** | `EntityNotFound`, `ProfileNotInitialized` | Missing target ID or onboarding incomplete |
| **Monetary / Math** | `InvalidAmount`, `ArithmeticOverflow`, `CurrencyMismatch`, `NegativeCashWalletBalance` | `amount <= 0`, `Math.addExact` overflow, non-INR, manual cash/wallet `< 0` |
| **Account & Archival** | `AccountArchived`, `AccountArchivalBlocked(reasons)`, `InvalidOpeningCutoff`, `ConfirmationBeforeCutoff`, `BalanceUnavailableBeforeCutoff` | Posting to archived, non-zero/dependent archival, `confirmedAt < cutoff`, `t_c < cutoff` |
| **Schedule & Quota** | `InvalidAnchor`, `InvalidEffectiveInterval`, `TargetBelowPreservedFloor`, `FrequencyChangeRequiresPositiveTarget`, `InvalidFrequencyChangeToZero`, `InvalidParameterCombination`, `SettledOnceLiabilityCannotExtend`, `OnceLiabilityMustHaveSingleInstallment`, `InterleavedRetainedOccurrence`, `OccurrenceDateCollision`, `StartDateBeforeLastOccurrence`, `QuotaOutOfInterval`, `LiabilityArchivalBlocked`, `CardEmiMustBeMonthly` | `DEF-DOM-070`, `104`, `118`, `128`, `129`, `136`, `152`, `160`, `164`, `166`, `168`, `169`, `170` |
| **Transfer & Reversal** | `InvalidTypeDirection`, `InvalidTransferGroup`, `InvalidCorrectionGroup`, `TransferReversalRequiresPairedCorrection`, `AdjustmentReversalProhibited`, `RefundReversalCapExceeded`, `DeletionBlockedByReferences`, `DuplicateSourceMessageId` | `INV-04`, `INV-14`, `INV-15`, `INV-18`, `INV-20`, `INV-22` |
| **EMI Conversion** | `EmiAccountMismatch`, `PartialEmiConversionNotSupported`, `AlreadyConvertedToEmi`, `DuplicateConversionOffset`, `InvalidEmiReference`, `InvalidEmiAmountMismatch` | `DEF-DOM-053`, `062`, `069`, `074`, `084`, `090` |
| **Reconciliation** | `InvalidReconciliationSource`, `IncompatibleReconciliationMatch`, `AllocationCapExceeded`, `AllocationSelectionRequired`, `InvalidLinkStateTransition`, `OccurrenceNotReconcilable` | `DEF-DOM-050`, `051`, `065`, `068`, `071`, `089`, `099` |
| **Goals** | `DuplicateActiveEmergencyFund`, `AllocationExceedsBalance`, `MissingExternalAttestation` | `INV-11`, `INV-21` |

### 4.2 `DomainWarning` (Non-Blocking Informational Signals)
Exposed on `FinancialSnapshot.warnings` and returned alongside `DomainResult.Ok` import/mutation results (never treated as errors):
- `ReconciliationDriftWarning(accountId, driftPaise, confirmedAt)`
- `ReserveBreachedWarning(accountId, balancePaise, allocatedPaise)`
- `NegativeCashWalletImportWarning(accountId, transactionId, newBalancePaise)`
- `TransferPendingReviewWarning(transferGroupId, status)`
- `UnassignedAccountCompletenessNotice(unassignedCount)`
- `ArchivedAccountSmsFallbackWarning(transactionId, archivedAccountId)`
- `VoidedLinksAfterEmiUndoNotice(purchaseTransactionId, voidedCount)`

---

## 5. Reactive Data Flow & Cache-Free Invalidation Strategy

```mermaid
flowchart LR
    DB["Room / SQLite Tables (Single Source of Truth)"] -->|"Invalidation tick (conflated)"| SNAP["Atomic Snapshot Read (@Transaction)"]
    TICK["dayTick / onResume (financialZoneId)"] --> ASM["DashboardStateAssembler (flowOn defaultDispatcher)"]
    SNAP --> ASM
    ASM -->|"pure Kotlin recompute"| READ["Immutable FinancialSnapshot (balances, KPIs, warnings, liability derived counts, insights)"]
    READ -->|"StateFlow (WhileSubscribed 5s)"| UI["Compose Screens"]
```

- **Zero stale caches:** Balances, `Total Liquid Cash`, `Free Spendable Cash`, `ReserveBreachedWarning`s, `Liability.remainingInstallments`/`nextDueDate`, `ForecastEngine` (6/12/24 mo), and `FinancialIntelligenceEngine` insights are always recomputed deterministically in pure Kotlin.
- **Anti-tearing guarantee:** Because separate table `Flow`s from Room's `InvalidationTracker` can momentarily emit mismatched states during multi-table writes (`transactions` + `reconciliation_links` + `planned_occurrences`), `DashboardStateAssembler` listens to invalidation ticks and reads a **single atomic `@Transaction` snapshot query** before computing `FinancialSnapshot`.
- **Off-main-thread coalescing:** Uses `.flowOn(defaultDispatcher)` and `.conflate()` so batch SMS imports (e.g., 50 messages) coalesce cleanly without running 50 redundant full-ledger recomputations on the main thread.
- **Day-rollover refresh:** A lightweight `dayTick` / `onResume` signal triggers recomputation past midnight in `userProfile.financialZoneId` without requiring a DB write.
- **No `remember(...)` key drift:** Fixes starter `DEF-003` permanently.

---

## 6. Dependency Injection, `Clock` & `financialZoneId` Contract

- **DI Choice:** Lightweight **manual `AppContainer`** (single constructor-injected dependency graph in Core v1; zero annotation-processor overhead, easy JVM test substitution). Hilt/Koin remains optional post-v1.0.
- **Time Contract:**
  ```kotlin
  interface TimeProvider {
      fun now(): Instant
      fun todayIn(zoneId: ZoneId): LocalDate
  }
  ```
  - Production uses `SystemTimeProvider(Clock.systemUTC())`; tests use `FixedTimeProvider(instant)`.
  - **`UserProfile.financialZoneId`** is captured once at onboarding and updated **only by explicit user action**—traveling across timezones never silently shifts contractual due dates or overdue statuses (`DEF-DOM-153`).

---

## 7. SMS Ingestion Pipeline Boundary (`manual` vs. `directInbox`)

```mermaid
flowchart LR
    M["manual flavor: ManualPasteInput (src/main/)"] --> PARSE["BankSmsParser (Pure Kotlin, in-memory)"]
    D["directInbox flavor: DirectInboxSmsImporter (src/directInbox/)"] --> PARSE
    PARSE --> DEDUPE["Canonical ID / (source, sourceMessageId) check"]
    DEDUPE --> MAP["AccountHint Matcher (ACTIVE accounts only; ARCHIVED -> UNASSIGNED_ACCOUNT)"]
    MAP --> SAVE["ImportBankSmsUseCase (per-message inTransactionResult)"]
```

- **Manifest & bytecode isolation:** `READ_SMS` is declared **exclusively** in `app/src/directInbox/AndroidManifest.xml` (never `src/main/`). `DirectInboxSmsImporter` lives in `app/src/directInbox/java/`; `app/src/manual/java/` provides **`NoOpDirectInboxSmsAdapter`** implementing `DirectInboxSmsPort`. Neither `READ_SMS` nor `Telephony.Sms` exists in the `manual` APK binary.
- **Manual paste support:** Available in **both** flavors inside `src/main/` with zero permissions required.
- **Privacy boundary:** Raw SMS bodies exist strictly in memory during `BankSmsParser.parse()`; **never** logged or persisted.
- **Fallback identity:** Uses canonical `"sms-fb:" + SHA-256(UTF-8(canonicalSender + "\n" + utcEpochMillis + "\n" + canonicalBody))` (`DEF-DOM-167`).

---

## 8. Architecture Decision Records (ADRs)

| ADR | Decision | Key Rejected Alternative | Primary Rationale |
| :--- | :--- | :--- | :--- |
| **`ADR-001`** | Integer paise (`Long`) + `Math.addExact` | `Double` / `BigDecimal` columns | Exact integer math, fast SQLite aggregation, overflow visibility |
| **`ADR-002`** | Pure-Kotlin `domain/` & `BankSmsParser` | Android-coupled domain classes | Millisecond JVM tests, zero emulator dependency |
| **`ADR-003`** | Never store raw SMS bodies | Encrypted raw SMS archive | Minimal privacy/security blast radius |
| **`ADR-004`** | Flavor source-set split (`manual` vs `directInbox`) | Runtime `if (BuildConfig.DIRECT)` in `src/main` | Guarantees zero `Telephony.Sms` bytecode in Play-safe `manual` APK |
| **`ADR-005`** | Deterministic Kotlin math; no LLM arithmetic | AI-computed forecasts/ratios | Eliminates hallucinated financial numbers |
| **`ADR-006`** | Promote `transfer_groups` & `transfer_correction_groups` | String `transferGroupId` only | Real FK integrity, single `transferStatus`, zero double-counted reversal legs |
| **`ADR-007`** | Append-only `schedule_version_snapshots` | Mutable plan row only | Reproducible historical occurrences, roles, categories & amounts |
| **`ADR-008`** | Manual `AppContainer` DI + `TransactionRunner` | Hilt in Core v1 | Simpler build graph **without Hilt/AGP version coupling**, trivial test fakes |
| **`ADR-009`** | Derived balances & `Liability` counts (no mutable cache) | Stored mutable `account.balancePaise` | Eliminates drift/desync bugs permanently |
| **`ADR-010`** | `DomainResult<T>` + `DomainError` + `DomainWarning` | Untyped thrown exceptions | Exhaustive UI error/warning handling, identical prod/test rollback |

---

## Step 4.2 Review Checklist (**FROZEN**)

- [x] Result-aware `TransactionRunner.inTransactionResult`, write serialization, and SQLite constraint mapping added.
- [x] Complete use-case catalog (16 entries) & missing repository port methods added.
- [x] Anti-tearing atomic snapshot read, off-main-thread coalescing, `dayTick` rollover, and explicit-only `financialZoneId` updates added.
- [x] `DomainWarning` separated from `DomainError`; 4 missing error subtypes added; Mermaid arrows fixed; `NoOpDirectInboxSmsAdapter` renamed; `ADR-008` wording fixed.
- [x] **Step 4 frozen** → proceed to **Step 5 (`12-ANDROID-PLATFORM-AND-SECURITY.md`)**.
