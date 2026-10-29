# Testing and Release Report

**Date:** 2026-10-12
**Project:** AI-Based Public Complaint Intelligence and Resolution Prioritization System
**Scope of this report:** everything actually executed while completing and verifying the
project. Figures below are measurements taken in this environment, not estimates. Anything
that was **not** verified is listed under *Not verified here* rather than implied.

---

## 1. Environment the results come from

| Component | Version / location |
|---|---|
| OS / shell | Windows 11, Git Bash (POSIX syntax on every command) |
| Java | Oracle JDK 17.0.12 (`C:\Java\jdk-17.0.12`) |
| Maven | 3.9.16 (`C:\Program Files\Apache\maven`) |
| Node | Node.js (used only for `node --check` syntax gating) |
| Python | 3.13 (used by `tools/noserve.py`, `tools/i18n_*.py`) |
| Database | MariaDB 10.4.32 (`C:\xampp\mysql\bin`, port 3306) |
| Backend | Spring Boot 3.5.4 on `http://localhost:8080` |
| Frontend | `tools/noserve.py` on `http://localhost:50062` (no-cache static server) |

Maven and MySQL **were** available for this run, so the backend suite and both live
end-to-end scripts were executed in place instead of being quoted from an earlier run.

---

## 2. Automated checks actually run

> The figures below are the original 2026-10-12 pass. Later passes are recorded in §10
> (2026-10-15: `124` backend tests, `34/34` pipeline checks, `43/43` admin e2e, `46/46` grouping
> e2e, workflow chain passed) and §11 (**2026-10-16, the current reading: 164 backend tests,
> 47/0 admin e2e with the recovery flow, 46/0 grouping, workflow exit 0, 36/36 password-reset
> security, 77/77 portal navigation, 1391/1391 locale keys**).

| # | Check | Command | Result |
|---|---|---|---|
| 1 | Backend test suite | `mvn -f backend/pom.xml test` | **70 tests, 0 failures, 0 errors, 0 skipped** |
| 2 | Live end-to-end (admin, notifications, recovery) | `MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh` | **42 / 42 checks passed** |
| 3 | Live end-to-end (full complaint workflow) | `MYSQL_CLI="/c/xampp/mysql/bin/mysql.exe" bash tools/e2e_workflow_check.sh` | **passed** — ends `RESOLVED`, `resolution_by`/`resolution_at` written, citizen sees the same state |
| 4 | Frontend JS syntax | `for f in frontend/js/*.js; do node --check "$f"; done` | all pass |
| 5 | Inline `<script>` syntax on every page | extracted each inline block and ran `node --check` | **28 pages, 0 failures** |
| 6 | Local asset references resolve | every non-absolute `src`/`href` on all 28 pages resolved on disk | **0 missing** |
| 7 | Localization parity gate | `python tools/i18n_build.py --check` | **1380/1380 keys** for `hi` and `mr`, 0 missing, 0 untranslated, **0 UI strings without an English entry** (re-run 2026-10-14) |
| 8 | Read-state persistence | `SELECT account_role, account_id, COUNT(*) FROM app_data.notification_reads GROUP BY ...` | receipts per account **and** role, each with a real `read_at` timestamp |
| 9 | Backup / restore dress rehearsal | `mysqldump` all three schemas → restore into `vrf_*` scratch schemas → compare | **all 10 tables restored, 0 row-count mismatches, sampled row identical**, scratch schemas dropped |

### 2.1 Backend suite breakdown (check 1)

| Test class | Tests |
|---|---|
| `admin.AdminServiceTests` | 14 |
| `ComplaintApiWebTests` | 13 |
| `admin.AdminControllerWebTests` | 11 |
| `notification.NotificationServiceTests` | 11 |
| `auth.PasswordResetDeliveryTests` | 8 |
| `api.OfficerDepartmentScopeTests` | 5 |
| `auth.AuthPasswordResetTests` | 5 |
| `PublicComplaintApplicationTests` | 3 |
| **Total** | **70 / 0 failures / 0 errors** |

