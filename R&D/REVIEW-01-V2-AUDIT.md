# PaisaPilot Core R&D v2.0 — Step 1 & 2 Audit Report

**Purpose:** Controlled gap audit of the existing R&D v1.0 handbook (`00-INDEX.md` – `08-APPENDICES.md`) against the proposed **12-Part Core R&D v2.0** architecture structure.  
**Scope:** Steps 1 & 2 of the controlled review process. **No existing handbook files or app source code have been modified.**

---

## 1. Coverage Audit: v1.0 Handbook vs. Proposed v2.0 Structure

| v2.0 Part | Required Topics | Current v1.0 Coverage | Status | Key Gaps |
| :--- | :--- | :--- | :---: | :--- |
| **Part I — Product Definition** | Product thesis, users, problems, use cases, non-goals, boundaries, **success criteria** | Partial (`02-PART-I`, Ch 1) | **Partial** | Missing target user personas, core problem statements, concrete user use-case catalog, and measurable product **success criteria / KPIs**. |
| **Part II — Financial Domain Research** | Terminology, **accounts, assets**, liabilities, cash flow, **actual vs. planned transactions, transfers**, debt, savings, **reconciliation** | Weak (scattered in `02-PART-I` Ch 2 & Appendix A/E) | **Missing Core** | **Critical gap.** Current model has no `Account` entity (only a single flat `openingBalancePaise`), no `Asset` concept, no formal distinction/link between **actual vs. planned** transactions, no **transfer** handling (own-account moves inflate income/spend), and no **reconciliation** workflow (only deferred to Appendix E). |
| **Part III — Financial Mathematics** | Balance calculations, projections, recurrence, debt ratios, **liquidity**, emergency funds, affordability, **uncertainty & incomplete-data handling** | Partial (`02-PART-I` Ch 2, `04-PART-III` Ch 6 & 8) | **Partial** | Missing formal **liquidity** definition (liquid cash vs. restricted reserves vs. credit limits), formal **uncertainty bounds** (confidence intervals / best-worst case when data is incomplete), interest/amortization math for `annualInterestRateBps`, and formal weekly/monthly pro-rating rules. |
| **Part IV — Functional Requirements** | **User journeys**, features, inputs, outputs, CRUD, validation, edge cases, **acceptance criteria** | Partial (`05-PART-IV` Ch 9–10) | **Partial** | No formal end-to-end **user journeys** (IDs like `UJ-01`), no Given/When/Then **acceptance criteria** per feature, and no input/output contracts for each workflow (e.g., how deleting or editing a recurring item affects historical vs. future months). |
| **Part V — System Architecture** | Domain boundaries, layers, **repository contracts**, state management, **DI strategy**, data flow, **error handling** | Partial (`03-PART-II` Ch 3) | **Partial** | Mentions `FinancialRepository` and `ViewModel`, but defines **no Kotlin interface contracts**, **no DI strategy** (manual `AppContainer` vs. Hilt vs. Koin), and **no typed error-handling model** (e.g., `Result`/sealed errors for DB, parser, permission, overflow). |
| **Part VI — Data Architecture** | **Conceptual model**, logical entities, relationships, constraints, persistence strategy, **migration policy & data lifecycle** | Partial (`03-PART-II` Ch 4) | **Partial** | Mirrors starter Room tables directly instead of deriving them from a conceptual financial domain model. No **foreign keys/relationships**, no **soft-delete vs. hard-delete policy**, no **retention/archival policy**, and no **audit trail** for balance changes. |
| **Part VII — Android Platform Architecture** | Android versions, permissions, SMS ingestion, **background execution**, app lifecycle, **build distribution & compatibility** | Partial (`03-PART-II` Ch 5.1–5.2) | **Partial** | Missing `minSdk 26` → `targetSdk` API compatibility matrix (e.g., `java.time` on API 26, edge-to-edge on API 35+, predictive back), **background execution policy** (no `WorkManager` vs. manual foreground scan), OEM battery/SMS quirks, and **signing/release/distribution** strategy. |
| **Part VIII — Privacy and Security** | Threat model, local storage, **encryption decisions**, backup, **export, deletion**, sensitive-data handling, **recovery** | Weak (`03-PART-II` Ch 5.3–5.4) | **Thin** | Encryption (SQLCipher vs. Keystore vs. plain Room) is deferred to Phase 4 without an actual risk decision for real user data. Missing **data deletion / "wipe all data"** flow, **encrypted export/import format spec**, **recovery plan** (forgotten lock/corrupt DB), and sensitive-log redaction rules. |
| **Part IX — UI/UX Architecture** | Navigation, screen responsibilities, **information hierarchy**, **interaction contracts**, **accessibility**, failure states | Partial (`05-PART-IV` Ch 9–10) | **Partial** | Missing **accessibility** requirements (TalkBack labels for `−`/`+` currency, font scaling, contrast ratios for severity colors, touch targets ≥ 48dp), concrete **interaction contracts** (confirmations, undo delete), and visual hierarchy rules. |
| **Part X — Quality Engineering** | Unit, integration, migration, UI, **security, performance, acceptance testing** | Partial (`06-PART-V` Ch 11) | **Partial** | Missing **security testing** (verifying zero network/backup/raw-SMS leakage in merged APK manifests & DB inspection), explicit **acceptance test mapping** to Part IV, and **device compatibility matrix**. |
| **Part XI — Architecture Decisions and Trade-offs** | ADRs, **rejected alternatives**, **unresolved questions** & rationale | Thin (`08-APPENDICES` Appendix C) | **Thin** | ADRs are 1-line table rows. Missing **Context, Options Considered, Rejected Alternatives, Consequences, and Unresolved Questions** per decision. |
| **Part XII — R&D Exit Gate** | **Traceability**, **review evidence**, **unresolved-risk thresholds**, formal approval | Partial (`07-RND-FINISH-GATE.md`) | **Premature** | Checklist marks many items `[x]` even though core financial domain questions (accounts, transfers, actual vs. planned, reconciliation) and security/encryption decisions are **not yet resolved**. |

