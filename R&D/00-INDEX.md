# PaisaPilot R&D Handbook — Book Index

**Document Classification:** Technical R&D Specification & Engineering Blueprint  
**Scope:** Cumulative Phases 1, 2, and 3 (Baseline Foundation → Transaction Intelligence → Financial Intelligence)  
**Source Artifacts Analyzed:** `PaisaPilot-Phase1.zip`, `PaisaPilot-Phase2.zip`, `PaisaPilot-Phase3.zip`  
**Status:** R&D Complete through Phase 3 (Ready for Freeze Gate Review — see [07-RND-FINISH-GATE.md](07-RND-FINISH-GATE.md))

---

## Purpose of This Handbook

This `R&D/` folder is structured as a complete engineering book that freezes **what** PaisaPilot must do, **how** it works under the hood, **what defects exist in the Phase 1–3 starter ZIPs**, and **how every layer will be tested**—so that once you pass the **R&D Finish Gate**, building and testing the production app requires no guesswork or architectural rework.

---

## Book Map & Reading Order

| File | Book Section | Chapters Included | Primary Audience | Status |
| :--- | :--- | :--- | :--- | :--- |
| [00-INDEX.md](00-INDEX.md) | Front Matter | Purpose, Book Map, Status Matrix | Everyone | Done |
| [01-TABLE-OF-CONTENTS.md](01-TABLE-OF-CONTENTS.md) | Table of Contents | Full numbered outline & Phase 1–3 traceability | Everyone | Done |
| [02-PART-I-FOUNDATION-AND-SCOPE.md](02-PART-I-FOUNDATION-AND-SCOPE.md) | Part I — Foundation & Scope | Ch 1: Product Vision & Boundaries<br>Ch 2: Financial Modeling Rules | Product, Engineering | Done |
| [03-PART-II-ARCHITECTURE.md](03-PART-II-ARCHITECTURE.md) | Part II — Architecture & Security | Ch 3: Target Clean Architecture<br>Ch 4: Database Schema & Migrations (v1→v3)<br>Ch 5: Build Flavors, Toolchain & Privacy | Android / Arch | Done |
| [04-PART-III-PHASE-SPECS.md](04-PART-III-PHASE-SPECS.md) | Part III — Phase 1–3 Specifications | Ch 6: Phase 1 — Forecast Engine<br>Ch 7: Phase 2 — SMS & Transaction Intelligence<br>Ch 8: Phase 3 — Financial Intelligence Engine | Core Domain / Dev | Done |
| [05-PART-IV-UI-AND-WORKFLOWS.md](05-PART-IV-UI-AND-WORKFLOWS.md) | Part IV — UI, Navigation & CRUD | Ch 9: Screen Map & CRUD Specifications<br>Ch 10: Edge Cases & UX Guardrails | UI / UX / Compose | Done |
| [06-PART-V-TESTING-AND-QA.md](06-PART-V-TESTING-AND-QA.md) | Part V — Testing & Quality Audit | Ch 11: Testing Pyramid & Test Cases<br>Ch 12: Phase 1–3 Starter Defect Register | QA / Engineering | Done |
| [07-RND-FINISH-GATE.md](07-RND-FINISH-GATE.md) | **★ R&D Finish Point** | Go/No-Go Exit Criteria, Sign-Off Checklist | Tech Lead / Owner | **Gate** |
| [08-APPENDICES.md](08-APPENDICES.md) | Appendices A–E | Glossary, SMS Test Corpus, ADRs, Build Plan, Phase 4+ | Reference | Done |

---

## R&D Completion Status Matrix (Phases 1–3)

| Phase | Domain Spec | Data & Migration Spec | UI / CRUD Spec | Test Plan | Starter Code Audited | Finish Gate Ready |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Phase 1 — Foundation** | Complete | Complete (`v1`) | Complete (incl. missing CRUD) | Complete | Yes (15 files) | Yes |
| **Phase 2 — Transaction Intelligence** | Complete | Complete (`v2`, `1→2`) | Complete (manual + directInbox) | Complete | Yes (22 files) | Yes |
| **Phase 3 — Financial Intelligence** | Complete | Complete (`v3`, `2→3`) | Complete (health + affordability) | Complete | Yes (25 files) | Yes |

> **Golden Rule:** No production feature coding beyond resolving the P0/P1 items documented in [06-PART-V-TESTING-AND-QA.md](06-PART-V-TESTING-AND-QA.md) and [07-RND-FINISH-GATE.md](07-RND-FINISH-GATE.md) should start until every checkbox in the R&D Finish Gate is marked **PASS**.

---

## Quick Index by Topic

- **Affordability Calculator:** Ch 8.3 (`04-PART-III-PHASE-SPECS.md`)
- **Android Build Flavors (`manual` vs `directInbox`):** Ch 5.1 (`03-PART-II-ARCHITECTURE.md`)
- **Architecture Decision Records (ADRs):** Appendix C (`08-APPENDICES.md`)
- **Bank SMS Parser & Regex Rules:** Ch 7.2 (`04-PART-III-PHASE-SPECS.md`), Appendix B (`08-APPENDICES.md`)
- **Bug / Defect Register (Starter Code):** Ch 12 (`06-PART-V-TESTING-AND-QA.md`)
- **CRUD Specifications (Income, Liabilities, Expenses, Goals):** Ch 9.2 (`05-PART-IV-UI-AND-WORKFLOWS.md`)
- **Database Migrations (`1→2`, `2→3`):** Ch 4.3 (`03-PART-II-ARCHITECTURE.md`)
- **Debt-to-Income Ratio Formula:** Ch 8.2 (`04-PART-III-PHASE-SPECS.md`)
- **Deduplication Strategy (`sourceMessageId` / SHA-256):** Ch 7.4 (`04-PART-III-PHASE-SPECS.md`)
- **Emergency Fund Gap Rules:** Ch 2.4 (`02-PART-I-FOUNDATION-AND-SCOPE.md`), Ch 8.2 (`04-PART-III-PHASE-SPECS.md`)
- **Forecast Engine & Anchor-Day Clamping:** Ch 6.2 (`04-PART-III-PHASE-SPECS.md`)
- **Google Play `READ_SMS` Policy:** Ch 1.3 (`02-PART-I-FOUNDATION-AND-SCOPE.md`), Ch 5.1 (`03-PART-II-ARCHITECTURE.md`)
- **Health Snapshot & Rule-Based Insights:** Ch 8.1–8.2 (`04-PART-III-PHASE-SPECS.md`)
- **Integer Paise Arithmetic & Overflow Guards:** Ch 2.1 (`02-PART-I-FOUNDATION-AND-SCOPE.md`)
- **Migration Testing:** Ch 11.2 (`06-PART-V-TESTING-AND-QA.md`)
- **Privacy & On-Device-Only Guarantee:** Ch 5.3 (`03-PART-II-ARCHITECTURE.md`)
- **R&D Finish Gate (Freeze Point):** `07-RND-FINISH-GATE.md`
- **Room `exportSchema` / KSP Issue:** Ch 4.4 (`03-PART-II-ARCHITECTURE.md`), Ch 12 (`DEF-001`)
- **Toolchain & Version Audit (AGP/Kotlin/SDK):** Ch 5.2 (`03-PART-II-ARCHITECTURE.md`), Ch 12 (`DEF-002`)
- **What-If Closing Balance:** Ch 8.4 (`04-PART-III-PHASE-SPECS.md`)

