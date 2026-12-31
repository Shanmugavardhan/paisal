# PaisaPilot — Core R&D v3.0 Wireframes, Color System & UX Specification

**Document ID:** `13-V3-WIREFRAMES-AND-SPEC`  
**Status:** **★ BUILD FROZEN — Wireframe & Decision Review Required**  
**Source:** [userchanges1.txt](../userchanges1.txt) (building on [userchanges.txt](../userchanges.txt) and Core R&D v2.0 baseline)  
**Freeze Rule:** **No application source code (`.kt`, `.xml`, Gradle, Room schema) may be modified until the user approves these wireframes and resolves Section 9 (Open Decisions).**

---

## 1. Unified Color Palette (Single App-Wide Design System)

Every screen, chart, notification, modal, and status strip must use **only** these semantic tokens — no ad-hoc hex colors anywhere in composables. Designed for low-glare **Eye-Comfort Dark Mode** with clear visual hierarchy.

| Semantic Token | Hex | Usage Across Entire App |
| :--- | :--- | :--- |
| `Background` | `#121417` | Screen canvas, scaffold background |
| `Surface` | `#181C21` | Primary cards, bottom bar, floating question modal |
| `SurfaceElevated` | `#20262D` | Nested chips, selected tabs, input fields, button groups |
| `OutlineSubtle` | `#2C343E` | Hairline dividers, card borders, inactive chart gridlines |
| `TextPrimary` | `#E6E8EC` | Headings, rupee amounts, primary labels |
| `TextSecondary` | `#9CA6B2` | Subtitles, metadata, dates, inactive nav labels |
| `AccentPrimary` | `#6CB4EE` | Active tab indicator, primary CTAs, links, neutral highlights |
| `Positive` | `#6CC89D` | Credited / inflow, Savings, Paid strips, surplus remaining |
| `DebtPrimary` | `#E6A96B` | Primary debts, upcoming due highlights |
| `DebtSecondary` | `#8EA4D2` | Secondary debts, Loan App secondary bars |
| `Warning` | `#E2B96F` | Uncategorised pending count badges, question prompts |
| `Danger` | `#E07A7A` | Overdue outlines (only after user confirms unpaid), destructive actions |

### User-Selectable Liability Strip Palette (Calendar Gantt Only)
Muted, eye-comfort hues so Year View stays legible on `#121417`:
`#6CB4EE` (Sky) · `#6CC89D` (Sage) · `#E6A96B` (Amber) · `#B39CD0` (Lavender) · `#7EC8C8` (Teal) · `#E08E9E` (Dusty Rose) · `#A3B86C` (Olive) · `#8EA4D2` (Slate Blue)

---

## 2. Universal Architecture Rules (`U1`–`U12`)