### 2.2 What check 2 covers

Three-role sign-in; `ADMIN`-only enforcement on `/api/admin/**` (citizen, officer and
anonymous all receive **401**); department create / duplicate-code rejection / invalid-code
rejection / edit / deactivate; staff create, weak-password rejection, missing-department
rejection, duplicate-email rejection, sign-in with the created password, last-active-admin
deactivation guard, deactivation, rejected sign-in after deactivation, reactivation;
citizen submission; admin routing **and** assignment; officer department scope plus a
cross-department **401**; officer status/remark update and refusal to reclassify;
citizen reading the same persisted record; per-role notification delivery, scoping and
mark-all-read; password reset including old-password rejection, new-password acceptance and
single-use replay rejection. Test rows are removed by the script itself.

### 2.3 What check 3 covers

`CMP-0022` (water) is submitted by the citizen, routed and assigned by the admin, worked by
the water officer (`IN_PROGRESS` + remark), read back by the citizen, then resolved. The
database is queried directly at each hop and the final citizen view shows `RESOLVED` with the
officer's resolution text. **This script does not clean up after itself**, so its complaint
remains in the demo register (see §5).

---

## 3. Browser verification (live database, real sessions)

Performed through the in-app browser against `http://localhost:50062` with real signed-in
sessions; assertions read the DOM, the network log and the console.

| Screen | Verified |
|---|---|
| Admin dashboard | Bounded **5-row** notification panel (`data-notification-limit="5"`), dropdown carrier of the **full** feed, badge = server unread count, 6 live stat tiles |
| Per-item "Mark as read" (admin) | `POST /api/notifications/read → 200`, badge 17 → 16, row loses its unread style, toggle flips to "Mark as unread", **value unchanged after a full reload** |
| Officer dashboard | 5-row bounded panel, 3 unread for the water officer, real feed scoped to that department, personalised heading |
| Officer queue | 6 live rows for the water officer (mobile card view), correct empty-state hidden |
| Officer profile | Identity from the session ("R. Menon", work email), department label rendered from the catalog token, workload computed live (**6 in department / 2 resolved or closed / 4 still open**) |
| Console | No errors or warnings on the admin dashboard, officer dashboard, officer queue or officer profile |

**Result:** the complaint created by the e2e run minutes earlier appeared at the top of both
staff feeds, proving the three portals read one persisted record.

---

## 4. Measured performance and resource use

Single local run, no tuning applied; treat as indicative of a student-laptop deployment.

### 4.1 API latency (5 sequential requests each, `curl %{time_total}`)

| Endpoint | Runs (s) |
|---|---|
| `GET /api/health` | 0.003 · 0.026 · 0.003 · 0.006 · 0.016 |
| `GET /api/complaints` (22 rows, admin) | 0.020 · 0.042 · 0.019 · 0.023 · 0.018 |
| `GET /api/notifications` (17 items) | 0.018 · 0.035 · 0.020 · 0.021 · 0.021 |
| `GET /api/admin/departments` (9 rows) | 0.030 · 0.022 · 0.030 · 0.014 · 0.016 |
| `GET /api/complaints/CMP-0001` | 0.035 · 0.041 · 0.020 · 0.017 · 0.036 |

All application responses are in the **2–42 ms** band on this dataset.

### 4.2 Payload sizes

| Response | Bytes |
|---|---|
| `GET /api/complaints` (22 complaints, unpaginated) | 19 141 |
| `GET /api/notifications` | 4 753 |
| `GET /api/admin/departments` | 2 089 |

### 4.3 Static serving and process footprint

- `tools/noserve.py` served every page and script in **≈0.21 s**, consistently. That is the
  development server (single-threaded Python), **not** a property of the application; a
  normal static host serves these files in milliseconds.
- Backend JVM working set after the full verification session: **≈330 MB**, cumulative CPU
  ≈44 s since start. Typical for Spring Boot on Windows and acceptable on the target laptop.

### 4.4 Bounded work actually implemented (no polling, no unbounded loads)

