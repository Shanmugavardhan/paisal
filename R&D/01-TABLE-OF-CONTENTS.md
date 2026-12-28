# Table of Contents

Detailed outline of the PaisaPilot R&D Handbook covering **Phases 1, 2, and 3**, plus the **R&D Finish Gate** and **Appendices**.

---

## Front Matter
- **00-INDEX.md** — Book Index, Purpose, Reading Order, Status Matrix, Quick Topic Index
- **01-TABLE-OF-CONTENTS.md** — This document

---

## Part I — Foundation & Scope (`02-PART-I-FOUNDATION-AND-SCOPE.md`)
- **Chapter 1: Product Vision, Non-Goals & Compliance Boundaries**
  - 1.1 Product Thesis (Local-First Deterministic Personal Finance)
  - 1.2 In-Scope (Phases 1–3) vs. Explicit Non-Goals
  - 1.3 Regulatory, Privacy & Google Play Policy Boundaries
  - 1.4 Honest Disclaimers & User Trust Model
- **Chapter 2: Financial Modeling Rules & Mathematical Invariants**
  - 2.1 Monetary Representation (Integer Paise `Long`, No Floating Point)
  - 2.2 Cash-Flow Timing & `asOfEpochDay` Semantics
  - 2.3 Liability Installments vs. Recurring Expenses (Zero Double-Counting)
  - 2.4 Savings Goals & Separate Emergency Fund Tracking
  - 2.5 Overflow & Input Validation Invariants

---

## Part II — Architecture, Data & Security (`03-PART-II-ARCHITECTURE.md`)
- **Chapter 3: System Architecture & Target Layering**
  - 3.1 Current Starter Architecture vs. Target Production Architecture
  - 3.2 Unidirectional Data Flow (Compose UI → ViewModel → Repository → Room / Domain)
  - 3.3 Dependency Graph & Pure-Kotlin Domain Isolation
  - 3.4 Clock Injection (`java.time.Clock`) for Deterministic Testing
- **Chapter 4: Data Schema Evolution (v1 → v2 → v3) & Migrations**
  - 4.1 Complete Entity-Relationship Specification (6 Tables)
  - 4.2 Enum TypeConverters & Persistence Compatibility Rules
  - 4.3 Migration Contracts (`MIGRATION_1_2`, `MIGRATION_2_3`)
  - 4.4 Room Schema Export & KSP Configuration
- **Chapter 5: Build Flavors, Toolchain Audit & Security/Privacy**
  - 5.1 Product Flavors (`manual` vs. `directInbox`)
  - 5.2 Toolchain & Dependency Version Verification Checklist
  - 5.3 Privacy-by-Design Threat Model (Zero Network, Zero Raw SMS Storage)
  - 5.4 Backup & App-Lock Readiness

---

## Part III — Phase-by-Phase Technical Specifications (`04-PART-III-PHASE-SPECS.md`)
- **Chapter 6: Phase 1 — Foundation & Deterministic Forecast Engine**
  - 6.1 Phase 1 Scope & Entities
  - 6.2 `ForecastEngine.project()` Algorithm & Anchor-Day Clamping
  - 6.3 Recurrence Horizons & Long-Running Occurrence Cap Risk
  - 6.4 Unit Test Contract for Phase 1
- **Chapter 7: Phase 2 — Transaction Intelligence & SMS Parsing**
  - 7.1 Dual Ingestion Paths (Manual Paste vs. Direct Inbox Scan)
  - 7.2 `BankSmsParser` Grammar, Filtering & Heuristic Confidence Scoring
  - 7.3 Category Classification Rules & Known Ambiguities
  - 7.4 Deduplication Strategy (`sourceMessageId` & SHA-256 Manual Keys)
  - 7.5 `SmsInboxImporter` Permission & Cursor Handling
- **Chapter 8: Phase 3 — Financial Intelligence Engine**
  - 8.1 `HealthSnapshot` Inputs & Data Completeness Guarantees
  - 8.2 KPI Formulas (Projected Min Cash, Monthly Equivalent, Debt-to-Income, Emergency Gap, 30/30 Spending Comparison)
  - 8.3 Rule-Based Insight Engine (6 Insight Types & 3 Severities)
  - 8.4 Purchase Affordability Calculator & What-If Analysis

---

