# Project Context — AI Handoff

**Project:** AI-Based Public Complaint Intelligence and Resolution Prioritization System  
**Purpose:** Concise, maintained reference for AI coding assistants and developers.  
**Current snapshot:** 2026-10-13  
**Project type:** Academic prototype for ML2303 — Object Oriented Programming; not a real government system.

> Read this file first, then inspect the relevant source and authoritative requirements before editing. This file is a summary, not a substitute for the source code or full specifications. Never rebuild the project from scratch or assume this document is more accurate than the implementation.

## 1. Current architecture

```text
Static HTML/CSS/vanilla JS (frontend/)
          │ HTTP + JSON + Bearer session token
          ▼
Spring Boot REST API (backend/, Java 17+)
          ├── AuthService / account repositories / expiring sessions
          ├── ComplaintController / ComplaintApiService
          │      ├── ComplaintValidator (shared with the classic workflow)
          │      ├── ComplaintNumberAllocator (AUTO_INCREMENT CMP-nnnn counter)
          │      ├── writes the complaint + its analysis job in ONE transaction
          │      ├── SimilarityDetector (bounded candidate window)
          │      ├── DepartmentAssigner
          │      └── RuleBasedPriority (deterministic Java score)
          ├── AnalysisWorker (bounded background drain of the durable queue)
          │      ├── AIAnalyzer → AIProvider (online or deterministic mock)
          │      ├── AnalysisResultWriter (idempotent status/analysis write)
          │      └── retry with jittered backoff → FAILED → REVIEW_REQUIRED
          ├── ComplaintManager (classic single-pass workflow, still available)
          ├── RequestGuardFilter (body-size ceiling, submission rate limit)
          ├── JPA entities/repositories + JDBC for cross-schema staff lookups
          └── MySQL/MariaDB (citizen_portal, staff_portal, app_data)
```

The backend's Maven build adds `../src` as a source directory so the web application reuses the existing domain, AI, validation, similarity, department assignment, priority, and storage abstractions instead of duplicating them. `src/` and `test/` remain independently compilable with plain `javac` and `lib/minimal-json-0.9.5.jar`.

## 2. Top-level structure

- `frontend/` — public landing page, citizen/officer/admin portal pages, CSS design system, JS utilities, English/Hindi/Marathi locale catalogs, local Bootstrap assets.
- `backend/` — Spring Boot app, controllers, auth, DTOs, database entities/repositories, services, `application.properties`, and JUnit tests.
- `src/com/publiccomplaint/` — reusable Java model, AI provider/parser/analyzer, priority strategy, complaint manager/validation, department assignment, similarity, JSON storage.
- `test/com/publiccomplaint/` — plain-Java smoke tests for model, AI, priority, service, similarity, and storage modules.
- `database/schema_setup.sql` — fresh database provisioning script for the three schemas. **It can rebuild/drop schema objects/data; back up first and never run casually on a database with valuable data.**
- `database/migrations/` — incremental, idempotent schema changes (`2026-10-06_add_officer_assignment.sql`, `2026-10-12_admin_management.sql`, `2026-10-13_async_analysis_pipeline.sql` — the durable `app_data.complaint_analysis_jobs` queue, the `complaint_number_seq` reference counter and two sort indexes, `2026-10-13_issue_grouping.sql`, `2026-10-15_password_reset_otp.sql`, `2026-10-23_safety_triage.sql` — `safety_override` and `review_reason`); `database/export/` — SQL export/backup scripts; `database/DEMO_ACCOUNTS.md` — local demo account guidance.
- `docs/01_PRD.md` through `docs/14_SAFETY_TRIAGE.md` — requirements, design, AI, testing, structure, localization, the evidence-based testing/release report, the three portal user manuals with installation/troubleshooting, the API + configuration reference, the measured performance/concurrency/reliability report for the asynchronous analysis pipeline, and the deterministic safety-triage rules/priority floor added for CMP-0914.
- `tools/e2e_workflow_check.sh` — live end-to-end check of the full complaint lifecycle against a running backend.
- `tools/load_test_pipeline.sh` — measured verification of the asynchronous pipeline (concurrency, restart recovery, AI-provider outage, abuse guards, paging); `tools/db_query.java` — one-shot JDBC query runner used by the scripts when the XAMPP CLI cannot authenticate.
- `tools/noserve.py` — no-cache static HTTP server; `tools/i18n_build.py` and `tools/i18n_scan.py` — locale maintenance; `tools/e2e_admin_check.sh` — live end-to-end check of the admin, notification, complaint and recovery workflows against a running backend.
- `CODE_STRUCTURE_GUIDE.md` — how the modules fit together, how one complaint travels from the form to the database and to the officer portal, and where each OOP concept used in the project actually lives (written for viva preparation).
- `PROJECT_CONTEXT.md` — this concise handoff file; `README.md` — setup/run/test instructions.

