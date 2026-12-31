# Appendices (Core R&D v2.0)

**Document ID:** `08-APPENDICES`  
**Aligned With:** Frozen `09-FINANCIAL-DOMAIN-MODEL.md` (v4.1), `11-LOGICAL-DATA-MODEL.md` (14 tables, 13 Txs), `10-SYSTEM-ARCHITECTURE.md` (16 use cases, `ADR-001`–`010`), `12-ANDROID-PLATFORM-AND-SECURITY.md` (SQLCipher, Argon2id/AAD, `T-1`–`T-10`).

---

## Appendix A: Core v2.0 Glossary & Units

| Term | Exact Core v2.0 Definition |
| :--- | :--- |
| **Paise** | Smallest INR currency unit (`100 paise = ₹1.00`), stored as signed 64-bit integer `Long`. |
| **Bps (Basis Points)** | `1 bps = 0.01%` (e.g., `1050 bps = 10.50%` annual rate on informational `Liability.annualInterestRateBps`). |
| **`openingBalanceCutoffAt`** | Exact UTC `Instant` exclusive lower bound for `Account.calculatedBalance` (`occurredAt > openingBalanceCutoffAt`). |
| **`financialZoneId`** | Persisted IANA timezone on `UserProfile` (e.g., `"Asia/Kolkata"`) — sole authority for `today`, overdue checks, and date-only inputs. |
| **`occurredAt`** | Authoritative UTC `Instant` when a financial event occurred (used for balances, historical drift, and EMI liability active check). |
| **`contractualSequence`** | Plan-wide monotonically increasing `0, 1, 2, ...` sequence for `LIABILITY` occurrences (never reused even if `CANCELLED`). |
| **`recurrenceIndex`** | Schedule-local `k >= 0` used inside the recurrence formula against a `ScheduleVersionSnapshot`'s `anchorDate`. |
| **`ScheduleVersionSnapshot`** | Strictly immutable configuration of a plan version (no mutable `effectiveEndDate`; end boundary derived). |
| **`effectiveAmount(t)`** | `t.amountPaise - sum(POSTED REVERSAL(t).amountPaise)` — governs remaining reconciliation allocation capacity. |
| **`effectiveGroupAmount(g)`** | `g.amountPaise - sum(distinct correctionGroupIds reversing g)` — each paired correction group counted **once**. |
| **`sms-fb:`** | Prefix for canonical fallback SMS ID: `"sms-fb:" + SHA-256(UTF-8(canonicalSender + "\n" + utcEpochMillis + "\n" + canonicalBody))`. |
| **AAD** | Additional Authenticated Data bound into AES-256-GCM backup envelope header (`formatVersion`, `schemaVersion`, `kdf`, `kdfParams`, `salt`, `iv`). |
| **UDF** | Unidirectional Data Flow (`StateFlow` down from `ViewModel`, intents/events up from Compose). |

---

## Appendix B: Indian Bank SMS Corpus & v2.0 Test Matrix

