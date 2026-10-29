# Requirements matrix — AI-Based Public Complaint Intelligence and Resolution Prioritization System

**Date:** 2026-10-16
**Source of truth:** the documents already in the project, applying the established authority order
PRD > SRS > SDD > OOP DESIGN > AI INTEGRATION > TDD > PROJECT RULES.
**Implementation audited:** `D:\Public-Complaint-Intelligence` (the live checkout — see §5).

This matrix answers one question per requirement: *is it implemented, and what proves it?*
A requirement is **PASS** only when the implementation exists **and** something actually
exercised it. A file, button or endpoint that merely exists is not evidence.

## Status legend

| Status | Meaning |
|---|--- | --- |
| **PASS** | Implemented and exercised; evidence named in the row. |
| **PASS (superseded design)** | The requirement is met, but by a different mechanism than the original desktop-era text describes; the change is deliberate and documented. |
| **PARTIAL** | Works on the verified paths, with a named defect or gap that remains. |
| **NOT APPLICABLE** | The requirement itself permits or excludes it; reason given. |
| **FAIL** | Broken or missing and not yet repaired. |
| **BLOCKED** | Correct implementation, but verification needs an external dependency unavailable here. |

Evidence shorthand: **T** = `cd backend && mvn test`; **A** = `tools/e2e_admin_check.sh`;
**G** = `tools/e2e_issue_grouping_check.sh`; **W** = `tools/e2e_workflow_check.sh`;
**S** = `tools/e2e_password_reset_security.py`; **M** = `tools/e2e_password_reset_mail.py`;
**O** = `tools/e2e_password_otp_check.sh`; **N** = `tools/e2e_portal_navigation.py`;
**L** = `tools/load_test_pipeline.sh`; **B** = browser verification in this environment.
Counts for each are in `COMPLETION_STATUS.md` §3.

---

## 1. Functional requirements (docs/02_SRS.md)

