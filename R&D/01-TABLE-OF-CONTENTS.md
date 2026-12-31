# PaisaPilot — Core R&D v2.0 Table of Contents

Mapping of the **12-Part Core R&D v2.0** structure to the repository documents.

| v2.0 Part | Title | Authoritative File(s) | Stage |
| :--- | :--- | :--- | :---: |
| **Part I** | Product Definition & Boundaries | [02-PART-I-FOUNDATION-AND-SCOPE.md](02-PART-I-FOUNDATION-AND-SCOPE.md) (Ch 1) | Reviewed |
| **Part II** | Financial Domain Research & Entities | [09-FINANCIAL-DOMAIN-MODEL.md](09-FINANCIAL-DOMAIN-MODEL.md) (Sections 1–3, 6–8) | **FROZEN (v4.1)** |
| **Part III** | Financial Mathematics & Invariants | [09-FINANCIAL-DOMAIN-MODEL.md](09-FINANCIAL-DOMAIN-MODEL.md) (Sections 4–5, 9–10, 12) | **FROZEN (v4.1)** |
| **Part IV** | Functional Requirements & Acceptance Criteria | [09-FINANCIAL-DOMAIN-MODEL.md](09-FINANCIAL-DOMAIN-MODEL.md) (Section 12 — 54 ACs), [05-PART-IV-UI-AND-WORKFLOWS.md](05-PART-IV-UI-AND-WORKFLOWS.md) | **FROZEN / Updated** |
| **Part V** | System Architecture | [10-SYSTEM-ARCHITECTURE.md](10-SYSTEM-ARCHITECTURE.md) (Sections 1–7) | **FROZEN (v2.0)** |
| **Part VI** | Data Architecture (Logical Schema) | [11-LOGICAL-DATA-MODEL.md](11-LOGICAL-DATA-MODEL.md) (Sections 1–7) | **FROZEN (v2.0)** |
| **Part VII** | Android Platform Architecture | [12-ANDROID-PLATFORM-AND-SECURITY.md](12-ANDROID-PLATFORM-AND-SECURITY.md) (Sections 1–4) | **FROZEN (v2.0)** |
| **Part VIII** | Privacy & Security Architecture | [12-ANDROID-PLATFORM-AND-SECURITY.md](12-ANDROID-PLATFORM-AND-SECURITY.md) (Sections 5–8) | **FROZEN (v2.0)** |
| **Part IX** | UI/UX Architecture & Navigation | [05-PART-IV-UI-AND-WORKFLOWS.md](05-PART-IV-UI-AND-WORKFLOWS.md) *(superseded by `13` for v3.0)* | **v3.0 Review** |
| **Part X** | Quality Engineering & Starter Audit | [06-PART-V-TESTING-AND-QA.md](06-PART-V-TESTING-AND-QA.md) | Updated (v2.0) |
| **Part XI** | Architecture Decisions & Trade-offs | [10-SYSTEM-ARCHITECTURE.md](10-SYSTEM-ARCHITECTURE.md) (`ADR-001`–`010`) | **FROZEN (v2.0)** |
| **Part XII** | R&D Exit Gate | [07-RND-FINISH-GATE.md](07-RND-FINISH-GATE.md) | **BUILD FROZEN (v3.0)** |
| **Part XIII** | v3.0 Wireframes, Color System & UX Spec | [13-V3-WIREFRAMES-AND-SPEC.md](13-V3-WIREFRAMES-AND-SPEC.md) | **★ REVIEW REQUIRED** |
| **Appendices** | Glossary, SMS Corpus, Roadmap & Future Phases | [08-APPENDICES.md](08-APPENDICES.md) | Reference |

---

## Core Artifact Statistics (v2.0 Baseline)
- **Conceptual Entities:** 12 (`09-FINANCIAL-DOMAIN-MODEL.md` v4.1)
- **Domain Invariants:** 26 (`INV-01`–`INV-26`)
- **Resolved Domain Defects:** 172 (`DEF-DOM-001`–`DEF-DOM-172`)
- **Executable Domain Acceptance Criteria:** 54
- **Logical Tables:** 14 (`11-LOGICAL-DATA-MODEL.md`, incl. `transfer_groups` & `transfer_correction_groups`)
- **Atomic Unit-of-Work Boundaries:** 13 (`Tx #1`–`Tx #13`)
- **Application Use-Case Services:** 16 (`10-SYSTEM-ARCHITECTURE.md`)
- **Threat Model Scenarios:** 10 (`T-1`–`T-10`)
- **Architecture Decision Records:** 10 (`ADR-001`–`ADR-010`)