| # | Sample Input / Case | Expected Outcome | Type / Direction | Amount (Paise) | Notes |
| :---: | :--- | :---: | :---: | :---: | :--- |
| 1 | `Your A/c XX1234 is debited by Rs. 450.00 at SWIGGY via UPI` | Parsed | `EXPENSE` / `OUTFLOW` | `45_000` | Rail `UPI`, category `FOOD` |
| 2 | `INR 1,250.50 spent on Card ending 9876 at ZOMATO on 28-12-26` | Parsed | `EXPENSE` / `OUTFLOW` | `125_050` | Comma + decimal + card hint |
| 3 | `Rs 25000.00 credited to A/c *4321 by NEFT` | Parsed | `INCOME` / `INFLOW` | `2_500_000` | Rail `NEFT` |
| 4 | `₹999 debited from A/c XX0012 towards AIRTEL broadband` | Parsed | `EXPENSE` / `OUTFLOW` | `99_900` | `₹` without decimals, `UTILITIES` |
| 5 | `Rs. 2,000.00 withdrawn from ATM A/c XX5678` | Parsed | `EXPENSE` / `OUTFLOW` | `200_000` | Rail `ATM`, `CASH_WITHDRAWAL` |
| 6 | `Rs. 15,000.00 paid to LANDLORD towards house rent via IMPS` | Parsed | `EXPENSE` / `OUTFLOW` | `1_500_000` | Word-boundary `\brent\b` match |
| 7 | `Rs. 800.00 debited for different services at STORE` | Parsed | `EXPENSE` / `OUTFLOW` | `80_000` | Category `OTHER` *(not `RENT`! — `DEF-006`)* |
| 8 | `Rs. 300.00 refunded to your A/c XX1234 from AMAZON` | Parsed | **`REFUND` / `INFLOW`** | `30_000` | **Reduces Spending**, never inflates Income (`DEF-008`) |
| 9 | `Your OTP is 123456. Do not share it.` | **Null** | — | — | OTP rejected |
| 10 | `Rs. 100.00 available balance in A/c XX1234` | **Null** | — | — | Ambiguous balance-only rejected |
| 11 | `Get instant loan offer of Rs. 5,00,000! Zero processing fee.` | **Null** | — | — | Promo rejected |
| 12 | `Rs. 500.00 reversed to A/c XX1234` | Parsed (review) | **`REVERSAL` candidate / `INFLOW`** | `50_000` | User links `originalTransactionId` (never silently auto-linked as Income) |
| 13 | `INR 0.00 debited from A/c XX1234` | **Null** | — | — | Zero amount rejected |
| 14 | Body length `> 2,000` chars (adversarial ReDoS payload) | **Null** | — | — | Rejected **before** regex evaluation (`T-5`) |
| 15 | Sender = personal 10-digit mobile (`+919876543210`) | Flagged low confidence | — | — | Sender-ID header heuristic (`T-5`, `DEF-009`) |
| 16 | Same SMS with CRLF vs LF, NFC vs NFD, extra spaces, `+91 98765` vs `+9198765` | Identical `sms-fb:` hash | — | — | Canonical fallback identity test (`DEF-DOM-167`, `INV-15`) |
| 17 | `Sent Rs.1140.00 from XX1234 to Amazon India on 30-Dec-26. UPI ref no. 600000000002.` (`JM-KOTAKD-S`) | Parsed | `EXPENSE` / `OUTFLOW` | `114_000` | Kotak UPI `Sent` verb, bare `from XX1234` hint, `OUTFLOW` prefers `to`/`at`/`towards` over `from` |
| 18 | `Your OTP 123456 was sent for Rs. 500.00 txn on XX1234` | **Null** | — | — | OTP containing `sent` rejected before debit parsing |
| 19 | `We have sent you an instant loan offer of Rs. 2,00,000` | **Null** | — | — | Promo containing `sent` rejected before debit parsing |
| 20 | `Rs. 300.00 refunded to A/c XX1234 from AMAZON` | Parsed | `REFUND` / `INFLOW` | `30_000` | `INFLOW` prefers `from`/`by`/`at` ahead of `to`; skips `A/c XX1234` |
| 21 | `Sent Rs.450.00 from XXXX5678 to SWIGGY on 30-Dec-26.` (`JM-KOTAKD-S`) | Parsed | `EXPENSE` / `OUTFLOW` | `45_000` | Multi-`X`/multi-`*` bare account mask supported |
| 22 | Institutional `-S` / `-T` vs. promotional `-P` TRAI DLT header (`JM-KOTAKD-P`) | Normal / Low conf (`0.4`) | — | — | DLT suffix heuristic penalizes `-P` promotional headers |

---

## Appendix C: Architecture Decision Records (Legacy Table Retired)

> **Retired to Prevent ID Collisions:** The v1.0 ADR table previously stored here has been retired because its IDs (`ADR-006`–`ADR-008`) differed from Core R&D v2.0.  
> **Authoritative ADRs (`ADR-001`–`ADR-010`):** See **[10-SYSTEM-ARCHITECTURE.md — Section 8](10-SYSTEM-ARCHITECTURE.md)**.

