# Part IX — UI/UX Architecture, Navigation & Workflows (Core R&D v2.0)

**Document ID:** `05-PART-IV-UI-AND-WORKFLOWS`  
**Status:** **Superseded for v3.0 UI/UX by [13-V3-WIREFRAMES-AND-SPEC.md](13-V3-WIREFRAMES-AND-SPEC.md) (BUILD FROZEN — Wireframe Review Required).**  
**Aligned With:** `09-FINANCIAL-DOMAIN-MODEL.md` (v4.1), `11-LOGICAL-DATA-MODEL.md` (14 tables, 13 Txs), `10-SYSTEM-ARCHITECTURE.md` (16 use cases), `12-ANDROID-PLATFORM-AND-SECURITY.md` (SQLCipher, `FLAG_SECURE`, tapjacking).

---

## 1. Navigation Graph & Screen Responsibilities

Compose Navigation uses **opaque entity IDs only** as route arguments—**never** rupee amounts, account hints, or sensitive strings (`12-ANDROID-PLATFORM-AND-SECURITY.md`, Section 4). Edge-to-edge (`enableEdgeToEdge()` + `WindowInsets`) and predictive back are enabled across all destinations.

```mermaid
flowchart LR
    REC["Keystore Recovery Screen (on decryption/Keystore error)"] -.->|if error| LOCK
    LOCK["App Lock Gate (optional BiometricPrompt)"] --> ONB["Onboarding (if profile == null)"]
    ONB --> DASH["1. Dashboard & Health"]
    DASH --> ACCT["2. Accounts & Balances"]
    DASH --> PLAN["3. Plan (Income, Liabilities, Expenses, Transfers, Goals)"]
    DASH --> TXN["4. Transactions, Import & Reconciliation"]
    DASH --> FCST["5. Forecast & Settings"]
```

| Screen | Primary Use Cases Wired | Key Elements |
| :--- | :--- | :--- |
| **App Lock Gate** | `BiometricPrompt` (API 30+ `STRONG\|DEVICE_CREDENTIAL`; API 26–29 `WEAK\|DEVICE_CREDENTIAL`) | Unlocks UI only; Keystore DB key stays separate |
| **Onboarding** | `ProfileRepository.saveProfile`, `CreateAccountUseCase` | Name, `financialZoneId` (explicit once, editable only in Settings), first account & opening cutoff |
| **Dashboard & Health** | Read-only `FinancialSnapshot` `StateFlow` | `Total Liquid Cash`, `Free Spendable Cash`, `Credit-Card Debt Owed`, `Emergency Fund` progress, `DomainWarning` banner strip, insights, quick Affordability |
| **Accounts & Balances** | `CreateAccount`, `UpdateAccountMetadata`, `ConfirmAccountBalance`, `ArchiveAccount` | Calculated vs. confirmed balance, historical drift banner, credit limit vs. calculated/issuer available credit, closure/zero-balance guard |
| **Plan (5 Tabs)** | `Create/Edit/Adjust/Archive` for Income, Liabilities, Expenses, Transfers, Goals + `GoalAllocationUseCase` | Derived `remainingInstallments`/`nextDueDate` read-only; explicit `Adjust Remaining Installment Schedule`; `EXTERNAL_TRACKED` attestation checkbox; `ReserveBreachedWarning` |
| **Transactions & Import** | `LedgerMutation`, `TransferLifecycle`, `CardEmiConversion`, `Reconciliation`, `ImportBankSms` | Manual paste (`src/main/`) + optional `directInbox` scan (`DATE ASC`, progress bar); `UNASSIGNED_ACCOUNT` filter; paired transfer resolution; Case A/B EMI conversion + Undo; `AUTO_SUGGESTED` pending link review; **`AllocationSelectionRequired` picker** for partial/transfer reversals spanning multiple confirmed occurrences |
| **Forecast & Settings** | `MaterializeRecurringPlans`, Encrypted SAF Backup/Restore, `Wipe All Data` | 6/12/24-mo outlook separating **card-debt changes** from **liquid-cash outflows**; what-if calculator; App Lock / `FLAG_SECURE` toggles; explicit `financialZoneId` picker; recovery screen on Keystore failure |

---

## 2. `DomainWarning` Surface Contracts (Non-Blocking)

| `DomainWarning` | Where Surfaced | User Action Offered |
| :--- | :--- | :--- |
| `ReconciliationDriftWarning` | Accounts card & Dashboard | Post explicit `ADJUSTMENT` or review missing transactions |
| `ReserveBreachedWarning` | Accounts & Goals cards | Adjust goal allocation or review recent outflows |
| `NegativeCashWalletImportWarning` | Transactions & Account detail | Verify/correct imported transaction or opening balance |
| `TransferPendingReviewWarning` | Transactions list & Transfer detail | Pair legs, assign account, or cancel group |
| `UnassignedAccountCompletenessNotice` | Dashboard & Transactions header | Tap to filter & assign accounts |
| `ArchivedAccountSmsFallbackWarning` | Import summary & Transaction row | Reopen account or reassign to active account |
| `VoidedLinksAfterEmiUndoNotice` | Snackbar / inline after `UNDO_EMI_CONVERSION` | Manual re-match link to reconciliation screen |

---

## 3. Interaction Contracts, Destructive Guards & Accessibility

- **Formatting & Input:** `Locale("en", "IN")` with `BigDecimal.valueOf(paise, 2)` (never `Double`), typographic minus `−` (`\u2212`) for outflows, `KeyboardType.Decimal` stripped before parsing.
- **No Silent Failures:** Every `DomainError` maps to an actionable inline message (never swallowed—fixes starter `DEF-012`).

### 3.1 Core UI Failure & Empty States
| State | Expected UI Behavior |
| :--- | :--- |
| **Initial DB Load** | Centered progress indicator; do not flash Onboarding before initial snapshot emits |
| **Empty Commitments / Transactions** | Friendly empty state with direct CTA to add first plan or paste/scan bank alert |
| **`READ_SMS` Denied / Restricted** | Inline denial message + Android 13+ "Restricted settings" help + fallback to manual paste |
| **Invalid Manual Paste** | Reject silently-wrong parse with clear format hint (no DB write) |
| **Duplicate SMS Alert** | Non-error confirmation: *"This alert was already imported."* |
| **Keystore / Decryption Error** | Cold-start **Keystore Recovery Screen** (restore encrypted backup or explicit confirmed Wipe & Start Fresh — never silently delete DB) |
- **Tapjacking Protection (`T-9`):** Apply `filterTouchesWhenObscured` (or equivalent touch-obscured check) on **`Wipe All Data`**, **`Restore Backup`**, and confirmation dialogs.
- **Clipboard Hygiene (`T-6`):** Offer optional one-tap clear-clipboard after manual SMS paste parsing.
- **Accessibility Baseline:**
  - Explicit TalkBack `contentDescription` for signed currency values (e.g., `"Debit 1,500 rupees"` instead of raw `"−₹1,500"`).
  - Minimum `48dp × 48dp` touch targets on all action buttons, chips, and icon controls.
  - Severity badges never rely on color alone (always pair icon + text label: `CRITICAL`, `WARNING`, `INFO`).
  - Dynamic font scaling supported up to `200%` without clipping currency figures.