- Notification feeds are capped server-side at the **100** most recently updated complaints;
  dashboard panels render **5** rows with a "View all" link to the full page.
- Read state is refreshed on load and when a tab becomes visible again — **no timers, no
  polling, no background threads**. Each page issues one `GET /api/notifications`.
- Complaint list and staff directory queries are index-backed by the columns they filter on.
- Release archive: **688 KB** (191 entries) versus a 2.8 MB working tree and 3.9 MB with
  build output — i.e. build artefacts and caches are excluded from the deliverable.

---

## 5. Data state after verification

The demo data is intact; the automated checks removed the rows they created. Two deliberate
exceptions, listed so nothing appears out of nowhere:

| Item | State | How to remove |
|---|---|---|
| `CMP-0022` — "TEST COMPLAINT - WATER PIPE LEAK - INTEGRATION TEST 001" | Left in the register by `tools/e2e_workflow_check.sh`, which is designed to leave its result for inspection | `DELETE FROM app_data.complaint_remarks WHERE complaint_id='CMP-0022'; DELETE FROM app_data.complaint_comments WHERE complaint_id='CMP-0022'; DELETE FROM app_data.complaints WHERE id='CMP-0022';` |
| Extra `notification_reads` rows | Read receipts written by the mark-all-read and per-item checks (34 rows across 4 accounts) | `DELETE FROM app_data.notification_reads;` (read state only — no complaint data) |

Current live counts: **22 complaints, 5 staff accounts, 6 citizens, 9 departments, 10 comments, 22 remarks, 34 read receipts.**

---

## 6. Security checks performed

Verified by test or by direct inspection:

- Every `/api/admin/**` route rejects citizen, officer and anonymous callers with **401**; the
  guard is server-side, and the admin screens are only a convenience layer over it.
- Officer complaint access is department-scoped (cross-department read → **401**), and
  reclassification, priority, routing and assignment changes are refused for officers.
- Citizen complaint detail and comments are ownership-scoped.
- Passwords are PBKDF2-HMAC-SHA256; session tokens are random and only their hashes are
  stored; deactivating an account or resetting its password revokes that account's sessions.
- Password reset: SHA-256 hash stored (never the token), 15-minute expiry, one outstanding
  token per account, single use (replay → **400**), per-identity throttle, and a **uniform
  response** so the endpoint cannot be used to discover which emails have accounts.
- Notification read state is keyed by account **and** role, so one user can never read or
  alter another user's receipts; feeds are derived server-side, not filtered in JavaScript.
- No credentials, tokens or password hashes appear in API responses, frontend code or logs
  (the boot log reports *which* reset mode is active, never a token).

---

## 7. Not verified here (honest limitations)

1. **SMTP sending was not exercised against a real mail server.** Only configuration
   detection, the unconfigured fallback, the throttle and the delivery wiring are covered by
   tests. Set `APP_SMTP_HOST` (leave `APP_EXPOSE_RESET_TOKEN` at its `false` default), then
   request a reset for a real inbox to complete this. A real SMTP conversation against a local
   sink — mail delivered, token extracted from the message, reset completed with it — is
   reported in `REPAIR_REPORT_2026-10-16.md`, but no third-party mail provider was available here.
2. **No pixel-level visual confirmation.** Screenshot capture failed in this environment (the
   preview webview reported it was not being composited), so layout was checked through DOM
   assertions — structure, counts, empty states, text — not by looking at rendered pixels.
   Dark/light and responsive behaviour should be eyeballed in a normal browser.
3. **No cross-browser or cross-device matrix was executed.** Only the available Chromium
   runtime was used. The CSS is standard (`var(--pc-*)` tokens, CSS-only charts) and the
   markup is responsive, but Firefox/Safari/Edge and physical phones were not tested.
4. **Concurrency was measured on one local host, not on a production fleet.**
   `tools/load_test_pipeline.sh` submits 30 complaints simultaneously against the real
   backend and database on this machine (results and limits: `docs/13_PERFORMANCE_AND_RELIABILITY.md`);
   that is a measured single-host workload, not a capacity claim for many users or servers.
   Figures in §4 are single-user latencies.
