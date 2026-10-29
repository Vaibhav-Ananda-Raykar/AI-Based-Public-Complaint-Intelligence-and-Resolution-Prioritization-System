# Final Project Structure & Workflow

## Purpose
This document describes the implemented final web application. It supersedes older planned/demo-only descriptions where they conflict with the current code.

**Verification snapshot (2026-10-11).** The 12 plain-Java smoke-test suites were compiled and run: **431 checks passed**. All non-vendor frontend JavaScript passed `node --check`; all 28 HTML pages returned HTTP 200 and their local script/style/image references resolve; localization parity passed with the key count current at that time (two dead demo keys were pruned later). **Current figures (2026-10-16): the backend Maven suite is 164 tests, 0 failures, 0 errors, 0 skipped, and the parity gate reports 1391/1391 keys, 0 missing, 0 untranslated — see the 2026-10-16 entries below and `docs/09_MULTILINGUAL.md`.** See `docs/09_MULTILINGUAL.md` for localization architecture.

**Verification snapshot (2026-10-14, shared issues + localization).** The shared-issue
feature (issue groups, merge/split, uncertain-match review, the admin "Shared Issues"
page and the report-count columns on the other portals) is fully localized: the
`issues.*` semantic namespace and the 60 new `ui.*` keys found in the new page were
translated into Hindi and Marathi, the composed sentences now go through `pc.t`
templates with `pc.i18n.onLangChange` re-rendering, and the gate reports **1380/1380
keys, 0 missing, 0 untranslated, 0 UI strings without an English entry** (the
2026-10-14 reading; the 2026-10-16 pass added 23 recovery/shared-issue translations and the
gate now reads **1391/1391**, see below). The 12
plain-Java smoke suites pass (**433 checks, 0 failed**), the backend Maven suite passes
(**122 tests, 0 failures, 0 errors**), and every non-vendor JS file plus each touched
page's inline script passes `node --check`. Browser audit of the new/changed pages in
Hindi and Marathi (including a live language switch) is recorded in
`docs/09_MULTILINGUAL.md` §4.

**Feature completion (2026-10-12).**

- **Admin administration is now real.** `GET/POST /api/admin/departments`,
  `PATCH /api/admin/departments/{code}`, `GET/POST /api/admin/staff` and
  `PATCH /api/admin/staff/{id}` persist to `staff_portal` and back the
  Departments and Department Users screens. Every call is `ADMIN`-only.
  Deactivation replaces deletion so complaints, remarks, resolutions and officer
  assignments keep their references; a department with active officers and the
  last active administrator cannot be deactivated; deactivating an account or
  changing its password revokes that account's sessions.
- **Staff notifications are persisted.** `NotificationService` derives items for
  all three roles from stored complaint events (submission, analysis, routing,
  assignment, status, resolution, remarks): a citizen sees their own complaints,
  an officer their department's work plus what is assigned to them, an admin the
  system-wide queue. Read state lives in `app_data.notification_reads` keyed by
  account+role, and the bell, the badge and all three notification pages are
  wired to the real API. Staff feeds are bounded to the 100 most recently
  updated complaints.
- **Password recovery can send email.** With `APP_SMTP_HOST` set, `/api/auth/password/forgot`
  emails a one-time 15-minute reset link; without it the local token flow stays
  available and the boot log says which mode is active. Requests are throttled
  per identity, the response is uniform (it cannot be used to enumerate
  accounts), and only a SHA-256 hash of the token is stored.
- **Department-token bug fixed.** The canonicalization helper stripped every
  non-alphanumeric character, so `GENERAL_ADMINISTRATION` became
  `GENERALADMINISTRATION_DEPARTMENT` and never matched a stored complaint. It now
  preserves an existing underscore-separated token and only suffixes a bare name.
- **Demo fixtures removed from staff screens.** The `sample-data.js` staff
  notification bells and the "demo data only" footers are gone; `design-system.js`
  no longer overwrites the staff badge from sample data (it was resetting the
  badge to 0 right after the real data loaded).

**Feature completion (2026-10-12, asynchronous analysis pipeline).**