---

## Appendix D: Core v2.0 Build Sequence (Slice 0 → v1.0)

| Slice | Deliverables | Exit Verification |
| :--- | :--- | :--- |
| **Slice 0 — Repo, Toolchain & Baseline** | Pin verified stable AGP/Gradle/Kotlin/KSP/Compose/SQLCipher (16 KB aligned) in `gradle/libs.versions.toml`; commit `gradlew`; configure KSP `room.schemaLocation`; generate clean **Core v2.0 Room `v1` `1.json`**; add R8 keep rules; add `INTERNET tools:node="remove"` & `allowBackup="false"` | Clean sync + `assembleManualDebug assembleDirectInboxDebug` + `PRAGMA foreign_keys = 1` + merged manifest checks green |
| **Slice 1 — Pure-Kotlin Domain & Use Cases** | Implement 12 entities, calculators (`calculatedBalance`, `calculatedBalanceAt`, `ForecastEngine`, `FinancialIntelligenceEngine`), validators, `DomainResult`/`DomainError`/`DomainWarning`, `TransactionRunner.inTransactionResult`, 6 repository ports, and 16 use cases with in-memory test fakes | All **54 Acceptance Criteria** & `INV-01`–`INV-26` green on JVM |
| **Slice 2 — SQLCipher Data Layer & SMS Isolation** | Implement 14 Room tables, 9 partial unique indexes, composite FK, `RollbackSignal` + write `Mutex`, SQLite constraint → `DomainError` mapping, Keystore AES-256-GCM wrapped `ByteArray` key, `BankSmsParser` (2,000-char cap, `sms-fb:` hash), `DirectInboxSmsPort` (`NoOpDirectInboxSmsAdapter` in `src/manual/`, `DirectInboxSmsImporter` in `src/directInbox/` with `DATE ASC`) | Instrumentation tests for FKs, partial uniques, rollback parity, and dex check (no `Telephony.Sms` in `manualRelease`) |
| **Slice 3 — Compose UI, Navigation & Security UX** | 5-tab navigation (opaque route IDs only), App Lock Gate (`BiometricPrompt` API-branched + enrollment check), Keystore recovery screen, `FLAG_SECURE`, Onboarding, Accounts, Plan (5 tabs + `Adjust Remaining Installment Schedule`), Transactions/Import/Reconciliation (`AllocationSelectionRequired` picker), Forecast/What-If, `DomainWarning` banners, TalkBack/48dp/200% font | Compose UI & accessibility tests green |
| **Slice 4 — Encrypted Backup, Wipe & Release QA** | Argon2id / PBKDF2-600k + AES-256-GCM + header AAD SAF backup/restore (encrypted staging DB), atomic ordered `Wipe All Data`, tapjacking guards, mid-range device benchmarks, `lintManualDebug`, release-signed build | All Part X gates green → **Tag `v1.0.0`** |

---

## Appendix E: Post-v1.0 Future Backlog (Out of Scope for Core v2.0)

Cleanly fenced off so Core v2.0 stays focused:
- **Multi-currency FX conversion** (INR-only UI & math in Core v1; `currencyCode` already stored).
- **Loan amortization / interest-accrual / early-payoff calculator** (`outstandingPaise` & `annualInterestRateBps` stay informational-only in Core v1).
- **Partial credit-card EMI conversion** (full-purchase conversion only in Core v1).
- **Irregular / custom liability repayment schedules & lender waiver workflow.**
- **Unencrypted CSV/JSON export** (behind explicit user risk prompt) & bank statement CSV/PDF import.
- **On-device merchant-to-category learning** from user-reviewed edits.
- **Optional background sync / WorkManager** (foreground-only in Core v1).
- **Optional Account Aggregator (AA) integration** & regulated cloud sync (zero `INTERNET` in Core v1).
- **Optional Hilt/Koin DI migration** (manual `AppContainer` in Core v1).
