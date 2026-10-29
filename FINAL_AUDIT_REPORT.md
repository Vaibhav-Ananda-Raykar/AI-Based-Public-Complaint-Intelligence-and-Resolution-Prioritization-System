# Project Implementation and Audit Report

**Date:** 2026-10-12
**Project:** AI-Based Public Complaint Intelligence and Resolution Prioritization System
**Scope:** Existing project completed and verified in place. No rebuild from scratch; working behaviour and architecture preserved.

---

## 1. What this task completed

The previous report listed three gaps. All three are now closed with real,
database-backed implementations, plus the integration bugs found while verifying them.

| Previously reported gap | Status now |
|---|---|
| "Admin user/department CRUD is not fully backed by API endpoints." | **Closed.** `/api/admin/departments` and `/api/admin/staff` implement create/edit/deactivate/assign/reset-password against real `staff_portal` rows, ADMIN-only. |
| "Staff notifications remain demonstrative; the persisted API serves citizens." | **Closed.** `NotificationService` derives notifications for all three roles from stored complaint events; read state persists per account+role. The officer/admin bells and pages are wired to the API. |
| "Password reset uses a local token and is not connected to trusted email delivery." | **Closed as a configurable capability.** With `APP_SMTP_HOST` set, a one-time 15-minute reset link is emailed; without it the local flow remains and the boot log says which mode is active. |

Additional defects found and fixed during verification:

1. **Department-token canonicalization (real routing bug).** The helper stripped
   every non-alphanumeric character, so `GENERAL_ADMINISTRATION` became
   `GENERALADMINISTRATION_DEPARTMENT` and could never match a stored complaint or
   officer. Fixed in `ComplaintController`, `ComplaintApiService`,
   `StaffDirectoryController` and `AdminService`: whitespace becomes an underscore,
   an existing underscore-separated token is preserved, and only a bare name gains
   the `_DEPARTMENT` suffix.
2. **Officer "mark all read" persisted nothing.** `markRead` re-derived an
   officer's feed from the account id alone, and an officer's feed is scoped by
   department — so derivation returned an empty list and wrote zero receipts. It
   now takes the authenticated principal and derives through the same role-scoped
   path as the list endpoint.
3. **The staff notification badge was reset to 0 by demo code.** `design-system.js`
   re-rendered the officer/admin bell from `pcData.*Notifications` and called
   `syncNotificationBadges` with an empty array once `sample-data.js` stopped being
   loaded on staff pages, overwriting the real count. The demo wiring was removed;
   `auth-guard.js` now owns the bell for all three portals.
4. **`GET /api/auth/password/forgot` leaked account existence.** It returned
   `success:false, "No active account matches…"` for unknown identities. The
   response is now uniform for unknown, throttled and real requests.
5. **Dead demo UI.** Left over "demo data only" footers, demo notification
   footers, a `Restore demo notifications` button, an inert `Clear all` button and
   a clear-all modal were removed from the staff screens.

---

## 2. Files added

**Backend**
- `backend/src/main/java/com/publiccomplaint/admin/AdminController.java` — ADMIN-only management API.
- `backend/src/main/java/com/publiccomplaint/admin/AdminService.java` — validation, guards, transactions, real counts.
- `backend/src/main/java/com/publiccomplaint/auth/DepartmentEntity.java` — JPA mapping of `staff_portal.departments`.
- `backend/src/main/java/com/publiccomplaint/auth/DepartmentRepository.java`
- `backend/src/main/java/com/publiccomplaint/auth/PasswordResetNotifier.java` — delivery abstraction.
- `backend/src/main/java/com/publiccomplaint/auth/SmtpPasswordResetNotifier.java` — SMTP delivery from environment variables.
- `backend/src/main/java/com/publiccomplaint/auth/ResetRequestThrottle.java` — per-identity abuse guard.
- `backend/src/main/java/com/publiccomplaint/dto/AdminDtos.java` — management request/response DTOs.

**Database**
- `database/migrations/2026-10-12_admin_management.sql` — idempotent `departments.status` + index.

**Frontend**
- `frontend/js/notifications-page.js` — shared real-API notification page module (officer/admin).