- **Submission is persist-first.** `POST /api/complaints` now validates, stores the
  complaint (`status = PENDING_ANALYSIS`) and enqueues its analysis job in **one
  transaction**, then answers `201 {complaints:[…], analysisStatus:"PENDING_ANALYSIS"}`.
  The AI provider is never called from the request path, so a slow, rate-limited or
  unreachable provider can no longer hold a request open or lose a submission.
- **The queue is the database.** `app_data.complaint_analysis_jobs` holds one row per
  complaint (primary key on `complaint_id`, so enqueueing is idempotent). `AnalysisWorker`
  claims with a conditional `UPDATE` (no `FOR UPDATE SKIP LOCKED` on MariaDB 10.4), keeps a
  lease per claim, requeues expired leases and every `PROCESSING` row at startup, retries with
  jittered exponential backoff, and on exhausted retries sets the job to `FAILED` and the
  complaint to `REVIEW_REQUIRED` — no invented category or priority, and the complaint stays
  trackable throughout.
- **Reference numbers are allocated atomically.** `app_data.complaint_number_seq`
  (`AUTO_INCREMENT`, seeded from the highest existing `CMP-` number) replaces the previous
  `MAX(id) + 1`, which produced duplicate references when two citizens submitted at the same
  instant.
- **Reads are bounded.** `GET /api/complaints` is paged (`limit` default 200 / max 500,
  `offset`, `total` in the response), the citizen notification feed is bounded like the staff
  feeds, and `/complaints/{id}/similar` compares only the most recent
  `APP_SIMILARITY_CANDIDATE_WINDOW` complaints instead of loading the whole register.
- **Requests are bounded before a controller runs.** `RequestGuardFilter` answers oversized
  bodies with **413** and a per-caller submission burst with **429**; Hikari and Tomcat pool
  sizes are explicit instead of defaults. `GET /api/admin/analysis/queue` exposes the real
  backlog (pending/processing/completed/failed) and the provider in use.
- **Migration required.** `database/migrations/2026-10-13_async_analysis_pipeline.sql` adds
  the queue table, the counter and two sort indexes (`created_at`, `updated_at`). It is
  additive and idempotent. The measured behaviour, throughput and limits are in
  `docs/13_PERFORMANCE_AND_RELIABILITY.md`.

**Verification snapshot (2026-10-13, asynchronous pipeline pass, re-run after the last
change to the submission path).** Backend JUnit suite: **92 tests, 0 failures**;
`bash tools/load_test_pipeline.sh` **33/33 checks passed, exit 0** (30 concurrent
submissions, restart recovery, AI-provider outage, 413/429 guards, paging, cleanup);
`MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh`
**42/42 checks passed, exit 0** on the same build. The 2026-10-12 run of the same two
scripts passed 32/32 and 41/41.

**Verification snapshot (2026-10-12, earlier pass).** Backend JUnit suite: **70 tests, 0 failures**
(`mvn -f backend/pom.xml test`). Live end-to-end run against MySQL/MariaDB:
**42/42 checks passed** (`bash tools/e2e_admin_check.sh`) covering admin CRUD and
role guards, the full citizen → admin → officer → citizen workflow, notification
scoping and read state, and password recovery including token replay. Locale
parity: **1280/1280 keys, 0 missing, 0 untranslated** in Hindi/Marathi (that pass's
reading; the current gate reads **1391/1391**). Maven
**is** available in the verification environment, so the suite above was run in
place rather than quoted from an earlier run. The full workflow script
`tools/e2e_workflow_check.sh` also passes end to end (citizen submits → admin
routes and assigns → officer works the complaint → citizen tracks the same row →
officer resolves; the database shows `RESOLVED` with `resolution_by`/`resolution_at`
and the citizen reads that same state). The admin users, departments and
notification screens were exercised in a browser against the live database
(create officer, deactivate officer, create department, mark-all-read).

**Second pass (2026-10-12) — staff dashboards taken off sample data.**

- `admin-dashboard.html` and `officer-dashboard.html` still carried their own
  `renderNotifications()` block reading `pcData.adminNotifications` /
  `pcData.officerNotifications` into the same elements the guard also writes, and
  bound "Mark all read" to a handler that toasted success while persisting
  nothing. The block is deleted; both dashboards load `js/notifications-page.js`
  (the module the dedicated notification pages use) and no longer load
  `sample-data.js` at all.