## 3. User roles and workflows

### Citizen
Register/login → submit complaint description and location → the backend validates the input, **stores the complaint and its analysis job in one transaction** and answers `201` with `PENDING_ANALYSIS` → the background `AnalysisWorker` calls the AI provider, maps the department deterministically and calculates the priority, then writes the result → the citizen tracks their own complaint throughout (a slow or unavailable AI provider never blocks or loses a submission) and can read/post comments on it.

### Department Officer
Login → view complaints scoped to the officer's configured department → inspect complaint details → update status, add staff remarks, and record resolution. The backend must not allow an officer to change classification, priority, department routing, or officer assignment.

### Super Admin
Login → view system-wide complaints → correct category/priority/routing → assign an active officer from the staff directory → monitor status and aggregates. The Departments and Department Users screens are fully operational against `/api/admin`: departments can be created, renamed and deactivated, officer/admin accounts can be created, edited, reassigned, activated or deactivated, and passwords can be reset. Nothing is hard-deleted — deactivation keeps every historical reference intact.

## 4. Data and database

The primary persistent source of truth is MySQL/MariaDB, not browser `localStorage`.

- `citizen_portal` — citizen account data.
- `staff_portal` — officer/admin accounts and authentication session data.
- `app_data` — complaints, complaint comments/remarks, notification read receipts, and related operational data. Password-reset token hashes and the demo-password overrides live in `staff_portal` alongside sessions; `staff_portal.departments` is the department directory (with a `status` column added on 2026-10-12) that `complaints.department` and `staff_users.department` reference by code.

The exact table definitions and relationships live in `database/schema_setup.sql` and the SQL export/migration files. The default backend JDBC URL targets `app_data`; cross-schema queries use the configured schemas. Do not rename schemas or tables without updating entity mappings, SQL, configuration, tests, and this context file.

## 5. API surface

Base URL for local development: `http://localhost:8080/api`.