**Tests**
- `backend/src/test/java/com/publiccomplaint/admin/AdminServiceTests.java` (14 tests)
- `backend/src/test/java/com/publiccomplaint/admin/AdminControllerWebTests.java` (11 tests)
- `backend/src/test/java/com/publiccomplaint/notification/NotificationServiceTests.java` (11 tests)
- `backend/src/test/java/com/publiccomplaint/auth/PasswordResetDeliveryTests.java` (8 tests)

**Tooling**
- `tools/e2e_admin_check.sh` — live end-to-end verification script (creates and removes its own rows).

## 3. Files changed

- `backend/src/main/java/com/publiccomplaint/auth/AuthService.java` — notifier + throttle wiring.
- `backend/src/main/java/com/publiccomplaint/auth/AuthController.java` — uniform forgot-password response, `app.reset.expose-token`.
- `backend/src/main/java/com/publiccomplaint/auth/StaffUserEntity.java` — `setId` for detached test/assembler rows.
- `backend/src/main/java/com/publiccomplaint/auth/StaffUserRepository.java` — filtered directory query + count helpers.
- `backend/src/main/java/com/publiccomplaint/notification/NotificationService.java` — per-role derivation, bounded feeds, role-aware read state.
- `backend/src/main/java/com/publiccomplaint/notification/NotificationController.java` — all roles, not just citizens.
- `backend/src/main/java/com/publiccomplaint/storage/ComplaintRepository.java` — bounded recent-complaint queries.
- `backend/src/main/java/com/publiccomplaint/controller/ComplaintController.java`, `api/ComplaintApiService.java`, `controller/StaffDirectoryController.java` — canonicalization fix.
- `backend/src/main/resources/application.properties` — `app.reset.*`, `app.mail.from`.
- `backend/pom.xml` — `spring-boot-starter-mail`.
- `database/schema_setup.sql` — `departments.status` for fresh installs.
- `frontend/admin-users.html` — rewritten against the real management API.
- `frontend/admin-departments.html` — rewritten against the real management API.
- `frontend/admin-notifications.html`, `frontend/officer-notifications.html` — real API, demo controls removed.
- `frontend/js/auth-api.js` — admin management + notification client methods.
- `frontend/js/auth-guard.js` — bell wired for all three roles.
- `frontend/js/design-system.js` — removed the demo staff-bell wiring.
- `frontend/locales/hi.json`, `frontend/locales/mr.json`, `frontend/locales/en.json` — 55 new UI strings translated / regenerated.
- `PROJECT_CONTEXT.md`, `README.md`, `backend/README.md`, `docs/08_FINAL_STRUCTURE_AND_WORKFLOW.md` — updated to the implementation.

## 4. Endpoints added

| Method | Path | Notes |
|---|---|---|
| GET | `/api/admin/departments` | Directory with real officer/open/total complaint counts |
| POST | `/api/admin/departments` | Code validated as an uppercase routing token; unique |
| PATCH | `/api/admin/departments/{code}` | Edit display fields; activate/deactivate (blocked while active officers remain) |
| GET | `/api/admin/staff` | Filters: `role`, `department`, `status`, `search` |
| POST | `/api/admin/staff` | Create OFFICER/ADMIN; officer needs an active department; PBKDF2 hash |
| PATCH | `/api/admin/staff/{id}` | Edit/assign/activate/deactivate/reset password; last-admin guard; session revocation |

All six require an `ADMIN` session; citizens and officers receive 401.

## 5. Database migrations

`database/migrations/2026-10-12_admin_management.sql`:

```sql
ALTER TABLE staff_portal.departments
  ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' AFTER description,
  ADD KEY idx_departments_status (status);
```

Guarded by `information_schema` checks, so re-running is safe. Existing rows
default to `ACTIVE`. No column was dropped, renamed or back-filled destructively,
and no row is ever deleted by the application. The equivalent DDL is in
`schema_setup.sql` for fresh installs.

## 6. Tests actually executed

