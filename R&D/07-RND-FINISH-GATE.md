# ★ R&D Finish Point — Freeze Gate & Go/No-Go Sign-Off

> **DESIRED FINISH POINT OF R&D (v1.0 — Cumulative Phases 1, 2 & 3)**  
> This document defines the **exact stop line** for Research & Development. Once every gate below is checked **PASS**, R&D for Phases 1–3 is **frozen**. From that point onward, the team transitions strictly to **Build → Test → Ship** following Appendix D without revisiting architecture, schema, or financial math mid-sprint.

---

## 1. What "R&D Done" Means

R&D is finished **not** when ideas stop arriving, but when:
1. **Zero ambiguity remains** in financial math, database schemas, migrations, or build flavors.
2. **Every known bug in the Phase 1–3 starter ZIPs** is logged, triaged, and assigned a concrete fix (`DEF-001` through `DEF-014`).
3. **All external compliance/policy constraints** (`READ_SMS`, Play policy, `allowBackup="false"`, zero `INTERNET`) are locked.
4. **The complete test matrix** (unit, parser corpus, migration, Compose UI, smoke) is specified so QA can start immediately alongside coding.
5. **Phase 4+ ideas are cleanly fenced off** in Appendix E so they do not creep into the Phase 1–3 build.

---

## 2. Mandatory Exit Criteria Checklist (Go / No-Go Gate)

Mark each item `[x]` during the final R&D sign-off review before starting production coding:

### A. Domain & Financial Modeling Gate
- [x] Integer paise (`Long`) arithmetic & `BigDecimal` parsing invariants documented (Ch 2.1).
- [x] Zero double-counting rule between `Liability` and `RecurringExpense` locked (Ch 2.3).
- [x] `FinancialGoal` excluded from cash-flow spending; emergency fund tracked separately (Ch 2.4).
- [x] `asOfEpochDay` month-0 window and anchor-day clamping rules specified (Ch 6.2).
- [x] `HealthSnapshot` KPI formulas, insight severities, affordability, and what-if math frozen (Ch 8).

### B. Architecture & Schema Gate
- [x] Target UDF architecture (`UI → ViewModel → Repository → Domain / Room`) defined (Ch 3).
- [x] Pure-Kotlin isolation guaranteed for `domain/` and `BankSmsParser` (Ch 3.3).
- [x] Room schema v1 → v2 → v3 entity catalog, converters, indexes, and migration SQL frozen (Ch 4).
- [x] `manual` vs. `directInbox` build flavor boundary & `READ_SMS` policy locked (Ch 5.1).
- [ ] **Pre-Build Action:** Confirm target Android Studio / AGP / Kotlin / KSP / SDK versions and commit `gradlew` (`DEF-002`).
- [ ] **Pre-Build Action:** Add KSP `room.schemaLocation` and generate/commit `1.json`–`3.json` schemas (`DEF-001`).

### C. UI & Workflow Completeness Gate
- [x] 5-destination navigation graph replaces single-file starter `MainActivity.kt` (Ch 9.1).
- [x] Full CRUD contracts & validation rules defined for all 6 entities (Ch 9.2).
- [x] Empty, loading, permission-denied, duplicate, and invalid-input states specified (Ch 10.1).

### D. Quality, Audit & Testability Gate
- [x] All 14 defects/gaps in the Phase 1–3 starter ZIPs cataloged with exact fixes (`DEF-001` – `DEF-014`, Ch 12).
- [x] Testing pyramid, migration test plan, and CLI verification commands frozen (Ch 11).
- [x] Indian bank SMS test corpus defined (Appendix B).

---

## 3. Freeze Rule: How to Handle Post-Freeze Changes

Once you sign off this gate:

| Change Type | Allowed During Build? | Required Action |
| :--- | :---: | :--- |
| Fixing `DEF-001` – `DEF-014` | **Yes** | Execute in Appendix D slice order |
| Adding new bank SMS regex patterns from test corpus | **Yes** | Must add failing test case in Appendix B / `BankSmsParserTest` first |
| Adding new Room tables/columns or changing financial formulas | **No** (Requires ADR) | Add a new ADR in Appendix C + bump DB version + add migration test |
| Adding Phase 4 features (App Lock, SQLCipher, AA API, ML, Cloud Sync) | **No** | Park in Appendix E until v0.3.0 passes all Ch 11 gates |

---

## 4. Sign-Off Record

| Role | Name | Decision | Date | Notes |
| :--- | :--- | :---: | :--- | :--- |
| Product / Owner | ___________________ | ☐ GO  ☐ NO-GO | ____-__-__ | Freeze Phases 1–3 R&D |
| Android / Lead Dev | ___________________ | ☐ GO  ☐ NO-GO | ____-__-__ | Verify `DEF-001` & `DEF-002` in Android Studio first |
| QA / Test Owner | ___________________ | ☐ GO  ☐ NO-GO | ____-__-__ | Expand test corpus from Appendix B |

---

## 5. Exact Hand-Off After Passing This Gate

Proceed straight to **Appendix D (Post-R&D Build Sequence)** in [08-APPENDICES.md](08-APPENDICES.md):
1. Unify Phase 3 source into a clean Git repo + verify toolchain (`DEF-001`, `DEF-002`).
2. Add `ViewModel` + `FinancialRepository` + `Clock` injection (`DEF-003`, `DEF-011`).
3. Fix domain & parser defects (`DEF-004`, `DEF-005`, `DEF-006`, `DEF-008`, `DEF-010`, `DEF-012`, `DEF-013`).
4. Build the 5-tab Compose UI with full CRUD (`DEF-007`, `DEF-014`).
5. Run the full test matrix (Ch 11) and ship **PaisaPilot v0.3.0 (`manual` flavor)**.