| Rule ID | Requirement | Contract / Implementation Rule |
| :--- | :--- | :--- |
| **U1** | Proper single color palette | All UI pulls exclusively from `PaisaPilotTheme` tokens in Section 1. |
| **U2** | Same balance everywhere | **One canonical balance formula** (`TotalLiquidCash` = sum of active liquid accounts' calculated balances) rendered identically on Dashboard, Accounts, and Graphs. |
| **U3** | Single DB source of truth | Every tab (`Dashboard`, `Accounts`, `Calendar`, `Graphs`, `Settings`) reads exclusively from the single encrypted SQLCipher Room database. Zero duplicate or detached stores. |
| **U4** | Real-time reactive updates | All screens observe Room `Flow<T>` → `StateFlow<UiState>`. Any categorisation, salary edit, payment, or liability change propagates instantly without manual refresh. |
| **U5** | Credited transactions also notify | Both **debited (`OUTFLOW`)** and **credited (`INFLOW`)** transactions trigger the categorisation reminder notification. *(See Section 9 Decision #2 on phrasing harmony with U6.)* |
| **U6** | No categorising in notifications | Notifications **never** show inline category buttons (`Debt` / `Savings` / `Other`). Notification copy stays calm: *"Take some time to categorise N new transactions."* |
| **U7** | In-app floating window + Pendings | Tapping the notification opens the app directly into the **Floating Question Window** for categorisation. The exact same uncategorised transactions also appear under **`Accounts → Pendings`**. |
| **U8** | Every unknown = Floating Question | One reusable **`FloatingQuestionWindow`** component handles every ambiguity in the app (categorisation, past-due EMI check, friend banking-name verification, next Primary debt pick, partial payment, etc.). |
| **U9** | Core Decision Thinking | **Never assume unpaid or misclassify silently.** Example: *Friend debt due, no payment SMS found under friend's name → state = `NEEDS_CONFIRMATION` → Floating Question asks user → resolved either by user answer OR by matching a categorised transaction.* |
| **U10** | Next Month Necessary Payments | Prominent button on **Dashboard** opens one unified **First Deductibles** planner asking for next month's essentials (Rent, Groceries, Veggies, Milk, Current/Electricity bill, etc.). Deducted from Monthly Salary. |
| **U11** | Fixed Monthly Salary in Settings | `monthlySalaryPaise` stored in DB; editable in **Settings** whenever salary increments. Instantly recalculates disposable surplus and smart debt-payoff recommendations everywhere. |
| **U12** | Necessary Payments ≠ Debts | Essential living expenses are **First Deductibles**, subtracted from Salary **before** debt/savings allocation. |

### Core Financial Equation (Single Source of Truth)
```text
TotalLiquidCash           = Σ calculatedBalance of active BANK, CASH, WALLET accounts
                            (identical on Dashboard, Accounts, and Graphs)

DisposableSurplus         = MonthlySalary − Σ NecessaryPayments (First Deductibles)

SmartDebtCapacity         = DisposableSurplus − Σ FixedEMIs due this month
                            (used to recommend flexible payments for Loan App & Loan from Friend)
```

### Core Decision Thinking State Machine (`U9`)
```mermaid
flowchart TD
    A["Expected Obligation or Unknown Transaction"] --> B{"Exact Match Found?"}
    B -- "Yes (confirmed rule / exact link)" --> C["Auto-Update State (Paid / Categorised)"]
    B -- "No / Ambiguous" --> D["Do NOT assume Unpaid or guess Category"]
    D --> E["Queue Question + Gentle Notification"]
    E --> F["Open Floating Question Window (on tap / Pendings / Calendar)"]
    F --> G["User Answers / Categorises"]
    G --> H["Single Room DB Updated → Real-Time Sync Across All 5 Tabs"]
```

---

## 3. Navigation Map (5 Tabs + Global Floating Window)

```mermaid
flowchart LR
    LOCK["App Lock Gate"] --> DASH["1. Dashboard"]
    DASH --> ACCT["2. Accounts (ONLY place with tx details)"]
    DASH --> CAL["3. Calendar (Year Gantt & Month View)"]
    DASH --> GRP["4. Graphs & Smart Advisor"]
    DASH --> SET["5. Settings (Salary, Security, Backup)"]

    NOTIF["Calm Notification: 'Take some time to categorise N transactions'"] -.->|tap opens| FQW["Floating Question Window"]
    DASH -.->|Next Month button| NMP["Next Month Payments Modal"]
    DASH -.->|unknown / debt cleared| FQW
    ACCT -.->|tap Pending txn| FQW
    CAL -.->|past-due EMI added| FQW
```

---

## 4. Floating Question Window Framework (`U7`, `U8`, `U9`)

All unknown states open a **single centered, dimmed-backdrop modal card** (with queue progress `1 of N`, `< Prev` / `Next >` when multiple, and `Answer Later` so nothing is forced or lost).

### 4.1 Question Type A — Transaction Categorisation (Debit & Credit)
```text
+--------------------------------------------+
|  Categorise Transaction           [1 of 4] |
|  ----------------------------------------  |
|  OUTFLOW   −₹1,500.00          30 Dec 2026 |
|  "UPI / RAVI KUMAR / XX1234"               |
|  ----------------------------------------  |
|  What is this transaction for?             |
|                                            |
|  [  Debt  ]  [  Savings  ]  [ Investment ] |
|  [ Living ]  [  Income   ]  [   Other    ] |
|                                            |
|  (When "Debt" tapped → Step 2 cards:)      |
|  [ EMI ]  [ Loan App ]  [ Loan from Friend]|
|                                            |
|  (When category has active items → Step 3:)|
|  [ HDFC Bike EMI      ₹2,800/mo  ● ]       |
|  [ Ravi (Friend)      ₹5,000 left ● ]      |
|                                            |
|  [x] Remember this payee for next time     |
|                                            |
|  [ Ask Later ]            [ Save & Next > ]|
+--------------------------------------------+
```
*(For `INFLOW` / Credited transactions, Step 1 highlights: `[ Debt Refund/Loan ]`, `[ Savings ]`, `[ Salary/Income ]`, `[ Other ]`.)*

### 4.2 Question Type B — Past-Due EMI Verification (`C1`)
```text
+--------------------------------------------+
|  Quick Check                      [1 of 1] |
|  ----------------------------------------  |
|  You added "Bike EMI" with a past due date |
|  (15 Dec 2026 · ₹2,800.00).                |
|                                            |
|  Did you already pay this installment?     |
|                                            |
|  [  Yes, already paid  ]                   |
|  [  Paid partially     ]                   |
|  [  Not yet — mark pending ]               |
|                                            |
|  [ Ask Later ]                             |
+--------------------------------------------+
```

### 4.3 Question Type C — Core Decision Thinking: Friend Debt Check (`U9`)
```text
+--------------------------------------------+
|  Did you pay Ravi?                         |
|  ----------------------------------------  |
|  No payment was found under "RAVI KUMAR"   |
|  this month for your ₹5,000 friend loan.   |
|                                            |
|  [  I already paid (link a transaction) ]  |
|  [  I paid in cash / outside bank       ]  |
|  [  Not paid yet                        ]  |
|                                            |
|  [ Ask Later ]                             |
+--------------------------------------------+
```

### 4.4 Question Type D — Friend Contact ↔ Banking Name Verification (`A5`)
```text
+--------------------------------------------+
|  Confirm Banking Name                      |
|  ----------------------------------------  |
|  Selected contact:  "Ravi K (College)"     |
|                                            |
|  Is this the exact name that appears in    |
|  your bank / UPI SMS alerts?               |
|                                            |
|  [  Yes, same name  ]                      |
|  [  No, enter banking/UPI name  ]          |
|     +----------------------------------+   |
|     | RAVI KUMAR / ravikumar@okhdfc    |   |
|     +----------------------------------+   |
|                                            |
|  [ Cancel ]                   [ Confirm ]  |
+--------------------------------------------+
```

### 4.5 Question Type E — Next Primary Debt Picker (Dashboard only)
```text
+--------------------------------------------+
|  Primary Debt Cleared!                     |
|  ----------------------------------------  |
|  Pick which Secondary debt should become   |
|  Primary now:                              |
|                                            |
|  [  Slice Loan App       ₹8,500 left  ]    |
|  [  Ravi (Friend)        ₹5,000 left  ]    |
|                                            |
|  [ Decide Later ]                          |
+--------------------------------------------+
```

### 4.6 Question Type F — Partial Payment Clarification
```text
+--------------------------------------------+
|  Partial Payment Detected                  |
|  ----------------------------------------  |
|  Linked ₹1,500 to Bike EMI (₹2,800 due).   |
|  Remaining ₹1,300 will stay overdue for    |
|  this installment.                         |
|                                            |
|  (For Loan App / Friend Loan: deducts      |
|   ₹1,500 directly from total remaining.)   |
|                                            |
|  [ Cancel ]                   [ Confirm ]  |
+--------------------------------------------+
```

---

## 5. Screen-by-Screen Wireframes

### 5.1 Dashboard (Strictly Minimal — `D1` + `U10`)
ONLY: **Balance**, **Primary Debts**, **Secondary Debts**, **Two Graphs**, **Calendar** (+ **Next Month Payments** button).  
**NO** transaction list or transaction details here.

```text
+--------------------------------------------+
|  PaisaPilot                         (🔔 3) |
|                                            |
|  +--------------------------------------+  |
|  |  BALANCE  (same across entire app)   |  |
|  |  ₹ 42,500.00                         |  |
|  |  [ Next Month Payments → ]           |  |
|  +--------------------------------------+  |
|                                            |
|  PRIMARY DEBTS                             |
|  +--------------------------------------+  |
|  | ● Bike EMI                ₹16,800    |  |
|  |   6 mo left · Due 15 Jan             |  |
|  | ● HDFC Loan App            ₹8,500    |  |
|  |   Smart pay: ₹3,000/mo               |  |
|  +--------------------------------------+  |
|                                            |
|  SECONDARY DEBTS                           |
|  +--------------------------------------+  |
|  | ○ Ravi (Friend)            ₹5,000    |  |
|  |   Smart pay: ₹2,000/mo               |  |
|  +--------------------------------------+  |
|                                            |
|  OVERVIEW GRAPHS  (tap to expand)          |
|  +------------------+  +----------------+  |
|  | Debt Payoff 12m  |  | Monthly Split  |  |
|  | \___             |  | ██ ░░ ██       |  |
|  |     \___         |  | Nec Em Sav     |  |
|  +------------------+  +----------------+  |
|                                            |
|  CALENDAR PREVIEW  (tap for Year View)     |
|  +--------------------------------------+  |
|  | Dec  [████] [░░] [████]              |  |
|  | 2 due · 1 question waiting           |  |
|  +--------------------------------------+  |
|                                            |
|  [🏠Dash] [🏦Accts] [📅Cal] [📊Grp] [⚙Set] |
+--------------------------------------------+
```
*(Tapping `🔔 3` opens the Floating Question Window queue directly.)*

### 5.2 Next Month Necessary Payments Planner (`U10`, `U11`, `U12`)
Triggered by **`[ Next Month Payments → ]`** on Dashboard. These are **First Deductibles** — NOT debts.

```text
+--------------------------------------------+
|  ← Next Month Payments (Jan 2027)          |
|                                            |
|  Monthly Salary (Principal)    ₹45,000.00  |
|  First Deductibles             −₹16,800.00 |
|  ----------------------------------------  |
|  Remaining After Necessities   ₹28,200.00  |
|                                            |
|  All essential payments in one place:      |
|  +--------------------------------------+  |
|  | [✓] Rent                   ₹10,000   |  |
|  | [✓] Groceries               ₹3,500   |  |
|  | [✓] Vegetables & Fruits     ₹1,200   |  |
|  | [✓] Milk                      ₹900   |  |
|  | [✓] Current / Electricity   ₹1,200   |  |
|  | [ ] + Add custom item...             |  |
|  +--------------------------------------+  |
|                                            |
|  Smart Note: After ₹2,800 fixed EMIs,      |
|  you have ₹25,400 available for Loan Apps, |
|  Friend Loans & Savings.                   |
|                                            |
|  [ Save Jan 2027 Plan ]                    |
+--------------------------------------------+
```

### 5.3 Accounts Section (`A1` — ONLY Place With Transaction Details)
Both **uncategorised past-30-day SMS imports** AND **categorised transactions** live exclusively here.

```text
+--------------------------------------------+
|  Accounts                                  |
|  +--------------------------------------+  |
|  |  BALANCE  (exact same as Dashboard)  |  |
|  |  ₹ 42,500.00                         |  |
|  +--------------------------------------+  |
|                                            |
|  [ Kotak ··1234  ₹38,000 ]  [ Cash ₹4,500 ]|
|                                            |
|  +------------------+  +----------------+  |
|  | Pendings (4) ●   |  | Categorised(18)|  |
|  +------------------+  +----------------+  |
|  (Uncategorised txns — tap to open         |
|   Floating Question Window)                |
|                                            |
|  +--------------------------------------+  |
|  | −₹1,190.00   PAYEE_NAME R   30 Dec   |  |
|  | Kotak ··1234 · UPI       [Tap to ask]|  |
|  +--------------------------------------+  |
|  | +₹500.00     FRIEND REFUND  29 Dec   |  |
|  | Kotak ··1234 · CREDIT    [Tap to ask]|  |
|  +--------------------------------------+  |
|  | −₹1,140.00   Amazon India   30 Dec   |  |
|  | Kotak ··1234 · UPI       [Tap to ask]|  |
|  +--------------------------------------+  |
|                                            |
|  [↻ Scan Past 30 Days SMS]  [+ Add Manual] |
|                                            |
|  [🏠Dash] [🏦Accts] [📅Cal] [📊Grp] [⚙Set] |
+--------------------------------------------+
```
- **Invariant (`A1`):** Immediately after scanning past 30 days of SMS, **every** uncategorised transaction automatically populates **`Pendings (N)`**.
- **Invariant (`A1`):** No other screen (Dashboard, Calendar, Graphs, Settings) displays transaction merchant names, raw bodies, or line-item transaction lists.

### 5.4 Add Liability Flow — 3 Exact Debt Categories (`A2`–`A5`)
No other debt categories are shown.

```text
Step 1: Choose Debt Category (ONLY 3)
+--------------------------------------------+
|  Add Debt                         Step 1/4 |
|  ----------------------------------------  |
|  [  EMI                              ]     |
|     Fixed monthly installment (may be paid |
|     to a person — tracked via categorise)  |
|                                            |
|  [  Loan App                         ]     |
|     One-time OR variable installments with |
|     smart monthly payoff suggestion        |
|                                            |
|  [  Loan from Friend                 ]     |
|     Pick contact → verify banking name →   |
|     track automatically + smart payoff     |
+--------------------------------------------+
```
- **If `EMI`:** Amount, Tenure (months), Start Date / Due Day, Primary/Secondary, Strip Color. If `startDate` or first due date is in the past → **immediately triggers Question Type B** (`C1`: *"Did you already pay?"*).
- **If `Loan App`:** Total Remaining, Payoff Mode toggle (**`One-time payment`** vs **`Flexible installments`**), Target End (optional), Primary/Secondary, Strip Color. Shows live **Smart Payoff Suggestion** based on `SmartDebtCapacity`.
- **If `Loan from Friend`:** Launches **Contact Picker** → opens **Question Type D** (confirm/enter exact banking/UPI name) → Total Borrowed, Primary/Secondary, Strip Color → tracks any categorised/uncategorised txn matching that friend's banking name + shows **Smart Payoff Suggestion**.

### 5.5 Calendar Section (`C1`)
Year View Gantt stays the visual truth check. Status strips follow: `Solid = Pending`, `Faded = Paid`, `Red Outline = Overdue (only after user confirmation — never auto-assumed for past-due additions)`.

```text
+--------------------------------------------+
|  Calendar       [ Year ]  [ Month ]  [ + ] |
|                                            |
|  2027   J  F  M  A  M  J  J  A  S  O  N  D |
|  ----------------------------------------  |
|  Bike   ▓▓ ▓▓ ▓▓ ▓▓ ▓▓ ▓▓                  |  (EMI · Sky)
|  LoanAp ██ ██ ██                            |  (Loan App · Amber)
|  Ravi   ░░ ░░ ██ ██                         |  (Friend · Sage)
|                                            |
|  Legend: ▓▓ Paid  ██ Pending  [!] Question |
|                                            |
|  Tap any month for Day Grid / Summary.     |
|  (No raw transaction details shown here.)  |
|                                            |
|  [🏠Dash] [🏦Accts] [📅Cal] [📊Grp] [⚙Set] |
+--------------------------------------------+
```

### 5.6 Graphs & Smart Payoff Section
```text
+--------------------------------------------+
|  Graphs                                    |
|  +--------------------------------------+  |
|  |  BALANCE  (exact same as Dashboard)  |  |
|  |  ₹ 42,500.00                         |  |
|  +--------------------------------------+  |
|                                            |
|  1. Debt Payoff Timeline (12 months)       |
|  2. Monthly Cash Allocation                |
|     (Salary → First Deductibles → EMIs →   |
|      Loan Apps/Friends → Savings)          |
|  3. Savings + Investments Growth (6 mo)    |
|  4. Smart Payoff Advisor (offline engine)  |
|     [ Slider: Extra monthly payment ]      |
|                                            |
|  [🏠Dash] [🏦Accts] [📅Cal] [📊Grp] [⚙Set] |
+--------------------------------------------+
```

### 5.7 Settings (`U11` + Security)
```text
+--------------------------------------------+
|  Settings                                  |
|                                            |
|  INCOME                                    |
|  Monthly Salary (Principal)    ₹45,000.00  |
|  [ Edit Salary / Increment ]               |
|                                            |
|  SECURITY                                  |
|  App Lock (Biometric)         [ ON ]       |
|  Lock Timeout       [Imm] [30s] [60s]      |
|  [ Lock Now ]                              |
|  Hide in Recents (FLAG_SECURE)[ ON ]       |
|                                            |
|  CATEGORIES & ONBOARDING                   |
|  [ Manage Categories & Sub-Categories ]    |
|  [ Replay Screen Intros ]                  |
|                                            |
|  BACKUP & DATA                             |
|  [ Export Encrypted Backup (SAF) ]         |
|  [ Restore Encrypted Backup ]              |
|  [ Wipe All Data ]                         |
+--------------------------------------------+
```

---

## 6. Notification Specification (`U5`, `U6`, `U7`)

- **Trigger:** When 1 or more **debit OR credit** transactions are imported/detected without a confirmed category.
- **Title:** `PaisaPilot`
- **Body:** *"Take some time to categorise 4 transactions."* (never shows rupee amount, merchant name, or account hint on lock screen — preserves privacy `T-1`/`T-2`.)
- **Actions:** **NONE** (zero inline categorisation buttons).
- **On Tap:** Opens `MainActivity` with deep-link intent `ACTION_OPEN_CATEGORISE_QUEUE` → immediately displays **Floating Question Window (Type A)** for the queued items.

---

## 7. Data Model Additions Needed (Draft — Frozen Until Approved)

*No Room schema file is touched until approved.* High-level additions planned on top of Room `v2`:
- `user_settings` (or columns on profile): `monthlySalaryPaise: Long` (`U11`).
- `necessary_payments`: `id`, `name`, `amountPaise`, `isActive`, `monthKey` (nullable for recurring default template) (`U10`, `U12`).
- `liability_display_meta` updates:
  - `debtKind`: strict enum `EMI | LOAN_APP | LOAN_FROM_FRIEND` (`A2`).
  - `payoffMode`: `FIXED_INSTALLMENTS | ONE_TIME | VARIABLE_INSTALLMENTS` (`A4`).
  - `friendContactName`, `friendBankingName`, `friendNameConfirmed: Boolean` (`A5`).
- `pending_questions` table (or derived queue view): persists every unanswered `FloatingQuestionWindow` item (`TRANSACTION_CATEGORISE`, `PAST_DUE_EMI_CHECK`, `FRIEND_DEBT_CHECK`, `FRIEND_NAME_CONFIRM`, `NEXT_PRIMARY_DEBT`) so `U8`/`U9` survive app restarts cleanly.

---

## 8. Delta Against Existing v2.0 Code (Build Is Frozen)

| Area | Current v2.0 (`dce69d9`) | Target v3.0 (After Approval) |
| :--- | :--- | :--- |
| Notifications | Inline 2-step buttons (`Debt/Savings/Other`) | **Calm notification only; tap opens in-app Floating Question Window** |
| Debts | 6+ generic sub-categories | **Exactly 3 categories (`EMI`, `Loan App`, `Loan from Friend`)** |
| SMS 30-day scan | Loaded, but user reports not auto-appearing in `Accounts → Pendings` | **Guaranteed auto-population into `Accounts → Pendings` + reactive Flow** |
| Transaction visibility | Shown in multiple places | **ONLY inside `Accounts`** |
| Dashboard | Included extra banners / widgets | **Strictly Balance + Primary Debts + Secondary Debts + 2 Graphs + Calendar + Next Month Payments button** |
| Necessary Payments & Salary | Missing | **Monthly Salary in Settings + Next Month First Deductibles planner** |
| Past-due EMI on creation | Treated as overdue | **Always triggers Floating Question Window first** |
| Unknown states | Scattered dialogs / assumptions | **Single `FloatingQuestionWindow` + Core Decision Thinking (`U9`)** |

---

## 9. Open Decisions to Confirm Before Unfreezing the Build

Please reply with your choice on these **5 quick decisions** before any code is changed:

1. **Gemini AI vs. Zero-`INTERNET` Offline Rule (`A4`):**  
   - *(Recommended)* **Option A:** Pure offline deterministic smart payoff math in Kotlin (keeps zero-`INTERNET` security guarantee 100% intact).  
   - **Option B:** On-device Gemini Nano / AICore if supported on `SM-S731B` (still offline).  
   - **Option C:** Opt-in cloud Gemini API (breaks offline-only guarantee — requires formal ADR).
2. **Notification Copy (`U5` vs `U6`):**  
   `U5` says credited amounts are also asked, while `U6` says *no categorising in notifications*. Confirm: **calm notification for BOTH debits and credits (*"Take some time to categorise N transactions."*), tapping opens the Floating Question Window inside the app.**
3. **Friend Contact Access (`A5`):**  
   - *(Recommended)* Use Android's **system Contact Picker** (`ACTION_PICK`) — **zero `READ_CONTACTS` permission required**, better privacy.
4. **Dashboard "Next Month Payments" Button (`D1` + `U10`):**  
   Confirm the exact compact placement inside the **Balance** card (shown in wireframe 5.1) keeps the Dashboard minimal enough.
5. **Default Two Graphs on Dashboard:**  
   Confirm: **Debt Payoff Timeline (12m)** + **Monthly Allocation Split (First Deductibles / EMIs / Savings)**?