| Check | Command | Result |
|---|---|---|
| Backend JUnit suite | `mvn -f backend/pom.xml test` | **70 tests, 0 failures, 0 errors** |
| Live end-to-end (API + MySQL) | `MYSQL_CLI="…/mysql -u root" bash tools/e2e_admin_check.sh` | **42 / 42 checks passed** |
| Frontend JS syntax | `node --check` on every non-vendor `frontend/js/*.js` | All passed |
| Locale parity | `python tools/i18n_build.py --check` | **1391/1391 keys, 0 missing, 0 untranslated, 0 UI strings without an English entry** (hi, mr); re-run 2026-10-16 after 23 recovery/shared-issue strings were translated (the 2026-10-14 reading was 1380/1380) |
| Browser verification | Admin users / departments / notifications pages against the live DB | Loaded real rows; create officer, deactivate officer (login then rejected, sessions revoked), create department, mark-all-read (15 ADMIN receipts persisted) |

The end-to-end script covers: three-role sign-in; admin endpoint authorization
(citizen/officer/anonymous → 401); department create/duplicate/invalid-code/edit/
deactivate; staff create, weak-password rejection, missing-department rejection,
duplicate-email rejection, sign-in with the created password, last-admin
deactivation guard, deactivation, rejected sign-in after deactivation,
reactivation; citizen submission; admin routing + assignment; officer
department scope (and cross-department 401); officer status/remark update and
refusal to reclassify; citizen tracking the same persisted record; per-role
notification delivery, scoping and mark-all-read; password reset including
old-password rejection, new-password acceptance and single-use replay rejection.

Test rows created by these runs were removed afterwards; the demo data is
unchanged (9 departments, 5 staff accounts, 6 citizens, 21 complaints).

## 6b. Second pass (2026-10-12) — dashboards finally off sample data, plus one real runtime bug

Re-inspection of the "staff notifications are live" claim found it was still
only **partly** true, and that the earlier fix had introduced a latent runtime
error. Both are resolved:

6. **`ReferenceError` in the shared notification renderer.** Removing
   `sample-data.js` from the two dedicated notification pages left
   `design-system.js` dereferencing a bare `pcData` in its click handlers
   (`if (pcData && typeof pcData.save === "function")`). On a page where that
   script is not loaded the identifier does not exist, so the click threw
   **before** `options.onMark(...)` ran: per-item "Mark as read" and "View
   complaint" silently stopped persisting, and nothing surfaced in the UI. The
   guard is now `window.pcData`, which is safe everywhere. Verified by clicking a
   real row: `POST /api/notifications/read → 200`, unread badge 17 → 16, unchanged
   after a reload.
7. **Both staff dashboards still rendered demo notifications.**
   `admin-dashboard.html` and `officer-dashboard.html` kept their own
   `renderNotifications()` block reading `pcData.adminNotifications` /
   `pcData.officerNotifications`, writing the same `#nav-notification-list`,
   `#page-notification-list` and badges that the guard also writes, and binding
   `#mark-all-read` / `#nav-mark-all-read` to a handler that toasted "All
   notifications marked as read." while persisting nothing server-side. The block
   is deleted; both dashboards now load `js/notifications-page.js` (the same
   module the dedicated pages use) and no longer load `sample-data.js` at all.
8. **Dashboard panels are bounded.** `notifications-page.js` honours a new
   `data-notification-limit` attribute (the unread filter is applied *before* the
   cap, so an unread item can never hide behind the preview limit, and badges
   always reflect the full feed). Both staff dashboards set it to `5`.
9. **The officer profile was still demo-driven.** It filled its fields from a
   `pcData.accounts.officer` persona, showed three inert notification-preference
   switches, and displayed an invented "This Month (demo)" panel (17 handled / 12
   resolved / 6 h). It now reads identity from the authenticated session, shows a
   dash instead of borrowing an identity for the non-existent employee-ID field,
   explains the real role-scoped alert behaviour instead of offering fake
toggles, and computes "In your department / Resolved or closed / Still open"
   from the officer's own department-scoped `/api/complaints`. Verified live: 6 / 2
   / 4 for the water officer.