- `GET /health` — liveness response; it does not prove every database query/workflow is healthy.
- `POST /auth/register`, `POST /auth/login`, `POST /auth/logout`, `GET /auth/me`.
- `POST /auth/password/forgot`, `POST /auth/password/reset` — one-time 15-minute reset token. Delivered by email when `APP_SMTP_HOST` is set; otherwise the token is returned in the response for local development only. The response is uniform, so it cannot be used to discover which emails have accounts.
- `POST /complaints` — authenticated citizen submission. Persist-first: validate → store → queue analysis in one transaction → **201** with `analysisStatus: "PENDING_ANALYSIS"` and the stored complaint. The AI provider is never called from this request.
- `GET /complaints` — authenticated, role-scoped search/list. **Paged**: `limit` (default 200, maximum 500) and `offset`; the response carries `total` so a caller can page through matches instead of reading them all.
- `GET /complaints/{id}` — ownership/dept-scoped detail.
- `PATCH /complaints/{id}` — staff status/remarks/resolution; admin-only classification/priority/routing/assignment.
- `GET /complaints/{id}/similar` — potentially related complaints; never label matches as confirmed duplicates.
- `GET/POST /complaints/{id}/comments` — citizen comments, with ownership checks; staff comments are represented by complaint remarks.
- `GET /complaints/stats` — database aggregates used by the public showcase/dashboard.
- `GET /staff/officers?department=...` — authenticated staff directory; admin can query across departments, officers are scoped to their own department, citizens are denied.
- `GET /notifications`, `POST /notifications/read` — notifications for every role, derived from stored complaint events and scoped server-side (citizen: own complaints; officer: own department plus assigned work; admin: system-wide queue). Read state persists per account+role in `app_data.notification_reads`.
- `GET/POST /api/admin/departments`, `PATCH /api/admin/departments/{code}` — ADMIN-only department management with real officer/complaint counts; deactivation is refused while active officers remain.
- `GET/POST /api/admin/staff`, `PATCH /api/admin/staff/{id}` — ADMIN-only staff-account management (roles, department assignment, activation, password reset); the last active administrator cannot be deactivated and deactivation/password change revokes that account's sessions.
- `GET /api/admin/analysis/queue` — ADMIN-only queue state read from the durable job table: `pending`, `processing`, `completed`, `failed`, the counters this process handled and the provider/model in use. This is the operational view behind `docs/13_PERFORMANCE_AND_RELIABILITY.md`.
- Requests are bounded before they reach a controller: a body larger than `APP_MAX_BODY_BYTES` (default 16 KiB) is answered **413**, and more than `APP_SUBMISSIONS_PER_MINUTE` (default 12) `POST /complaints` from one caller in a minute is answered **429**.
- A submission that meets a database lock conflict is retried on a fresh transaction instead of failing the citizen: storing a report also writes the shared-issue claim for its text, and two simultaneous submissions of the same text can deadlock on InnoDB. `ComplaintController` re-runs the whole submission transaction up to **4** times (only for Spring's `ConcurrencyFailureException` family, WARN-logged, 20 ms × attempt pause), and if every attempt loses the race the API answers **503** with "Nothing was saved - please submit again in a moment." — never a false success. See `docs/13_PERFORMANCE_AND_RELIABILITY.md` §5.4 for the measured before/after.

All API endpoints and DTOs must be verified in controllers/services before relying on this summary. Authentication uses a random bearer token; the server stores a hash of the token with an expiry. Passwords are hashed with PBKDF2-HMAC-SHA256. The frontend keeps separate local session slots per portal so signing into one portal in another tab does not overwrite another portal's session.

## 6. AI and priority behavior

- `AIProvider` abstracts online and mock analysis. `OnlineAIProvider` uses an OpenAI-compatible Chat Completions endpoint configured by environment variables; the API key must remain server-side.
- `AIResponseParser` validates AI JSON as untrusted input.
- `DepartmentAssigner` maps categories deterministically; AI-provided department text does not override deterministic mappings for known categories.
- `RuleBasedPriority` calculates and explains the final score. Do not let the AI invent the final priority score.
- Similarity is a lightweight text/location/category signal, not a duplicate verdict.
- The mock provider supports offline tests/demo use and must not be represented as live AI output.

## 7. Configuration and run commands

Requirements: Java 17+, Maven, MySQL/MariaDB on port 3306, Python 3. Start WAMP/MySQL first.

Backend: `mvn -f backend/pom.xml spring-boot:run`  
Frontend: `python tools/noserve.py`  
Open: `http://localhost:50062/landing.html`  
Health: `http://localhost:8080/api/health`

Environment variables: `SERVER_PORT`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_CONNECTION_TIMEOUT`, `DB_INIT_FAIL_TIMEOUT`, `JPA_DDL_AUTO`, `JPA_BOOT_JDBC_METADATA_ACCESS`, `APP_CORS_ALLOWED_ORIGINS`, `PUBLIC_COMPLAINT_AI_KEY`, `AI_BASE_URL`, `AI_MODEL`, `AI_TIMEOUT_SECONDS`, `APP_RESET_BASE_URL`, `APP_RESET_MIN_INTERVAL_SECONDS`, `APP_EXPOSE_RESET_TOKEN`, `APP_MAIL_FROM`, `APP_SMTP_HOST`, `APP_SMTP_PORT`, `APP_SMTP_USERNAME`, `APP_SMTP_PASSWORD`, `APP_SMTP_STARTTLS`, `DEMO_SELFHEAL`, `DB_POOL_MAX`, `DB_POOL_MIN_IDLE`, `DB_MAX_LIFETIME_MS`, `DB_IDLE_TIMEOUT_MS`, `DB_LEAK_DETECTION_MS`, `SERVER_MAX_THREADS`, `SERVER_ACCEPT_COUNT`, `SERVER_MAX_FORM_POST_SIZE`, `SERVER_MAX_HEADER_SIZE`, `APP_ANALYSIS_ENABLED`, `APP_ANALYSIS_CONCURRENCY`, `APP_ANALYSIS_BATCH_SIZE`, `APP_ANALYSIS_POLL_INTERVAL_MS`, `APP_ANALYSIS_MAX_ATTEMPTS`, `APP_ANALYSIS_BASE_BACKOFF_MS`, `APP_ANALYSIS_MAX_BACKOFF_MS`, `APP_ANALYSIS_LEASE_MS`, `APP_ANALYSIS_CANDIDATE_WINDOW`, `APP_SIMILARITY_CANDIDATE_WINDOW`, `APP_SUBMISSIONS_PER_MINUTE`, `APP_MAX_BODY_BYTES`. Defaults are for local development only; the full table is in `backend/README.md` and `docs/12_API_REFERENCE.md`. Do not commit credentials or reset tokens.

Password recovery delivery is enabled only when `APP_SMTP_HOST` is set; the boot log states which mode is active and never prints a token. The one-time token is never returned in an API response by default: `APP_EXPOSE_RESET_TOKEN` ships as `false` and `true` is a local-only development opt-in. Recovery by emailed 6-digit code is a separate, also-off opt-in (`APP_RESET_OTP_ENABLED`, with `APP_RESET_OTP_TTL_SECONDS`, `APP_RESET_OTP_MAX_ATTEMPTS`, `APP_RESET_OTP_VERIFY_MAX_FAILURES`, `APP_RESET_OTP_VERIFY_WINDOW_SECONDS`, `APP_RESET_OTP_DEGRADED_SECONDS`).

Schema changes: apply `database/migrations/*.sql` in order to an existing database (all three files are idempotent and additive — take a backup first, see `database/export/README.md`). `database/schema_setup.sql` is for fresh installs only.

## 8. Localization, design, and frontend conventions

- Supported languages: English, Hindi, Marathi. `frontend/locales/en.json` is generated from `_en_semantic.json` plus scanned UI strings. Use `python tools/i18n_build.py --check` after modifying translatable UI.
- Shared styles live in `frontend/css/design-system.css`; shared scripts include `design-system.js`, `auth-api.js`, `auth-guard.js`, `theme-init.js`, `theme.js`, and `i18n.js`.
- Theme preferences are stored per portal. Dark mode should adapt neutral surfaces/text while preserving role identity and semantic colors; do not use a global invert filter.
- `frontend/js/sample-data.js` is loaded **only by `frontend/index.html`**, the design-system component showcase (which reads it for every component demo). No portal screen and no landing-page flow loads it: `grep -l sample-data.js frontend/*.html` returns `index.html` alone. Notification UI is wired to the real API in exactly two places: `auth-guard.js` owns the top-bar bell + unread badges for all three portals, and `notifications-page.js` owns the list (`#page-notification-list`), the optional unread filter and "Mark all read". **All three dashboards** (citizen since 2026-10-16, admin and officer before that) load the same two scripts, so the dashboard, the bell and the dedicated notifications page can never disagree. On every dashboard the list element carries `data-notification-limit="5"`, so the panel is a bounded preview and never a second copy of the whole feed; the complete list lives on `<role>-notifications.html` (no limit attribute), reached by the "View all" link. Unread badges always count the complete feed, never just the preview.
- `design-system.js` only *renders* notifications — the caller supplies the items and the persistence via `options.onMark(n, read)`. It never reads sample data itself (it guards the optional legacy in-memory store with `window.pcData`).
- Keep Bootstrap vendored locally. Avoid introducing a framework/build step for simple UI changes.

## 9. Tests and verification

Backend tests: `mvn -f backend/pom.xml test`.  
Legacy Java smoke tests: compile `src/` and `test/` using `javac` with `lib/minimal-json-0.9.5.jar`, then run each `*SmokeTest` main class.  
Frontend JS syntax: `node --check` on every non-vendor JS file.  
Localization parity: `python tools/i18n_build.py --check`.

Do not claim tests passed unless run after the latest changes. If Maven, MySQL, AI credentials, or browser automation are unavailable, document the limitation and do not invent results.

**Verification (2026-10-15, concurrency fix + full re-run on the finished source):** `cd backend && mvn -q test` — **124 tests, 0 failures, 0 errors** (two new tests pin the deadlock retry and its 503 mapping). `PORT=8091 API=http://localhost:8091/api bash tools/load_test_pipeline.sh` — **34/34 checks, exit 0**: 30/30 simultaneous submissions accepted with unique references and one durable job each (burst 0.631 s; p50/p95/p99 0.040/0.175/0.187 s), all 30 analysed with the queue drained, restart recovery of deliberately parked jobs, an unreachable provider ending in `FAILED attempts=2` + `REVIEW_REQUIRED` with **no** invented priority, the 413/429 guards, paging bounds, cross-account 401s, and a cleanup that also dissolves empty issues. `API=http://localhost:8091/api MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh` — **43/43 checks, exit 0**; `API_BASE_URL=http://localhost:8091/api MYSQL_CLI=/c/xampp/mysql/bin/mysql.exe bash tools/e2e_issue_grouping_check.sh` — **46/46 checks, exit 0** (counts, privacy, shared status, monotonic priority, merge and split with their audit events, both API calls' status asserted); `… bash tools/e2e_workflow_check.sh` — **passed, exit 0** (ends `RESOLVED`, the citizen reads the same persisted record and resolution text). Afterwards the register was verified back at its baseline — 40 complaints, 27 issues, 73 audit events, 28 fingerprints, 8 match candidates, 0 orphans, 0 empty issues. The defect, the fix and the measured before/after are in `docs/13_PERFORMANCE_AND_RELIABILITY.md` §5.4 and `docs/10_TESTING_AND_RELEASE_REPORT.md` §10.

**Verification (2026-10-14, shared issues + localization):** `python tools/i18n_build.py --check` — **1380/1380 keys** for `hi` and `mr`, 0 missing, 0 untranslated, 0 UI strings without an English entry (571 semantic + 809 ui). The shared-issue feature is now fully localized: a new `issues.*` semantic namespace (report/reporter counts, filter summary, detail card, merge/split prompts, citizen shared-issue banner) plus 60 `ui.*` keys translated into both languages, composed sentences routed through `pc.t` templates, and `pc.i18n.onLangChange` re-rendering on the new admin page (without it a composed heading stayed in the previous language). The scanner no longer indexes CSS class lists (`el("span", "pc-meta d-block", ...)`) as untranslatable copy. Browser audit in Hindi and Marathi of the admin Shared Issues page (full flow incl. toasts, merge/split, confirm/reject and a live language switch), the admin complaint list, the officer queue (table + card), the citizen list and the citizen complaint detail page (shared-issue banner) — served by `tools/noserve.py` against a read-only stub of the REST API because MySQL was not running in this session. Regression: the 12 plain-Java smoke suites pass (**433 checks, 0 failed**) and `mvn -f backend/pom.xml test` passes (**122 tests, 0 failures, 0 errors**); `node --check` passes on every non-vendor JS file and on the inline script of all 27 pages that have one (every extraction's byte count was verified first, so no check ran against stale content from a failed extraction). Two follow-up fixes came out of that audit: a department code is now shown through `pc.deptLabel` in the admin complaint list's department selector and in the officer picker on the Shared Issues page (a code with no catalog label used to appear as its raw ALL-CAPS token, e.g. `ELECTRICITY_DEPARTMENT`, which the legacy mock AI can suggest while the assigner and the database use `ELECTRICAL_DEPARTMENT`), and the UTF-8 text of `docs/09_MULTILINGUAL.md` and `frontend/README.md` that had been decoded as cp1252 at some earlier point — em dashes, arrows, box-drawing characters and Devanagari words were showing as latin-1 mojibake — was decoded back to UTF-8 in place.

**Earlier verification (2026-10-13, asynchronous pipeline pass, re-run after the last change to `ComplaintApiService`):** `mvn -f backend/pom.xml test` — **92 tests, 0 failures, 0 errors** (the suite also pins the persist-first submission contract, pipeline idempotency, the retry/backoff/flag-for-review path and the page-size ceiling). `bash tools/load_test_pipeline.sh` — **33/33 checks passed, exit 0** against the real MariaDB: 30 simultaneous submissions all accepted with unique references and one durable job each (burst 0.516 s, p50/p95/p99 0.033/0.110/0.112 s), all 30 analysed with the queue drained in 7 s, restart recovery of pending work, an AI-provider outage ending in `FAILED` + `REVIEW_REQUIRED` with no invented priority, the 413/429 guards, paging bounds and 401s for cross-account reads; the measured figures are in `docs/13_PERFORMANCE_AND_RELIABILITY.md`. `MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh` — **42/42 checks passed, exit 0** on the same build, including its own cleanup step (this time the XAMPP CLI could authenticate). The verification rows were removed; the seeded demo rows are untouched (22 seeded complaints, 23 rows in the register because CMP-0153 is a leftover from an earlier verification run). Pixel-level browser checks of the new statuses were not run.

**Earlier verification (2026-10-12, final pass):** `mvn -f backend/pom.xml test` — **70 tests, 0 failures, 0 errors**. Live end-to-end against MySQL/MariaDB: `bash tools/e2e_admin_check.sh` — **42/42 checks passed** (admin CRUD + role guards, the full citizen → admin → officer → citizen workflow, per-role notification scoping and read state, password recovery including single-use replay), and `MYSQL_CLI=/c/xampp/mysql/bin/mysql.exe bash tools/e2e_workflow_check.sh` — **passed**, ending with the complaint RESOLVED, `resolution_by`/`resolution_at` written and the citizen seeing that same state. Locale parity **1280/1280** with 0 missing, 0 untranslated and 0 UI strings lacking an English entry. `node --check` passes on every non-vendor JS file and on both dashboards' inline scripts.

Browser verification against the live database (DOM assertions via the in-app browser; screenshot capture was unavailable in this environment): the **admin** dashboard and the **officer** dashboard both render the real feed — bounded 5-row panel, badges from the server (17 unread system-wide for admin / 3 for the water officer), the complaint created and assigned moments earlier by the e2e run appearing at the top of both feeds, and **per-item "Mark as read" persisting** (`POST /api/notifications/read` → 200, badge 17→16, still 16 after a full reload). Read receipts are verifiable in `app_data.notification_reads` (`account_id`, `account_role`, `notification_id`, `read_at`). Test rows created by these checks were removed afterwards; the demo data is unchanged (9 departments, 5 staff accounts, 6 citizens).

## 10. Known limitations to keep visible

- Password reset can email a reset link, but delivery is opt-in and unconfigured by default; without `APP_SMTP_HOST` nothing is emailed, and no mode returns the token in an API response unless `APP_EXPOSE_RESET_TOKEN=true` is set deliberately on a local machine. Do not enable that flag on a shared or public deployment.
- `/api/complaints` is paged (`limit` default 200, maximum 500) and notification feeds are bounded server-side to the 100 most recently updated complaints. Text search still uses `LIKE '%text%'`, which cannot use an index.
- Analysis throughput is bounded by `APP_ANALYSIS_CONCURRENCY` (default 2 provider calls at a time) and there is no request batching; a large burst queues rather than speeding up. Similarity/recurrence compares only the most recent `APP_ANALYSIS_CANDIDATE_WINDOW` complaints, so a recurrence against a very old complaint is undercounted.
- The submission rate limiter and the reset throttle are per-instance and in memory: they do not span multiple backend instances. The claim-based queue itself is designed to be safe with several instances sharing one database, but only a single instance has been measured.
- AI *accuracy* was not measured: all pipeline numbers come from the deterministic mock provider, and the only real-provider test pointed it at an unreachable endpoint (the failure path). Classification quality still needs a manually reviewed sample.
- Reset throttling is in-process, so it does not span multiple backend instances.
- The public landing page may use illustrative sample complaint rows; clearly label them and never request private complaint lists without authentication.
- A health response indicates liveness, not complete database readiness or production readiness.
- The project is an academic prototype. Real deployment would require broader security, privacy, operational, and deployment work.

## 11. Change protocol for future AI editors

1. Read this file and the relevant authority documents: `docs/01_PRD.md`, `02_SRS.md`, `03_SDD.md`, `04_OOP_DESIGN.md`, `05_AI_INTEGRATION.md`, `06_TDD.md`, `07_PROJECT_RULES.md`, `08_FINAL_STRUCTURE_AND_WORKFLOW.md`, `09_MULTILINGUAL.md`, `10_TESTING_AND_RELEASE_REPORT.md`, `11_USER_MANUALS.md`, `12_API_REFERENCE.md`.
2. Inspect actual source before editing; this file can be stale.
3. Preserve working behavior and current architecture. Prefer the smallest complete fix over a rewrite.
4. Test the affected flow, plus relevant regression checks.
5. Update this context file in the same task if architecture, workflow, API, data, dependencies, setup, or known status changes.
6. Report actual changes, tests run, and any unverified behavior separately.