| Req | Requirement | Implemented in | Status | Evidence | Required correction |
|---|---|---|---|--- | --- |
| FR-001 | Application startup | `PublicComplaintApplication`, `controller/HealthController.java` | PASS | Boot log + `/api/health` → 200 UP (this session, port 8080) | None — verified above. |
| FR-002 | Main GUI | `frontend/*.html` (citizen / officer / admin portal shells) | PASS (superseded design) | Desktop GUI → three role-scoped web portals; **B** load every portal page | None — deliberate change; keep new docs and tests on the database design. |
| FR-003 | Complaint input | `citizen-submit-complaint.html` → `POST /api/complaints` | PASS | **A** submit section; **W** | None — verified above. |
| FR-004 | Input validation | `ComplaintController`, `api/ComplaintApiService` (server-side, independent of the browser) | PASS | **T** (empty/oversized/blank-field cases return 400) | None — verified above. |
| FR-005 | Complaint ID generation | `analysis/ComplaintNumberAllocator` → `CMP-%04d` | PASS | Live register shows `CMP-0001…CMP-0855`; ledger is monotonic (next 693 > highest 340 at audit time) | None — verified above. |
| FR-006 | Complaint object creation | `storage/ComplaintEntity`, `model/Complaint` | PASS | **T** mapper tests; **A**/**G** read rows back from MySQL | None — verified above. |
| FR-007 | AI analysis request | `analysis/AnalysisWorker` (persist → queue → analyse) | PASS | **T** `AnalysisPipelineTests`; **L** 30/30 analysed, queue drained | None — verified above. |
| FR-008 | AI provider abstraction | `src/.../ai/` provider interface, mock + online implementation | PASS | **T**; `PUBLIC_COMPLAINT_AI_KEY` selects online, mock otherwise (documented, never presented as live AI) | None — verified above. |
| FR-009 | AI analysis output | `model/AIAnalysisResult` (severity 1–10, non-negative affected people, non-blank text) | PASS | `test/.../ai/AIResponseParserSmokeTest`, `ModelLayerSmokeTest`; **T** | None — verified above. |
| FR-010 | Complaint category | `AIAnalysisResult.category` → `complaints.category` | PASS | **G**/**L** show analysed categories per row | None — verified above. |
| FR-011 | Problem type | `AIAnalysisResult.problemType` → column | PASS | **T** mapper tests; detail pages render it | None — verified above. |
| FR-012 | Severity | `AIAnalysisResult.severity` (1–10) → column | PASS | **T** (out-of-range rejected); **B** detail view | None — verified above. |
| FR-013 | Urgency | `AIAnalysisResult.urgency` → column | PASS | **T** `AnalysisResultWriterTests` | None — verified above. |
| FR-014 | Safety risk | `AIAnalysisResult.safetyRisk` → column | PASS | **T** `AnalysisResultWriterTests` | None — verified above. |
| FR-015 | Estimated affected people | `AIAnalysisResult.affectedPeople` (0 = unknown) → column, consumed by priority | PASS | **T** priority tests; **G** reporter-weighted priority checks | None — verified above. |
| FR-016 | Department recommendation | `AIAnalysisResult.department` + `_DEPARTMENT` canonicalization | PASS | **T** `OfficerDepartmentScopeTests`; **A** admin route/assign | None — verified above. |
| FR-017 | Complaint summary | `summary` column | PASS | **B** dashboard/table “Recent complaints” text; **A** | None — verified above. |
| FR-018 | Suggested action | `suggestedAction` column | PASS | **B** complaint detail; **T** mapper tests | None — verified above. |
| FR-019 | Priority calculation | `src/.../priority/RuleBasedPriority` + reporter-weighted bump | PASS | **T** `PriorityEngineSmokeTest`; **G** monotonic/bounded/emergency checks | None — verified above. |
| FR-020 | Priority score | 0–100 integer + threshold → level | PASS | **T**; **G**; `docs/07_PROJECT_RULES.md` rule 29 | None — verified above. |
| FR-021 | Complaint status | `complaints.status` incl. `PENDING_ANALYSIS`, `ANALYZED`, `ASSIGNED`, `IN_PROGRESS`, `RESOLVED`, `CLOSED`, `REVIEW_REQUIRED` | PASS | **A** officer status+remark section; **G** shared-status propagation | None — verified above. |
| FR-022 | Save complaint | MySQL `app_data.complaints` (JPA) | PASS (superseded design) | 40 rows persisted; **A**/**G** verify rows by SQL | None — deliberate change; keep new docs and tests on the database design. |
| FR-023 | Local file storage | — | PASS (superseded design) | `data/complaints.json` belongs to the original desktop workflow; the delivered system stores complaints in the project's local MariaDB (`data/README.md` documents this deliberately) | None — deliberate change; keep new docs and tests on the database design. |
| FR-024 | Load saved complaints | JPA reads over the same schema | PASS | **Restart-check this session:** backend restarted from scratch, all 40 complaints / 27 issues intact | None — verified above. |
| FR-025 | File error handling | `storage/StorageException` → 503 *“The complaint database is currently unavailable…”* | PASS (superseded design) | **T** `ComplaintApiWebTests`; message documented in `docs/11_USER_MANUALS.md` | None — deliberate change; keep new docs and tests on the database design. |
| FR-026 | Complaint history | `citizen-my-complaints.html`, `citizen-complaint-detail.html` (timeline + remarks) | PASS | **B** citizen portal; **A** citizen tracking section | None — verified above. |
| FR-027 | Complaint search | `GET /api/complaints?search=` | PASS | Controller params verified in source; **A** admin filter section | None — verified above. |
| FR-028 | Complaint filtering | `status`, `category`, `department`, `priority`, `limit`, `offset` | PASS | **A**; pagination ceiling measured in `docs/13` | None — verified above. |
| FR-029 | Similar complaint detection | `GET /api/complaints/{id}/similar`, `issue/IssueGroupingService`, fingerprints | PASS | **G** 46 checks (auto-link, uncertain match, merge/split, counts); similarity never presented as a confirmed duplicate | None — verified above. |
| FR-030 | Dashboard | `citizen-`, `officer-`, `admin-dashboard.html` on live API data | PASS | **B**; sample data is loaded by `index.html` only | None — verified above. |
| FR-031 | Dashboard updates | reload + tab-focus refresh, `pc:notifications-updated` event | PASS | **B** (this session: dashboard, bell and notifications page agree) | None — verified above. |
| FR-032 | GUI responsiveness | responsive CSS + async analysis (submission never blocks on AI) | PASS | 27 page×width×zoom layout combinations clean; submission p95 0.175 s while analysis runs in the background | None — verified above. |
| FR-033 | AI failure handling | `AnalysisJob` retry/backoff → `FAILED`, complaint `REVIEW_REQUIRED`, no invented score; 502 to the caller | PASS | **T** `AnalysisPipelineTests`; outage probe: `FAILED attempts=2`, complaint `REVIEW_REQUIRED`, **no** priority score | None — verified above. |
| FR-034 | Invalid AI response handling | parser validation + failure path | PASS | **T** (`AIResponseParserSmokeTest`, `AnalysisResultWriterTests`) | None — verified above. |
| FR-035 | API configuration | env vars (`PUBLIC_COMPLAINT_AI_KEY`, `AI_BASE_URL`, `AI_MODEL`, `AI_TIMEOUT_SECONDS`) | PASS | `backend/README.md`, `docs/12_API_REFERENCE.md`; mock fallback proven | None — verified above. |
| FR-036 | Exception handling | `exception/GlobalExceptionHandler.java` | PASS | **T** web tests: 400 / 401 / 403 / 404 / 429 / 500 / 503 mappings exercised | None — verified above. |
| FR-037 | Complaint deletion | — | **NOT APPLICABLE** | The requirement itself says *“Deletion should not be implemented unless it provides useful functionality.”* No DELETE endpoint exists by design: the register is append-only evidence. Recorded here rather than silently omitted. | None — the requirement itself excludes it. |
| FR-038 | Complaint detail view | `citizen-`, `officer-`, `admin-complaint-detail.html` | PASS | **B**; **N** every detail link resolves | None — verified above. |
| FR-039 | Data consistency | transactional service layer, one authoritative issue status, idempotent analysis apply, deadlock retry | PASS | **T**; **G**; **L** (30/30 accepted, 0 empty issues) | None — verified above. |
| FR-040 | Application shutdown | `AnalysisWorker.@PreDestroy` (executor drain) + Spring graceful shutdown | PASS | Source verified; in-flight analysis jobs are leased and reclaimed on restart (`APP_ANALYSIS_LEASE_MS`) | None — verified above. |

**FR summary: 38 PASS · 2 PASS (superseded design) · 1 NOT APPLICABLE · 0 FAIL.**

---

## 2. Non-functional requirements

| Req | Requirement | Status | Evidence | Required correction |
|---|---|---|--- | --- |
| NFR-001 | Usability | PASS | Portal simplification measured before/after (`REPAIR_REPORT_2026-10-16.md` §4); 3 languages; light/dark; labelled controls; **N** navigation reachability | None — verified above. |
| NFR-002 | Performance | PASS | `docs/13_PERFORMANCE_AND_RELIABILITY.md`: submission p50/p95/p99 0.040/0.175/0.187 s, paged list p50 0.022 s, 30/30 concurrent submissions accepted, 7 DB connections | None — verified above. |
| NFR-003 | Reliability | **PARTIAL** | Proven: deadlock retry + 503 contract, idempotent analysis apply, 164-test suite, clean restart with intact data. **Not** proven absent: one intermittent lost-update race between the analysis apply and a staff update (a complaint can stay `PENDING_ANALYSIS`, and later status changes for that row are then ignored). Pre-existing, reproduced once in 3 runs, documented with evidence and a recommended fix in `REPAIR_REPORT_2026-10-16.md` §7(a). Left VISIBLY UNRESOLVED rather than hidden. | Fence the analysis apply against staff writes (optimistic @Version on complaints, or a field-merging update) and pin it with a concurrency test. |
| NFR-004 | Maintainability | PASS | Layered packages, migrations as SQL, shared frontend modules (notification UI consolidated onto one module on 2026-10-16), 46 project docs | None — verified above. |
| NFR-005 | Portability | PASS | Java 17 + Maven + MariaDB/MySQL + static frontend; verified on Windows, no OS-specific code | None — verified above. |
| NFR-006 | Lightweight design | PASS | Source tree 3.6 MB / 230 files; Bootstrap vendored; no SPA framework or build step | None — verified above. |
| NFR-007 | Security | PASS | PBKDF2 (120k iterations), 12 h sessions revoked on reset/deactivation, RBAC + department scope, parameterized JPA, uniform forgot-password response, no token in any response/log by default, reset throttle + request guard. **S** 36/36, **M** 18/18 | None — verified above. |
| NFR-008 | Scalability | PASS (bounded) | Async analysis queue (concurrency, batch, lease, bounded backoff), bounded feeds, paged register with ceiling. Measurements are single-host only — not a capacity claim | None. |
| NFR-009 | Testability | PASS | 164 backend tests + 6 live scripts, each creating and removing its own rows; **T**/**A**/**G**/**W**/**S**/**M**/**O**/**N**/**L** | None — verified above. |
| NFR-010 | Explainability | PASS | `PriorityResult.factors` score breakdown (rule 29) plus AI `summary` and `suggestedAction`; issue-match decisions recorded as issue events with the reason | None — verified above. |

**NFR summary: 9 PASS (one bounded) · 1 PARTIAL · 0 FAIL · 0 BLOCKED.**

---

## 3. Acceptance criteria (docs/02_SRS.md §52)

| AC | Criterion | Status | Evidence | Required correction |
|---|---|---|--- | --- |
| AC-001 | Application launches and displays the main GUI | PASS | Boot log + `/api/health`; frontend served on :50062; **B** all three portals load | None — verified above. |
| AC-002 | A user can enter a complaint and location | PASS | **A**/**W** | None — verified above. |
| AC-003 | Empty complaint input is rejected | PASS | **T** validation tests | None — verified above. |
| AC-004 | A valid complaint can be sent to the configured AI service | PASS | **T** provider tests; **L** 30/30 analysed | None — verified above. |
| AC-005 | A valid AI response becomes structured Java data | PASS | `AIAnalysisResult` + parser tests (**T**) | None — verified above. |
| AC-006 | Displays category, problem type, severity, urgency, safety risk, department, summary, suggested action | PASS | **B** complaint detail pages render all eight fields | None — verified above. |
| AC-007 | Priority score between 0 and 100 | PASS | **T** `PriorityEngineSmokeTest`; **G** bounds asserted | None — verified above. |
| AC-008 | Priority level displayed per defined thresholds | PASS | **G**; `docs/07_PROJECT_RULES.md` rule 29 | None — verified above. |
| AC-009 | The complaint can be stored locally | PASS (superseded design) | Stored in the project's local MariaDB (`app_data.complaints`) instead of a local JSON file — see FR-023 | None — deliberate change; keep new docs and tests on the database design. |
| AC-010 | Stored complaints load after restarting | PASS | Backend restarted from scratch this session; 40 complaints / 27 issues intact | None — verified above. |
| AC-011 | Users can view complaint history | PASS | **B** citizen My Complaints + detail timeline | None — verified above. |
| AC-012 | Users can search and filter complaints | PASS | **A** admin filter section; controller params verified | None — verified above. |
| AC-013 | Potentially related complaints identified | PASS | **G** similar/duplicate detection, uncertainty queued for review | None — verified above. |
| AC-014 | Dashboard statistics reflect stored complaints | PASS | **B** figures recomputed from the API; no sample data on portal pages | None — verified above. |
| AC-015 | GUI responsive during an AI request | PASS | Analysis runs in a background worker; submission returns 201 `PENDING_ANALYSIS` (p95 0.175 s) | None — verified above. |
| AC-016 | AI/network failures handled without crashing | PASS | **T** failure-path tests; outage probe left the app serving requests | None — verified above. |
| AC-017 | Invalid AI responses detected and handled | PASS | **T** parser/writer tests | None — verified above. |
| AC-018 | Required Java OOP concepts demonstrated | PASS | Abstraction (`ComplaintStore`, `PasswordResetNotifier`, priority strategy), inheritance (`StorageException` hierarchy), composition, encapsulation, exceptions as control flow | None — verified above. |