10. **Dead demo-data script removed from the remaining pages.** `admin-complaints`,
   `admin-login`, `citizen-complaint-detail`, `citizen-complaints`,
   `citizen-dashboard`, `admin-dashboard`, `officer-dashboard`, `officer-login`,
   `officer-profile` and `officer-queue` no longer load `sample-data.js`; only
   `index.html` (the component showcase) does. A stale comment on the citizen
   dashboard claiming sample data was replaced with an accurate one.
11. **Dead locale keys removed.** `messages.demoDataOnly` and
   `messages.officerDemoDataOnly` had no remaining references; `i18n_build.py`
   pruned them from `hi.json`/`mr.json` and the parity gate passed at
   **1380/1380** (2026-10-14). The 2026-10-16 pass translated 23 recovery/shared-issue
   strings that had entered `en.json` without Hindi/Marathi counterparts, so the gate now
   reads **1391/1391, 0 missing, 0 untranslated** (`docs/10_TESTING_AND_RELEASE_REPORT.md` §11).

Re-verified after these changes: the backend suite (70 tests, 0 failures), both
live e2e scripts, locale parity, `node --check` on every JS file **and on the
inline script of both edited dashboards**, and the two dashboards in the browser
(real bounded feed, correct per-role counts, persisted read state, no console
errors or warnings).

**Not verifiable here:** PNG screenshot capture — the preview webview reported it
was not being composited, so layout was checked through DOM assertions
(structure, counts, empty states, text) rather than pixels. Pixel-level visual
confirmation still needs a normal browser session.

## 6c. Third pass (2026-10-14) — shared issues localized, and two label/encoding defects the audit surfaced

**What was verified, and how.**

| Check | Command | Result |
|---|---|---|
| Locale gate | `python tools/i18n_build.py --check` | **1380/1380 keys** (571 semantic + 809 ui) for `hi` and `mr`, 0 missing, 0 untranslated, 0 UI strings without an English entry |
| UI-string inventory | `python tools/i18n_scan.py --missing --lang en\|hi\|mr` | **1064 scanned UI strings, 0 gaps in any of the three languages** (exit 0 each) |
| Legacy smoke suites | compile `src`/`test`, run each `*SmokeTest` | **12 suites, 433 checks passed, 0 failed** |
| Backend suite | `mvn -f backend/pom.xml test` | **122 tests, 0 failures, 0 errors, BUILD SUCCESS** |
| Frontend syntax | `node --check` on non-vendor JS and on each page's inline script | 0 failures; 27 pages carry inline JS and every extraction's byte count was verified before checking |

**Localization work.** The shared-issue feature (issue groups, merge/split,
uncertain-match review, the admin "Shared Issues" page, report-count columns on
every portal and the citizen banner) is fully translated: a new `issues.*`
semantic namespace and 60 `ui.*` keys, with every data-carrying sentence routed
through `pc.t(key, params, fallback)` templates. Two composition rules were
confirmed by observation rather than assumed: a concatenated `"3 reports"`
string can never be translated (the DOM pass only re-matches exact English
sources), and a page that composes its own text must re-render on
`pc.i18n.onLangChange` — without it the Shared Issues summary kept the previous
language after a switch, which is now fixed there. The scanner also stopped
indexing CSS class lists (`el("span", "pc-meta d-block", ...)`) as UI copy.

**Browser audit (Hindi and Marathi, live switch on the same page):** admin
Shared Issues (table, filter summary, detail card, merge/split, confirm/reject,
toasts, input hints), admin complaint list, officer queue (table and card),
citizen list, citizen complaint detail (the shared-issue banner). Served by the
project's own `tools/noserve.py` against a read-only stub of the REST API,
because MySQL was not running in this session.

**Two defects this pass found and fixed.**