- **Runtime bug fixed:** `design-system.js` guard `pcData` with a bare identifier,
  which throws `ReferenceError` on pages where `sample-data.js` is not loaded —
  the throw happened *before* `options.onMark(...)`, so per-item "Mark as read"
  silently stopped persisting. It is now `window.pcData`.
- Dashboard panels are bounded: `notifications-page.js` honours
  `data-notification-limit` (unread filter applied before the cap; badges always
  count the full feed), server-side feeds remain capped at the 100 most recently
  updated complaints, and the unread badge is the only count shown anywhere.
- `messages.demoDataOnly` / `messages.officerDemoDataOnly` were unused and have
  been pruned from all catalogs.
- **The officer profile is no longer demo-driven.** It read a `pcData.accounts.officer`
  persona, offered three inert notification-preference switches and displayed an
  invented "This Month (demo)" panel. It now takes identity from the authenticated
  session and computes its workload from the officer's own department-scoped
  `/api/complaints` (verified live: 6 in department / 2 resolved / 4 open).
- **`sample-data.js` is now loaded only by `index.html`**, the component showcase.
  Seven pages that included it without ever reading it no longer load it, and the
  stale "static sample data" comment on the citizen dashboard was corrected
  (that page has read the live API all along).

**Unverified in this environment:** PNG screenshot capture. The preview webview
reported it was not being composited, so the dashboards were checked through DOM
assertions (real bounded feed, per-role counts, persisted read state, no console
errors) rather than pixel comparison. Pixel-level layout confirmation still needs
a normal browser session.

**Maintenance update (2026-10-11).** Authorization hardening restricts officers to status, staff remarks, and resolution changes; admin-only category, priority, department-routing, and officer-assignment changes are rejected for officers. Comment reads enforce citizen ownership and officer department scope; only citizens can create citizen comments. Staff remark/resolution attribution comes from the authenticated account, not client-supplied display names. The frontend comment API now reads the actual `comments` response field. The public showcase no longer requests the authenticated complaint list anonymously. The Windows launcher expects WAMP/MySQL to be started first instead of assuming XAMPP.

## Architecture
```text
Static HTML/CSS/JS Frontend
          |
          | HTTP/JSON + Bearer session token
          v
Spring Boot REST API
  +-- AuthController -> AuthService -> AccountService
  |                      +-> citizen/staff repositories
  |                      +-> session + password-reset repositories
  |                      +-> PasswordResetNotifier (SMTP when configured)
  |                      +-> ResetRequestThrottle
  +-- ComplaintController -> ComplaintApiService -> ComplaintManager
  |                                            +-> validation
  |                                            +-> AIAnalyzer -> AIProvider (online/mock)
  |                                            +-> DepartmentAssigner
  |                                            +-> SimilarityDetector
  |                                            +-> RuleBasedPriority
  |                                            +-> MysqlComplaintStore / JPA repositories
  +-- StaffDirectoryController -> active officer directory
  +-- AdminController -> AdminService -> departments + staff_users (ADMIN only)
  +-- NotificationController -> NotificationService -> per-role derived feed
  |                                             +-> persisted read receipts
          |
          v
MySQL/MariaDB: citizen_portal + staff_portal + app_data
```

## Main Modules
- `frontend/`: citizen, officer and admin portals.
- `src/`: original Java domain/AI/priority/service modules retained and tested.
- `backend/`: Spring Boot REST integration and persistence.
- `database/`: fresh-install and migration SQL.
- `docs/`: requirements, design, testing, AI and final structure documentation.

## Authentication
1. Registration validates the citizen form.
2. `POST /api/auth/register` creates a `CITIZEN` user with PBKDF2-HMAC-SHA256 password hashing.
3. Login accepts email or mobile plus password.
4. A random session token is generated; only its SHA-256 hash is stored in `auth_sessions`.
5. Frontend stores the token in local storage and sends `Authorization: Bearer <token>`.
6. Complaint APIs require authentication. Citizens can list their own complaints; officers/admins can access the operational complaint list.