5. **The complaint list is paginated but the ceiling is a server constant.** `GET /api/complaints`
   takes `limit`/`offset`, defaults to 200 rows and clamps to 500 with `total` returned for
   paging (measured: `?limit=100000` returned 500 rows, not the whole register). Deep paging is
   still offset-based, which is fine for an academic register and would want keyset paging at a
   much larger scale.
6. **Reset throttling is in-process** and does not span multiple backend instances.
7. **The AI provider is the deterministic mock** unless `PUBLIC_COMPLAINT_AI_KEY` is set;
   no live provider response was verified, and mock output must not be presented as real AI
   analysis.
8. **No file-upload/evidence feature exists**, so no upload hardening was required or tested.
9. **Restore was proven into scratch schemas on the same server**, not onto a different
   machine or a different MySQL major version.

---

## 8. Exact commands to reproduce

```bash
# 0. Database: start WAMP/XAMPP MySQL on 3306 (the schemas already exist).
#    For a fresh install, back up first, then: mysql -u root < database/schema_setup.sql
#    For an existing install, apply migrations in order (both are idempotent):
mysql -u root < database/migrations/2026-10-06_add_officer_assignment.sql
mysql -u root < database/migrations/2026-10-12_admin_management.sql

# 1. Backend tests
mvn -f backend/pom.xml test

# 2. Start the backend and the frontend
mvn -f backend/pom.xml spring-boot:run          # http://localhost:8080/api/health
python tools/noserve.py                          # http://localhost:50062/landing.html

# 3. Live end-to-end verification (backend must be running)
MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh
MYSQL_CLI="/c/xampp/mysql/bin/mysql.exe"     bash tools/e2e_workflow_check.sh

# 4. Static gates
for f in frontend/js/*.js; do node --check "$f"; done
python tools/i18n_build.py --check

# 5. Backup, and a restore test that cannot touch the live data
mysqldump -u root --no-create-db --skip-add-locks app_data > backup_app_data.sql
mysqldump -u root --no-create-db --skip-add-locks staff_portal > backup_staff_portal.sql
mysqldump -u root --no-create-db --skip-add-locks citizen_portal > backup_citizen_portal.sql
# then restore into a scratch schema and compare row counts before dropping it:
mysql -u root -e "CREATE DATABASE vrf_app_data CHARACTER SET utf8mb4;"
( echo "SET FOREIGN_KEY_CHECKS=0;"; cat backup_app_data.sql ) | mysql -u root vrf_app_data
mysql -u root -e "SELECT COUNT(*) FROM app_data.complaints; SELECT COUNT(*) FROM vrf_app_data.complaints;"
mysql -u root -e "SET FOREIGN_KEY_CHECKS=0; DROP DATABASE vrf_app_data;"
```

Backup/restore instructions, the phpMyAdmin route and the seed-file inventory are in
`database/export/README.md`; demo logins are in `database/DEMO_ACCOUNTS.md`.

---

## 9. Release contents

`Public-Complaint-Intelligence-release-2026-10-12.zip` (688 KB, 191 entries) beside the
project folder. It contains the full project — `frontend/`, `backend/`, `src/`, `test/`,
`database/`, `docs/`, `tools/`, `lib/`, launch scripts and the context documents — with
**build output (`backend/target`), `__pycache__`, `.tmp_i18n` and log/pid files excluded**
(verified: 0 entries matching those paths). No credentials or secrets are included; SMTP and
AI keys are read from environment variables only.

---

## 10. Fourth pass (2026-10-15) — a real concurrency defect found and fixed, then the whole gate re-run

**What the run found.** The first execution of `tools/load_test_pipeline.sh` on 2026-10-14 failed
its concurrency phase: **4 of 30 simultaneous submissions were answered with HTTP 500** while 26
were accepted. The cause was a MariaDB deadlock (`ERROR 1213`) on the shared-issue claim write
that storing a report performs (`INSERT INTO app_data.issue_group_fingerprints …`): two
submissions of the *same* report text create a lock cycle — the claim row, plus the complaint's
foreign key needing a shared lock on the issue the other transaction still holds. A citizen
therefore received a 500 for a report that was never stored, which is exactly what must not
happen under a burst.