---

## 2. Contradictions & Inconsistencies Found

| # | Contradiction | Where It Appears | Impact |
| :---: | :--- | :--- | :--- |
| **C-1** | **Premature "R&D Complete" Status vs. Unresolved Core Design** | `00-INDEX.md` says *"R&D Complete through Phase 3"*, and `07-RND-FINISH-GATE.md` checks off Domain & Architecture gates `[x]`, while `03-PART-II` defers encryption/app-lock and `08-APPENDICES` defers reconciliation/transfers to Phase 4/5. | Starting implementation now risks schema rework as soon as accounts, transfers, or reconciliation are needed. |
| **C-2** | **Single Flat Balance vs. Multi-Account Reality** | `FinancialProfile.openingBalancePaise` models one single cash bucket, **yet** `BankTransaction` stores `accountHint` (last 2–6 digits of multiple accounts/cards) and `Liability` has `CREDIT_CARD`. | Cannot correctly reconcile bank balances, distinguish credit-card spend from bank-account cash, or prevent double-counting own-account transfers. |
| **C-3** | **Liability Interest Rate Stored but Never Modeled** | `Liability` stores `outstandingPaise` and `annualInterestRateBps`, **yet** `ForecastEngine` ignores both and only multiplies `installmentPaise × remainingInstallments`. | Unclear whether those fields are informational only, for future amortization/payoff prioritization, or dead schema. |
| **C-4** | **`EMERGENCY_FUND_GAP` & `GOAL_PROGRESS` Are Double-Conceptualized** | `FinancialProfile` has `emergencyFundTargetPaise` & `emergencyFundCurrentPaise`, **while** `FinancialGoal` is a separate table with its own `targetPaise`/`currentPaise`. | A user can create an "Emergency Fund" row inside `FinancialGoal` *and* enter it in `FinancialProfile`, causing conflicting gaps and duplicate UI truth. |
| **C-5** | **Credit Transactions vs. Income & Refunds** | `BankSmsParser` classifies **all** `CREDIT` alerts as `TransactionCategory.INCOME` (including `"refund"` and `"reversed"`), **while** `02-PART-I` says financial math must be deterministic and honest. | Refunds and self-transfers inflate perceived income and distort spending comparisons unless separated. |
| **C-6** | **Reconciliation Gap: Actual Transactions Never Update Forecast** | `ForecastEngine` relies strictly on `openingBalancePaise` + `asOfEpochDay` + manual recurring lists; `BankTransaction` rows are **only** read by `FinancialIntelligenceEngine` for 30/30 debit comparison. | Users who import 50 actual bank transactions still see a static forecast anchored to a stale manual opening balance. |
| **C-7** | **`manual` vs. `directInbox` Flavor Detection & `BuildConfig` Tension** | `MainActivity.kt` checks `packageName.endsWith(".direct")`, while `03-PART-II` recommends `BuildConfig.DIRECT_SMS_ENABLED`, **without** deciding whether the `manual` flavor even ships `SmsInboxImporter.kt` in compiled bytecode. | Security/Play reviewers prefer zero `Telephony.Sms` query code inside the `manual` APK binary (flavor-specific source set, not just runtime `if` checks). |
| **C-8** | **Overflow & Precision Contradiction** | `02-PART-I` Rule M-1 forbids floating-point arithmetic, **yet** `MainActivity.kt` uses `paise / 100.0` (`Double`) for formatting and `06-PART-V` labels it only P3 (`DEF-013`). | Minor inconsistency in engineering standards; should be unified across all parts. |

---