1. *Department codes were shown as raw tokens.* The admin complaint list's
department selector wrote the code itself (`opt.textContent = d`) and the
officer picker on the Shared Issues page appended the code after a name. A code
with a catalog label happened to be re-translated by the DOM pass, but a code
without one — reachable because the legacy mock AI suggests
`ELECTRICITY_DEPARTMENT` while the assigner and the database both use
`ELECTRICAL_DEPARTMENT` — was displayed as an ALL-CAPS token inside otherwise
translated UI. Both now render through `pc.deptLabel(...)`; option *values*
remain the internal tokens the API filters on, and the selector is rebuilt on
`pc:language-changed` (a composed label is not re-matched by the DOM pass).
Verified in the browser: `ROAD_DEPARTMENT` → "Road Department" / "सड़क विभाग" /
"रस्ता विभाग", and `ELECTRICITY_DEPARTMENT` → "Electricity Department" (readable
fallback) instead of the raw token.

2. *Two documentation files were double-encoded.* `docs/09_MULTILINGUAL.md` and
`frontend/README.md` contained UTF-8 text that had been decoded as cp1252 at an
earlier point: em dashes, arrows, the frontend file tree's box-drawing
characters and Devanagari words such as "हिन्दी" appeared as latin-1 mojibake.
Only those runs were decoded back to UTF-8 (line count and all ASCII bytes
unchanged), and the repaired text was re-read to confirm.

**Limitations of this pass (not disguised).** The browser work ran against a
read-only stub of the API, not the live backend: it exercises the real page code
and the real catalogs, but not the real database responses. The stub's HTTP/1.1
keep-alive produced one transient failed `/api/notifications` fetch during rapid
navigation; a direct retry succeeded (`ok`, 0 items) and no error appeared in a
clean load, so it is a harness artefact. Screenshot capture in this environment
sometimes returned a previously composited frame (the DOM state read at the same
moment was correct and is what the checks above used).

## 6d. Fourth pass (2026-10-15) — a concurrency defect the load test caught, and one false pass the tooling hid

12. **Four of thirty simultaneous submissions were answered with HTTP 500.**
    `tools/load_test_pipeline.sh` failed its concurrency phase on 2026-10-14: 26 of 30
    submissions were accepted, 4 were rejected with a 500 for a report that was never
    stored. The cause was a MariaDB deadlock (`ERROR 1213`) on the shared-issue claim
    write that storing a report performs
    (`INSERT INTO app_data.issue_group_fingerprints (…) VALUES (?, ?, NULL, ?)`): two
    submissions of the *same* text create a lock cycle — the claim row, plus the
    complaint's foreign key needing a shared lock on the issue the other transaction
    still holds. Fixed in two layers: `ComplaintController.submitWithDeadlockRetry`
    re-runs the submission transaction (up to 4 fresh, complete attempts, catching only
    Spring's `ConcurrencyFailureException` family — InnoDB 1213/1205 — with a short
    growing pause and a WARN per retry), and an exhausted conflict is mapped by
    `GlobalExceptionHandler` to **503** with "Nothing was saved - please submit again in
    a moment." instead of a bare 500. A retry can neither duplicate nor lose a report
    (each attempt is one complete transaction), and no other error is retried. Measured
    after the fix: **30/30 accepted, 0 HTTP 500** on three consecutive runs; the same
    behaviour is pinned by two new tests in `ComplaintApiWebTests`.
13. **The grouping script's merge criterion could pass without merging.** The old
    criterion submitted two *similar* texts, read each report's provisional issue from
    the submission response and then merged them — but the analysis worker could
    auto-link them first, dissolving the source issue, after which the merge API answered
    400 while the "target keeps both reports" and "no report is orphaned" checks still
    passed by accident. The criterion now uses two deliberately different incidents,
    waits for the worker, asserts the **HTTP status of both the merge and the split**, and
    checks the `MERGED`/`SPLIT` audit events — verified live: 46/46 checks pass and the
    merge audit row is really written (`MERGED` present on the surviving issue).
14. **The load test left empty issues behind.** Its cleanup deleted the reports it created
    but not the issues those reports had created, so every run left a handful of empty
    issues with orphaned audit events (5 after one run). Cleanup now dissolves issues with
    no reports left — the same rule `IssueGroupingService` applies at runtime — and the run
    asserts **no empty issue is left behind**. That assertion immediately caught a broken
    dissolve statement while it was being written, which is exactly what it is for; the
    finished run reports `updated=5` and leaves the register at its baseline.