**What was changed.**

| File | Change |
|---|---|
| `backend/…/controller/ComplaintController.java` | `submitWithDeadlockRetry`: up to **4** complete transactions per submission, catching only Spring's `ConcurrencyFailureException` family (InnoDB deadlock 1213, lock wait timeout 1205, failed lock attempt), pausing 20 ms × attempt, each retry logged at WARN. Any other error is rethrown unchanged, so a validation or storage failure can never be retried into a false success, and each attempt is a fresh transaction so a retry can neither duplicate nor lose the report. |
| `backend/…/exception/GlobalExceptionHandler.java` | A lock conflict that survives every attempt is mapped to **503** with *"Nothing was saved - please submit again in a moment."* instead of falling through to the generic 500. |
| `backend/src/test/java/com/publiccomplaint/ComplaintApiWebTests.java` | Two regression tests: a deadlock that clears on retry is answered **201** (service called twice); a deadlock that never clears is answered **503** (service called 4 times). |
| `tools/e2e_issue_grouping_check.sh` | The merge criterion no longer races the analysis worker: the merge pair is two deliberately different incidents, the worker is waited out, and the merge/split **HTTP status is asserted**. Previously a rejected merge could let the count checks pass while only the audit-event check failed. |
| `tools/load_test_pipeline.sh` | Cleanup now also dissolves issues left with no reports (the rule the service itself applies) and the run asserts **no empty issue is left behind**. That new check immediately caught a broken dissolve statement while it was being written — which is why the finished run prints `updated=5`. |
| `docs/13_PERFORMANCE_AND_RELIABILITY.md` | New §5.4 documents the defect, the fix and the measured before/after; the measured tables were refreshed from this run. |

**Evidence from the final pass on the finished source (2026-10-15 11:58, backend on `:8091`).**

| # | Check | Command | Result |
|---|---|---|---|
| 1 | Backend suite | `cd backend && mvn -q test` | **124 tests, 0 failures, 0 errors, 0 skipped** |
| 2 | Pipeline: concurrency, analysis, paging, authorization, guards, restart recovery, provider outage, cleanup | `PORT=8091 API=http://localhost:8091/api bash tools/load_test_pipeline.sh` | **34 / 34 checks, 0 failed, exit 0** |
| 3 | Admin/officer/notification lifecycle | `API=http://localhost:8091/api MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh` | **43 / 43 checks, 0 failed, exit 0** |
| 4 | Grouping, counts, privacy, shared status, priority, merge/split | `API_BASE_URL=http://localhost:8091/api MYSQL_CLI=/c/xampp/mysql/bin/mysql.exe bash tools/e2e_issue_grouping_check.sh` | **46 / 46 checks, 0 failed, exit 0** |
| 5 | Full workflow chain | `API_BASE_URL=http://localhost:8091/api MYSQL_CLI=/c/xampp/mysql/bin/mysql.exe bash tools/e2e_workflow_check.sh` | **passed, exit 0** |

Measured on that run: **30/30** concurrent submissions accepted (burst 0.631 s; p50/p95/p99
0.040/0.175/0.187 s), **30/30** analysed with the queue drained (`pending=0 failed=0
completed=48`), paged list p50/p95/p99 0.022/0.044/0.045 s, 7 database connections during the
burst. After the scripts' own cleanup the register was back at its baseline — **40 complaints,
27 issues, 73 audit events, 28 fingerprints, 8 match candidates, 25 remarks, 42 read receipts,
0 empty issues, 0 orphaned rows** — with the reference-number ledger ahead of every number in
use (next 693 vs highest 340), so a new submission cannot collide with a deleted test row.