## Complaint Submission
```text
Citizen UI
 -> POST /api/complaints
 -> Authentication
 -> ComplaintManager
 -> Validation
 -> AI analysis
 -> deterministic department assignment
 -> similarity/recurrence
 -> Java priority calculation
 -> MySQL complaints row
 -> JSON response
 -> result UI
```

## Complaint History
The citizen history page requests `/api/complaints`. The backend scopes results to the authenticated citizen. Search and filters are performed against MySQL.

## Complaint Detail
The detail page requests `/api/complaints/{id}`. Citizen ownership is checked by the backend before returning the record.

## Dashboard
`/api/complaints/stats` calculates totals and grouped counts from database rows. The landing page remains public and uses aggregate statistics plus explicitly labelled illustrative complaint rows; it does not request the authenticated complaint list anonymously. Authenticated portal pages use live complaint data where integrated.

## Similarity
`GET /api/complaints/{id}/similar` uses the existing similarity detector and reports **Similar complaints detected**. It never labels a match as a confirmed duplicate.

## Database
### Tables
- `citizen_portal.citizen_users` — citizen accounts.
- `staff_portal.staff_users` — officer and admin accounts.
- `staff_portal.auth_sessions` — expiring sessions; only token hashes are stored.
- `staff_portal.password_reset_tokens` — one-time, expiring reset-token hashes.
- `app_data.complaints` — complaint, analysis, priority, assignment, and resolution fields.
- `app_data.complaint_comments` — citizen comments.
- `app_data.complaint_remarks` — staff remarks.
- `staff_portal.departments` — department directory (routing codes + `status`); deactivated, never deleted.
- `staff_portal.demo_password_overrides` — user-chosen password for a demo account, so the startup self-heal does not revert it.
- `app_data.notification_reads` — notification read receipts per account+role.

### Fresh installation
Run `database/schema_setup.sql`.

### Existing installation
Back up the database first, then apply the incremental migrations in order —
both are idempotent:

```bash
mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
mysql -u root < database/migrations/2026-10-12_admin_management.sql
```

`2026-10-12_admin_management.sql` adds `staff_portal.departments.status`
(`ACTIVE` | `INACTIVE`) plus its index; existing rows default to `ACTIVE`, so no
data changes are needed and the department directory keeps working. Only use
`database/schema_setup.sql` when a full rebuild is intended: it recreates the
three schemas and can destroy existing data.

## Authentication and roles

Password recovery issues a one-time reset token. Only a SHA-256 token hash is
stored, exactly one token per account can be outstanding, tokens expire after 15
minutes and are single-use, a successful reset revokes that account's sessions,
and requests are throttled per identity. When `APP_SMTP_HOST` is configured the
token is emailed as a reset link; the token is never returned in an API response
in either mode, because `APP_EXPOSE_RESET_TOKEN` ships as `false` and only an
explicit `true` on a local box with no SMTP makes `/auth/password/forgot` carry
it. Recovery by emailed 6-digit code exists as an opt-in
(`APP_RESET_OTP_ENABLED=true`) and is off unless a deployment asks for it.

Officer complaint list, detail, and similar requests are restricted to the officer's configured department. Officers may update status, add staff remarks, and record resolution details, but cannot change classification, priority, department routing, or officer assignment. Citizen comment reads are ownership-scoped; only citizens can create citizen comments. The admin officer-assignment picker uses active staff records.

Department and staff-account administration is real: `/api/admin` (ADMIN only)
backs both screens against `staff_portal` rows, deactivates instead of deleting,
prevents stranding live work (a department with active officers, the last active
administrator), and revokes sessions when an account is deactivated or its
password changes.

Notifications are real for all three roles: derived from stored complaint
events, scoped server-side, and with read state persisted per account+role in
`app_data.notification_reads`.

## AI
If `PUBLIC_COMPLAINT_AI_KEY` is configured, the online provider is used. Otherwise the deterministic mock provider keeps the complete workflow runnable for development/testing. Java remains responsible for validation, department mapping and final priority calculation.