## 3. Unverified Assumptions Register

These assumptions are currently treated as facts in v1.0 / starter code, **but have not been verified**:

| ID | Unverified Assumption | Risk if False | Verification Needed |
| :---: | :--- | :--- | :--- |
| **A-1** | **Toolchain versions** (`AGP 9.4.0`, `Gradle 9.6.0`, `Kotlin 2.4.10`, `KSP 2.4.10-2.0.2`, `Compose BOM 2026.09.00`, `compileSdk 37`) actually exist and build cleanly together. | Build completely blocked on Day 1. | Verify in local Android Studio / SDK Manager / Maven metadata and lock to verified stable versions. |
| **A-2** | **Single `openingBalancePaise` is enough** for a user's mental model of "available cash". | Users with 2 bank accounts + 1 wallet + 1 credit card get wrong affordability answers and double-count transfers. | Resolve in **Step 3 (Financial Domain Model)**. |
| **A-3** | **All Indian bank debit/credit alerts match the simple keyword & first-amount regex** in `BankSmsParser`. | High false-negative or wrong-amount parse rates (e.g., balance-first alerts, UPI collect requests, card pre-auth holds, failed/declined messages). | Test against an expanded anonymized real-world corpus across HDFC, ICICI, SBI, Axis, Kotak, PhonePe/GPay alerts. |
| **A-4** | **30/30 day spending spike threshold (`> 25%`) and DTI threshold (`>= 40%`)** are meaningful without user-configurable baselines or minimum transaction counts. | Noisy false warnings when a single annual insurance bill hits or when only 2 transactions are imported. | Define minimum sample-size & outlier rules in **Part III (Financial Mathematics)**. |
| **A-5** | **Unencrypted local Room DB is acceptable** for Phases 1–3 personal finance data as long as `allowBackup="false"`. | Rooted devices, ADB backups (on older OEMs), or stolen unlocked phones expose financial history. | Decide explicitly in **Step 5 (Privacy & Security)** whether SQLCipher is MVP-mandatory or post-v0.3.0. |
| **A-6** | **Manual SMS paste SHA-256 + `epochDay` is sufficient deduplication.** | Two real identical transactions on the same day silently drop the second; minor whitespace/copy edits bypass dedupe. | Define canonical dedupe key & user-facing conflict resolution in **Part VI (Data Architecture)**. |
| **A-7** | **`SmsInboxImporter` foreground coroutine scan of 90 days** won't hit ANR, memory, or transaction bottlenecks on inboxes with thousands of messages. | UI stall or crash on power-user phones. | Benchmark / specify chunked batch import & cancellation semantics in **Part VII**. |
| **A-8** | **Zero `READ_SMS` in `manual` flavor guarantees Play Store compliance** even if `Telephony.Sms` code sits in `src/main`. | Static review flags unused SMS APIs in the `manual` APK. | Move `SmsInboxImporter` into `app/src/directInbox/java/` behind an interface with a no-op stub in `app/src/manual/java/`. |

---

## 4. Recommended Next Action — Proceed to Step 3

Per your controlled review sequence:
- **Completed:** Step 1 (Audit existing handbook vs. v2.0 12-part structure) & Step 2 (Missing requirements, contradictions `C-1`–`C-8`, unverified assumptions `A-1`–`A-8`).
- **Next (Step 3):** **Resolve the Financial Domain Model first** before touching System Architecture, Data Model, or rewriting the handbook.

### 5 Key Domain Decisions Needed from You to Lock Step 3
1. **Accounts:** Stay single-balance (`openingBalancePaise`) for Core v1, **or** introduce a first-class `Account` entity (`BANK`, `CASH`, `WALLET`, `CREDIT_CARD`) so transfers, credit cards, and per-account reconciliation work cleanly?
2. **Emergency Fund:** Keep it as fields on `FinancialProfile`, **or** unify it as a flagged `FinancialGoal` (`isEmergencyFund = true`) to eliminate contradiction `C-4`?
3. **Actual vs. Planned:** Keep `BankTransaction` strictly observational (analytics only) in v1, **or** add an optional `linkedEntityType / linkedEntityId` + `balanceSnapshot` so actuals can reconcile against planned items and update cash balances?
4. **Transfers & Refunds:** Add explicit `TransactionDirection.TRANSFER` / `TransactionCategory.REFUND` in the domain model now so they never distort income or spending KPIs?
5. **Liability `outstandingPaise` / `annualInterestRateBps`:** Explicitly mark as informational-only for v1 (no amortization engine), **or** require payoff/interest math in Part III?

Once you answer (or confirm defaults for) those 5 decisions, we can write **Step 3: Approved Financial Domain Model**, then Step 4 (Architecture & Data Model), Step 5 (Android & Security), and rewrite the full 12-part Core R&D v2.0 handbook cleanly.