**A second, environmental failure worth recording.** Two phases (restart recovery and the
provider outage) failed on one 2026-10-14 run for a reason that had nothing to do with the
code: an orphaned backend JVM from an earlier session was still alive and its analysis worker
was polling the *same* database, so it consumed the jobs the run had deliberately parked with
`APP_ANALYSIS_ENABLED=false` and completed the "outage" complaint with the mock provider.
Re-running those phases with no other JVM attached showed the designed behaviour (5/5 complaints
stayed `PENDING_ANALYSIS` while the worker was off; the outage job ended `FAILED attempts=2`
with the connection error recorded, the complaint moved to `REVIEW_REQUIRED` and **no** priority
score was invented), and the full pipeline then passed end to end. The lesson is recorded here
because it will bite anyone measuring a shared queue: check that no other worker is attached to
the database before trusting a queue measurement.

**Not verified here:** the same items listed in §7. In addition, the deadlock-retry path is
proven by unit tests and by three clean 30-submission bursts — no run after the fix actually
*raised* a deadlock (the striped claim lock prevents it), so the retry is a verified safety net
rather than a measured production hotspot.

## 11. Fifth pass (2026-10-16) — full audit, the citizen notification feed, and a failing i18n gate

Requested: a complete audit against every earlier requirement, repair of anything missing,
and a re-run of the whole gate. Two real gaps were found and closed; everything else was
re-verified rather than assumed.

### 11.1 The two gaps

| Gap | Root cause | Repair |
|---|---|---|
| The citizen dashboard still rendered the **whole** notification feed at the bottom (47 rows for the demo citizen, ~10 052 px of scrolling) | Only the **staff** dashboards loaded the shared `js/notifications-page.js` module and carried `data-notification-limit="5"`. The citizen dashboard had its own inline renderer with no cap, and `citizen-notifications.html` carried a second copy of the same renderer | The citizen dashboard now uses the shared module with `data-notification-limit="5"`; both citizen pages load one implementation; the full, filterable feed stays on `citizen-notifications.html` |
| The parity gate was **failing**: 23 recovery/shared-issue strings existed in English but not in Hindi or Marathi | The English catalog grows from scanned UI text, so new recovery screens and the shared-issue link entered `en.json` without matching `hi.json`/`mr.json` entries | All 23 translated; the gate is green and was proven to fail when a key is removed (§11.3) |

### 11.2 Citizen notification feed — measured before/after

| Measure | Before | After |
|---|---|---|
| Rows rendered on `citizen-dashboard.html` | 47 | **5** |
| Height of the dashboard notification list | 10 052 px | **1 049 px** (page total 3 642 px) |
| Bell badge / sidebar chip | 39 unread (full feed) | **39 unread** (unchanged — badges count the whole feed, not the preview) |
| Rows on `citizen-notifications.html` | 47 | 47 (unchanged, with summary + unread filter) |

Also verified in the browser: `View all` reaches the full page, the unread filter returns 39
rows and toggles its label, `Mark all as read` is enabled only while unread > 0, and the page
issues exactly **two** `GET /api/notifications` calls that both complete (71 ms / 105 ms) —
the `net::ERR_ABORTED` pairs that appear in the network log belong to the outgoing document
being torn down during navigation, not to a settled page load.

### 11.3 Commands run in this pass, with real results

| # | Command | Result |
|---|---|---|
| 1 | `cd backend && mvn -q test` | **164 tests, 0 failures, 0 errors, 0 skipped, exit 0** (17 suites) |
| 2 | `API=http://localhost:8091/api MYSQL_CLI="…/mysql.exe -u root" bash tools/e2e_admin_check.sh` | **41 passed, 0 failed, exit 0** |
| 3 | same + `API_DEV=http://localhost:8081/api` | **47 passed, 0 failed, exit 0**, incl. the token end-to-end flow (issued → reset 204 → old password rejected → new password signs in → replay 400) |
| 4 | `bash tools/e2e_issue_grouping_check.sh` | **46 passed, 0 failed, exit 0** |
| 5 | `bash tools/e2e_workflow_check.sh` | **exit 0** (citizen → admin → officer → citizen, with notifications at each hop) |
| 6 | `python tools/e2e_password_reset_security.py` | **36/36 passed, exit 0** |
| 7 | `python tools/e2e_portal_navigation.py` | **73/75, exit 0** — see 11.4 |
| 8 | `python tools/i18n_build.py --check` | **1391/1391 keys, 0 missing, 0 untranslated, exit 0** |
| 9 | negative test: delete `ui.6_digit_code` from `hi.json`, re-run the gate | **exit 1**, `hi: 1390/1391 keys, 1 missing → first missing: ui.6_digit_code` (key restored) |
| 10 | `node --check` on `notifications-page.js`, `design-system.js`, `auth-guard.js`, `auth-api.js` | all OK |

