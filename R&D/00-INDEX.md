# PaisaPilot — Core R&D v2.0 Handbook Index

**Document Classification:** Authoritative Technical R&D Blueprint (Core R&D v2.0)  
**Scope:** Local-first personal financial health Android app (INR Core v1 → full multi-account, reconciliation, EMI, transfer, intelligence & encrypted-storage architecture)  
**Current Stage:** **★ BUILD FROZEN — Core R&D v3.0 Wireframe & UX Review (`13-V3-WIREFRAMES-AND-SPEC.md`)**  
*(Do NOT modify application source code until v3.0 wireframes and Section 9 open decisions are approved.)*

---

## Authoritative v2.0 / v3.0 Book Map

| File | Core v2.0 / v3.0 Part(s) | Authority Status | Summary |
| :--- | :--- | :---: | :--- |
| [00-INDEX.md](00-INDEX.md) | Front Matter | **Current (v3.0 Draft)** | Book map, status matrix, reading order & quick topic index |
| [01-TABLE-OF-CONTENTS.md](01-TABLE-OF-CONTENTS.md) | Table of Contents | **Current (v3.0 Draft)** | Full outline & document traceability |
| [13-V3-WIREFRAMES-AND-SPEC.md](13-V3-WIREFRAMES-AND-SPEC.md) | **Part XIII — v3.0 Wireframes & UX Revision** | **★ BUILD FROZEN (Review)** | Unified color palette, single balance, Floating Question Window, Core Decision Thinking, Next Month Necessary Payments, 3 debt categories (`EMI`, `Loan App`, `Loan from Friend`), calm notifications, screen wireframes & 5 open decisions |
| [02-PART-I-FOUNDATION-AND-SCOPE.md](02-PART-I-FOUNDATION-AND-SCOPE.md) | Part I — Product Definition | *v1.0 Reference* | Original thesis, boundaries & Phase 1–3 modeling intro *(superseded on domain rules by `09`)* |
| [09-FINANCIAL-DOMAIN-MODEL.md](09-FINANCIAL-DOMAIN-MODEL.md) | **Parts II & III — Financial Domain & Mathematics** | **★ FROZEN (v4.1)** | `D-01`–`D-13`, 12 entities, `DEF-DOM-001`–`172`, 26 invariants, 54 executable acceptance criteria |
| [11-LOGICAL-DATA-MODEL.md](11-LOGICAL-DATA-MODEL.md) | **Part VI — Logical Data Model** | **★ FROZEN (v2.0)** | 14 logical tables, promoted `transfer_groups` & `transfer_correction_groups`, partial unique indexes, **13 atomic unit-of-work boundaries** |
| [10-SYSTEM-ARCHITECTURE.md](10-SYSTEM-ARCHITECTURE.md) | **Parts V & XI — System Architecture & ADRs** | **★ FROZEN (v2.0)** | Clean layers, `TransactionRunner.inTransactionResult`, 6 repository ports, 16 use cases, `DomainError`/`DomainWarning`, anti-tearing UDF, `ADR-001`–`010` |
| [12-ANDROID-PLATFORM-AND-SECURITY.md](12-ANDROID-PLATFORM-AND-SECURITY.md) | **Parts VII & VIII — Android Platform & Security** | **★ FROZEN (v2.0)** | Toolchain (`DEF-002`), API 26–36 matrix, `READ_SMS` flavors, SQLCipher + Keystore, Argon2id/AAD backup, `Wipe All Data`, threat model `T-1`–`T-10` |
| [05-PART-IV-UI-AND-WORKFLOWS.md](05-PART-IV-UI-AND-WORKFLOWS.md) | **Part IX — UI/UX & Navigation** | **Superseded by `13` (Pending Review)** | v2.0 5-tab navigation, opaque route IDs, CRUD & `DomainWarning` surface contracts *(v3.0 wireframes live in `13-V3-WIREFRAMES-AND-SPEC.md`)* |
| [06-PART-V-TESTING-AND-QA.md](06-PART-V-TESTING-AND-QA.md) | **Part X — Quality Engineering & Audit** | **Updated (v2.0)** | Testing pyramid, SQLCipher/`PRAGMA foreign_keys` checks, merged-manifest security checks, 54-AC mapping, starter defect register (`DEF-001`–`014`) |
| [07-RND-FINISH-GATE.md](07-RND-FINISH-GATE.md) | **Part XII — R&D Exit Gate** | **★ BUILD FROZEN (v3.0 Re-opened)** | Distinct *Defined / Reviewed / Validated / Frozen* matrix & Go/No-Go sign-off (v1.0.0 verified; v3.0 build frozen awaiting wireframe approval) |
| [08-APPENDICES.md](08-APPENDICES.md) | Appendices A–E | Reference | Glossary, Indian bank SMS corpus, legacy ADRs, build slices, Phase 4+ roadmap |

### Superseded / Historical Working Documents (Retained for Audit Trail)
- [03-PART-II-ARCHITECTURE.md](03-PART-II-ARCHITECTURE.md) — *Superseded by `10-SYSTEM-ARCHITECTURE.md`, `11-LOGICAL-DATA-MODEL.md`, and `12-ANDROID-PLATFORM-AND-SECURITY.md`.*
- [04-PART-III-PHASE-SPECS.md](04-PART-III-PHASE-SPECS.md) — *Phase 1–3 starter-code walkthrough; authoritative v2.0 domain rules live in `09-FINANCIAL-DOMAIN-MODEL.md`.*
- [REVIEW-01-V2-AUDIT.md](REVIEW-01-V2-AUDIT.md) — *Historical Step 1–2 audit report.*
- [CONVERSATION-TRANSCRIPT.md](CONVERSATION-TRANSCRIPT.md) — *Historical chat export.*

> **Precedence Rule:** Whenever an older v1.0 chapter (`02`, `03`, `04`, `08`) differs from **`09`**, **`10`**, **`11`**, or **`12`**, the **frozen v2.0 document always wins**.