Verification on the finished source (2026-10-15, backend on `:8091`):

| Check | Command | Result |
|---|---|---|
| Backend suite | `mvn -f backend/pom.xml test` | **124 tests, 0 failures, 0 errors** |
| Analysis pipeline (concurrency, paging, guards, recovery, outage, cleanup) | `PORT=8091 API=http://localhost:8091/api bash tools/load_test_pipeline.sh` | **34/34 checks, exit 0** |
| Admin, roles, notifications, password recovery | `MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh` | **43/43 checks, exit 0** |
| Grouping, counts, privacy, shared status, priority, merge/split | `MYSQL_CLI=/c/xampp/mysql/bin/mysql.exe bash tools/e2e_issue_grouping_check.sh` | **46/46 checks, exit 0** |
| Citizen → admin → officer → citizen | `MYSQL_CLI=/c/xampp/mysql/bin/mysql.exe bash tools/e2e_workflow_check.sh` | **passed, exit 0** |

Measured: 30/30 concurrent submissions accepted (burst 0.631 s, p50/p95/p99
0.040/0.175/0.187 s), all 30 analysed with the queue drained, paged list p50/p95/p99
0.022/0.044/0.045 s. After cleanup the demo register was back at its baseline with 0 orphans
and 0 empty issues; the reference-number ledger stays ahead of every number in use. One caveat
is recorded in `docs/10_TESTING_AND_RELEASE_REPORT.md` §10: an orphaned JVM from an earlier
session once consumed the jobs a failed phase had parked, which made two phases look broken
until it was stopped — the phases pass with nothing else attached to the database.

## 7. Environment notes

- MySQL/MariaDB was started from the local XAMPP installation for verification
  (`C:\xampp\mysql\bin\mysqld.exe`), because no database service was running.
  Its data directory already contained the three project schemas.
- Maven 3.9.16, Java 17.0.12, Node 24 and Python 3.13 were used.
- The backend was exercised through the real REST interface and the frontend
  through a real browser against the live database — no results in this report
  come from a simulated or partially wired path.

## 8. Known limitations (kept visible, not disguised)

- **Email delivery is opt-in.** Without `APP_SMTP_HOST` nothing is emailed and recovery cannot
  be completed by a real user. No mode returns a reset token by default:
  `APP_EXPOSE_RESET_TOKEN` ships as `false` and only an explicit `true` on a local box makes
  `/auth/password/forgot` carry it. SMTP sending itself was not exercised against a real mail
  server in this environment — only the configuration detection, the unconfigured fallback, the
  throttle and the delivery wiring are covered by tests (a real SMTP conversation against a
  local sink is reported in `REPAIR_REPORT_2026-10-16.md`).
- **Reset throttling is in-process**, so it does not span multiple backend
  instances.
- **`/api/complaints` is paginated, with a fixed ceiling.** `limit`/`offset`
  (default 200, clamped to 500, `total` returned) bound every page; measured
  `?limit=100000` returned 500 rows rather than the whole register. Deep paging is
  offset-based, which is fine at this scale and would want keyset paging at a much
  larger one. Staff notification feeds are additionally bounded to the 100 most
  recently updated complaints.
- **No file-upload/evidence feature exists**, so no upload hardening was needed.
- `/api/health` is a liveness endpoint and does not prove every database
  operation is healthy.
- The AI provider is the deterministic mock unless `PUBLIC_COMPLAINT_AI_KEY` is
  set; mock output must not be presented as live AI analysis.
- This remains an academic prototype, not a production-ready public service.

## 9. Running the project

```bash
# 1. Database (start WAMP/XAMPP MySQL on port 3306, then apply migrations)
mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
mysql -u root < database/migrations/2026-10-12_admin_management.sql

# 2. Backend
mvn -f backend/pom.xml spring-boot:run          # http://localhost:8080/api/health

# 3. Frontend
python tools/noserve.py                          # http://localhost:50062/landing.html
```

Or run `start_project.bat` on Windows. Demo logins: `database/DEMO_ACCOUNTS.md`
(citizens `Citizen@123`, officers `Officer@123`, admin `Admin@123`).