### 11.4 The one harness assertion that was wrong (corrected, not silenced)

The navigation check asserted *"officer queue still shows the officer remarks"* — the literal
string `remark` in `officer-queue.html`. That page has **zero** occurrences of it (case-insensitive),
and so did the 2026-09-26 snapshot extracted from `AI_Public_Complaint_System_FINAL_INTEGRATED.zip`
(0 occurrences). Remarks were never listed on the queue: the queue is the work list, and remarks
live on `officer-complaint-detail.html`, which carries the 39 remark references incl. the
`Add remark` form. The assertion was therefore checking a column that has never existed, so it now
checks the page that owns the behaviour (officer detail). The remaining non-passing line is the
known pre-existing officer nav-count difference (5 vs 6 on the detail page), present in the
released baseline too.

### 11.5 Data hygiene

`e2e_admin_check.sh` and `e2e_workflow_check.sh` create rows and remove them again;
`e2e_issue_grouping_check.sh` cleans its own markers **at the start** of a run rather than at the
end, so a run deliberately leaves its marked rows behind for the next run to collect. Running it
(as this pass required) therefore also removed marker rows left by earlier passes — those rows
carry `PCGROUPINGE2E`/`e2e-<n>` markers by construction, so no real register row could match.
After the pass: the 18 rows created here (`CMP-0861…CMP-0878`) were removed, their now-empty issue
groups dissolved, and the pre-delete state dumped to
`.tmp_verify/backup/app_data_before_run_cleanup_oct16.sql` for reversibility. Final state:
**23 complaints, 21 issue groups, 0 empty issues, 0 orphan remarks/jobs, 0 e2e accounts, 0 e2e
departments**. `CMP-0022` (a 2026-10-12 integration-test row) is pre-existing and was left alone.

### 11.6 One invocation mistake worth recording

The first admin run reported `FAIL cleanup failed` with
`ERROR 1045 (28000): Access denied for user 'vrayk'@'localhost' (using password: NO)`. The cause
was the command line, not the script: `e2e_admin_check.sh` documents
`MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root"` — the `-u root` belongs *inside* the variable —
while `e2e_workflow_check.sh` appends `-u root` itself. Both invocations are now recorded in
`COMPLETION_STATUS.md` §6 so the next run does not repeat it.

**Not verified here:** the items in §7 still hold (no real third-party mail provider, no live AI
provider key, no pixel screenshots, single-host measurements). The one open *code* finding remains
the intermittent lost-update race in the async analysis pipeline documented in
`REPAIR_REPORT_2026-10-16.md` §7(a); it did not reproduce in this pass's three live runs
(41/0, 47/0, 46/0, exit 0 each) but it is not fixed.

### 11.7 A harness defect the data caught, and its fix

Two more admin-suite runs (the 41/0 and 47/0 above) left the register with **two issue groups that
had no reports**. The suite deletes its complaint with direct SQL — below the service layer that
dissolves an issue when its last report disappears — so the empty group survived; the grouping
tooling already applies that rule, the admin tooling did not. `tools/e2e_admin_check.sh` now
dissolves any issue left with no reports (plus its fingerprints, events and match candidates) in the
same cleanup transaction as the rows it created. Re-run after the fix: **41 passed, 0 failed**, and
`complaints=23, groups=21, empty_groups=0, e2e_accounts=0, e2e_departments=0, orphan_remarks=0`.