## Configuration
- `DB_URL`
- `DB_USERNAME`
- `DB_PASSWORD`
- `DB_CONNECTION_TIMEOUT`
- `PUBLIC_COMPLAINT_AI_KEY`
- `APP_CORS_ALLOWED_ORIGINS`
- `SERVER_PORT`
- `APP_ANALYSIS_ENABLED`, `APP_ANALYSIS_CONCURRENCY`, `APP_ANALYSIS_POLL_INTERVAL_MS`,
  `APP_ANALYSIS_MAX_ATTEMPTS`, `APP_ANALYSIS_BASE_BACKOFF_MS`, `APP_ANALYSIS_MAX_BACKOFF_MS`,
  `APP_ANALYSIS_LEASE_MS`, `APP_ANALYSIS_CANDIDATE_WINDOW` (analysis worker)
- `APP_SUBMISSIONS_PER_MINUTE`, `APP_MAX_BODY_BYTES` (request guards)
- `DB_POOL_MAX`, `DB_POOL_MIN_IDLE`, `SERVER_MAX_THREADS` (resource bounds)

The full table, with defaults, is in `backend/README.md` and `docs/12_API_REFERENCE.md`.

## Running
1. Start WAMP MySQL/MariaDB.
2. Fresh install: run `database/schema_setup.sql` (back up an existing installation first — the script rebuilds the three schemas from scratch). Existing install: apply `database/migrations/*.sql` in order (idempotent, additive) — including `2026-10-13_async_analysis_pipeline.sql`, which the analysis worker needs. **Back up before any schema change:** `database/export/README.md` documents the dump/restore procedure and which schemas/tables (now including `app_data.complaint_analysis_jobs` and `app_data.complaint_number_seq`) must be included.
3. Configure environment variables if defaults are not suitable.
4. Build/run the Spring Boot application from `backend/`.
5. Serve `frontend/` using a static HTTP server; do not open the HTML files through `file://` when testing API calls.

## Localization

The interface is available in **English, Hindi and Marathi**. Catalog files live in `frontend/locales/`
(`en.json` is generated by `tools/i18n_build.py` from `_en_semantic.json` + a scan of the HTML/inline JS;
`hi.json` / `mr.json` are the translations). `frontend/js/i18n.js` loads all three catalogs, runs a DOM
pass over `data-i18n` nodes and exposes `pc.t(key, params, fallback)`, `pc.i18n.label(kind, token)` for
canonical API tokens and `pc.i18n.onLangChange(fn)` for text composed in script. The selected language
persists across reloads and one switch re-renders every page. `python tools/i18n_build.py --check` is a
parity gate: it fails if any key is missing or untranslated in either language. Full details and the
verification log are in `docs/09_MULTILINGUAL.md`.

## Final source of truth
The database is the persistent source of truth for accounts, departments, complaints and notification read state. `frontend/js/sample-data.js` is retained only for the public showcase on the landing page, whose rows are explicitly labelled as illustrative; it is not used by any portal screen, authentication or complaint submission. Citizen pages, the officer queue/dashboard/detail, the admin complaint table, the admin department and user screens, and all three notification bells/pages read live rows from the REST API.

**Verification snapshot (2026-10-16, full audit + usability pass).** Two portal-consistency
defects were found by auditing the live pages rather than the code alone:

* **The notification panel is one implementation, capped on every dashboard.** The admin and
  officer dashboards loaded the shared `js/notifications-page.js` module with
  `data-notification-limit="5"` (a bounded preview), but the citizen dashboard rendered the whole
  feed inline and `citizen-notifications.html` carried a second copy of the same renderer. Both
  citizen pages now load the shared module: the dashboard is a 5-row preview (47 → 5 rows,
  10 052 px → 1 049 px for the demo citizen) and the complete, filterable feed lives on
  `citizen-notifications.html`. Unread badges still count the whole feed, never the preview.
* **The officer sidebar is identical on every page.** `officer-complaint-detail.html` was the
  only officer page without the `Sign out` sidebar entry (5 links vs 6), a difference present in
  the 2026-10-12 release too; it now matches the other four pages, so the officer portal reports
  one consistent navigation (6 entries) and the navigation check is fully green (77/77 checks).

Also in this pass: 23 recovery/shared-issue UI strings gained Hindi and Marathi translations
(the parity gate had been failing at 1368/1391) and the backend suite was re-run at
**164 tests, 0 failures**. Details and exact commands: `docs/10_TESTING_AND_RELEASE_REPORT.md` §11.