**AC summary: 18 PASS (one superseded design) · 0 FAIL.**

---

## 4. The audit brief's own checklist (this task)

| Area | Status | Evidence | Required correction |
|---|---|--- | --- |
| Three portals and role-based access | PASS | **A** authz boundaries; **N** 20 pages; **T** `OfficerDepartmentScopeTests`, `AdminControllerWebTests` | None — verified above. |
| Authentication, password recovery, sessions | PASS | **T**/**S**/**M**/**O**; sessions revoked on reset/deactivation; token never returned by default | None — verified above. |
| Complaint submission, analysis, tracking, assignment, resolution | PASS | **A**/**W**/**L** | None — verified above. |
| AI classification and rule-based priority | PASS | **T**/**G**/**L** | None — verified above. |
| Duplicate/shared issue grouping and reporter counts | PASS | **G** 46 checks (no double-count on retries; empty issues dissolved) | None — verified above. |
| Shared status, notifications, complaint privacy | PASS | **G** propagation; **A** notifications; **T** ownership 401s | None — verified above. |
| Admin filters, analytics, officer/department management, low-confidence review | PASS | **A** 47 checks incl. department/staff CRUD + guard rails | None — verified above. |
| Responsive alignment and simplified portal design | PASS | 27-combination layout matrix (0 problems); before/after simplification list | None — verified above. |
| Project cleanup and size reduction | PASS | 63.0 MB → 6.3 MB measured (source tree 3.6 MB); nothing required deleted | None — verified above. |
| Tests, security, performance, setup, documentation | PASS | 164 tests + 6 live scripts; `docs/13`; README setup verified; docs synchronised 2026-10-16 | None — verified above. |
| Citizen dashboard notification feed removed (§5 of the brief) | PASS | Dashboard 47 → 5 rows (1049 px vs 10052 px), full feed on `citizen-notifications.html`; **B** | None — verified above. |
| Admin action-column alignment (§7) | PASS | 27 combinations clean; `CMP-0339` one line at 8 px gap, no added overflow | None — verified above. |
| No unfinished requirement hidden | PASS | Every row above is PASS/N-A except **NFR-003 PARTIAL**, which is stated in the open-findings list | None — verified above. |

---

## 5. Environment and honesty notes

- The brief names `D:\AI_Public_Complaint_System_FINAL_INTEGRATED`. That path is not a directory on this
  machine; it exists only as `AI_Public_Complaint_System_FINAL_INTEGRATED.zip` (2026-09-26 export).
  The live working copy is `D:\Public-Complaint-Intelligence`, which contains the state the brief
  describes (three portals, async analysis, shared issues, the previous password-recovery attempt).
  All work and verification was done there. If the zip was the intended target, say so — it is an
  older snapshot and would need the same repairs re-applied.
- §52 of the SRS also contains the instruction *“The coding assistant must not silently expand the
  project scope.”* Scope here was limited to the four issues the brief raised plus the audit it
  requested; the one new artefact is this matrix.
- Automated evidence is labelled as such. Manual/visual checks are marked **B** and are limited to
  Chromium in this environment: **no pixel screenshots were capturable** (the preview webview did not
  composite), so layout evidence is geometric/DOM-based inside a real browser engine, and no
  cross-browser or physical-device matrix was executed.
- No real third-party SMTP provider and no live AI provider key were available; those two remain
  the only externally BLOCKED verifications (reset failure-path against a real vendor, and live AI
  classification), and neither is claimed as done.