## Part IV — UI, Navigation & Workflows (`05-PART-IV-UI-AND-WORKFLOWS.md`)
- **Chapter 9: Navigation, Screen Map & CRUD Specifications**
  - 9.1 Information Architecture & Proposed Navigation Graph
  - 9.2 Complete CRUD Contracts (Profile, Income, Liabilities, Expenses, Goals, Transactions)
  - 9.3 Formatting & Input Parsing Rules (INR `en-IN` Locale)
- **Chapter 10: Error Handling, Edge Cases & UX Guardrails**
  - 10.1 Empty, Loading, Partial-Data & Permission-Denied States
  - 10.2 Date Handling, Timezone & Locale Edge Cases
  - 10.3 Financial Warning Hierarchy & Non-Alarmist Copy

---

## Part V — Testing, QA & Starter Code Audit (`06-PART-V-TESTING-AND-QA.md`)
- **Chapter 11: Testing Pyramid & Verification Matrix**
  - 11.1 Layer-by-Layer Testing Strategy (JVM Unit, Migration, Instrumentation, Compose UI)
  - 11.2 Room Migration Test Specification (v1→v2, v2→v3, v1→v3)
  - 11.3 Performance, Scale & Fuzz Test Targets
  - 11.4 CI / Local Verification Gate Commands
- **Chapter 12: Phase 1–3 Starter Code Defect & Gap Register**
  - 12.1 Summary by Severity (P0 Critical, P1 High, P2 Medium, P3 Low)
  - 12.2 Full Defect Table (`DEF-001` through `DEF-014`) with Exact File References & Fix Specs

---

## ★ R&D Finish Point (`07-RND-FINISH-GATE.md`)
- Desired Finish Point Definition ("When R&D Is Officially Frozen")
- Mandatory Pre-Build Verification Checklist (Architecture, Data, Domain, Security, Testing, Toolchain)
- Go / No-Go Sign-Off Table
- Rules for Handling Scope Changes After Freeze

---

## Appendices (`08-APPENDICES.md`)
- **Appendix A:** Glossary, Abbreviations & Units
- **Appendix B:** Indian Bank SMS Test Corpus & Expected Parse Matrix
- **Appendix C:** Architecture Decision Records (`ADR-001` to `ADR-008`)
- **Appendix D:** Post-R&D Implementation Roadmap (Vertical Slices to Release v0.3.0)
- **Appendix E:** Out-of-Scope Future Phases (Phase 4+: Encryption, Backup, Reconciliation, Merchant Learning)

---

## Source-to-Chapter Traceability

| Source File (Phase 1–3 ZIPs) | Primary R&D Chapter(s) |
| :--- | :--- |
| `build.gradle.kts`, `app/build.gradle.kts`, `gradle-wrapper.properties` | Ch 5.1, Ch 5.2, Ch 12 |
| `app/src/main/AndroidManifest.xml`, `app/src/directInbox/AndroidManifest.xml` | Ch 1.3, Ch 5.1, Ch 5.3 |
| `data/Entities.kt` | Ch 2, Ch 4.1, Ch 6.1, Ch 8.1 |
| `data/TransactionEntity.kt` | Ch 4.1, Ch 7.1, Ch 7.4 |
| `data/Converters.kt` | Ch 4.2 |
| `data/Daos.kt`, `data/TransactionDao.kt` | Ch 4.1, Ch 9.2, Ch 12 |
| `data/PaisaPilotDatabase.kt` | Ch 4.3, Ch 4.4, Ch 11.2 |
| `data/FinancialRepository.kt` | Ch 3.2, Ch 12 |
| `domain/ForecastEngine.kt` | Ch 2, Ch 6.2, Ch 6.3, Ch 12 |
| `sms/BankSmsParser.kt` | Ch 7.2, Ch 7.3, Appendix B, Ch 12 |
| `sms/SmsInboxImporter.kt` | Ch 7.4, Ch 7.5, Ch 12 |
| `domain/FinancialIntelligenceEngine.kt` | Ch 8.1–8.4, Ch 12 |
| `MainActivity.kt` | Ch 3.1, Ch 9, Ch 10, Ch 12 |
| `test/.../ForecastEngineTest.kt`, `BankSmsParserTest.kt`, `FinancialIntelligenceEngineTest.kt` | Ch 11.1, Ch 12 |

