# Completion Status — AI-Based Public Complaint Intelligence and Resolution Prioritization System

**Date:** 2026-10-16 (full audit pass) · **Prepared by:** the coding agent, from commands actually run
**Project root:** `D:\Public-Complaint-Intelligence` — the live working copy.
**Companion reports:** [REQUIREMENTS_MATRIX.md](REQUIREMENTS_MATRIX.md) (requirement-by-requirement
verdicts), [REPAIR_REPORT_2026-10-16.md](REPAIR_REPORT_2026-10-16.md) (the four earlier issues),
[FINAL_AUDIT_REPORT.md](FINAL_AUDIT_REPORT.md), [docs/10_TESTING_AND_RELEASE_REPORT.md](docs/10_TESTING_AND_RELEASE_REPORT.md) §11 (this pass),
[docs/13_PERFORMANCE_AND_RELIABILITY.md](docs/13_PERFORMANCE_AND_RELIABILITY.md).

This file is the resume/handoff record required by the task protocol. Everything marked PASS below
was executed in this environment against the real backend, the real MariaDB data and the real static
frontend. Nothing is projected, and nothing failing is presented as passing.

---

## 0a. Translation pass (2026-10-19)

Scope: the untranslated text reported in the Citizen, Department Officer and
Super Admin portals ("Complaint" everywhere, the admin citizen-name label, the
officer location label), the root causes behind it, and a re-audit of all three
portals in English, Hindi and Marathi. Full change list and verification log:
[docs/09_MULTILINGUAL.md](docs/09_MULTILINGUAL.md) §6, [TEST_RESULTS.md](TEST_RESULTS.md) §0.

| Item | Status | Evidence |
|---|---|---|
| "Complaint" / "Complaints" translated in all three portals | **FIXED** | Root cause: the six notification titles and two request sentences composed by the **backend** (`NotificationService`) had no catalog entry, so the word could not resolve. 24 semantic keys added with hi/mr values; live DOM shows शिकायत सौंपी गई / तक्रार नेमून दिली / पुनरावलोकन आवश्यक in the bells and queue cards of all three portals |
| Every other static label of the three portals | **PASS (unchanged)** | Page titles, nav, headings, buttons, table headers, filters, pagination, empty states, validation and status/priority/category/department labels resolve through the existing catalog; re-audited live in hi and mr |
| Citizen-name **label** in the Admin portal | **PASS** | Header renders नागरिक / नागरिक; the name cell is `data-i18n-skip` (data), so stored names are never rewritten |
| Citizen **names** themselves | **PASS (by design)** | Not translated - they are personal data; a name value that happens to equal an English word ("Citizen" in two test rows) stays as stored |
| Location **label** in the Officer portal | **PASS** | ठिकाण (mr) / स्थान (hi) on queue, review card and detail; stored addresses byte-identical in every language |
| Location **values** | **PASS (by design)** | `College main gate, Ward 7` etc. unchanged in en/hi/mr |
| Internal enum tokens reaching the screen | **FIXED** | `pc.labelize` / `pc.labelFromEnum` now resolve through the catalog (new `pc.i18n.labelKey`); admin review card went from `WATER · WATER_DEPARTMENT` to `जल · जल विभाग`; urgency/risk cells and chips no longer show English tokens |
| Sentences composed with data (counts, ids, departments) | **FIXED** | Admin review header, three action aria-labels, admin/officer action aria-labels, filter-remove aria-labels and both submit toasts are now `pc.t` templates (`admin.reviewWaitingOne/Many`, `admin.correctedToast`, `messages.complaintQueued/complaintRouted`, `common.*Aria`); the review card re-renders on `pc.i18n.onLangChange` |
| Stored ISO timestamp shown raw on the resolution card | **FIXED (bonus)** | New `pc.displayDate`; `2026-10-05T19:23:50` now renders `5 ऑक्टो, 2026` on the officer and citizen detail cards |
| Defect found and fixed **during** this pass | **FIXED** | The new `labelKey` helper threw `Cannot convert undefined or null to object` when a page rendered before the catalogs loaded (it aborted the admin review render). Guarded with an early `!ready || !reverse` return and re-verified live |
| Parity gate | **PASS** | `python tools/i18n_build.py --check` exit 0: 1413/1413 keys for hi and mr, 0 missing, 0 untranslated, 0 UI strings without an English entry |
| JS/inline-script syntax | **PASS** | `node --check` on both edited JS files; all 30 pages' inline blocks checked - 0 errors |
| Browser audit in every supported language | **PASS (Chromium only)** | hi and mr on admin dashboard / complaints / review, officer queue / detail, citizen dashboard / detail / my-complaints, with a live language switch on the same page (no mixed-language rows, no console errors from the changed code) |
| Native-speaker wording review of the new strings | **NOT RUN** | The agent authored the hi/mr strings; the checks prove they are wired and displayed, not that a native speaker would word them identically |
| Firefox / Edge / Safari, physical devices | **NOT RUN** | Only Chromium is available in this environment |
| Two remark rows with an encoding artefact in the stored author (`K. Sharma ┬À ROAD_DEPARTMENT`) | **OPEN (data, not code)** | Display now normalises the separator and translates the department part; the stored bytes were deliberately not rewritten. A data migration would be required to repair the rows themselves |
| English UI strings still visible on a translated page | **NONE FOUND** for the pages audited, other than the data listed above | The leftover-Latin scan (which excludes ids, names, descriptions and AI text) returns 0 entries on the audited pages |

---

## 0. Latest audit status (2026-10-18, completion sprint)

This section records the most recent run: an independent audit followed by a
live verification sprint that ran the mutating end-to-end suites against the
project database (behind a dump taken first) and cleaned up every row it
created. Results in the historical sections below are from earlier environments
and are not evidence for checks that could not be safely repeated.

| Area | Current result |
|---|---|
| Maven clean build and backend tests | PASS: `mvn -f backend/pom.xml clean test`, **17 suites / 164 tests, 0 failures, 0 errors, 0 skipped**, exit 0 |
| Frontend/static checks | PASS: locale parity 1391/1391, table invariants 48/48, portal navigation 77/77, inline script syntax of the edited page clean |
| Startup and liveness | PASS: backend health HTTP 200 on the shipped default port; frontend landing HTTP 200; MariaDB 10.4.32 reachable; all three schemas present |
| **Live end-to-end workflow** | **PASS** — `tools/e2e_workflow_check.sh` exit 0 on `CMP-0882`: submit → persisted row → AI analysis (`WATER`, job `COMPLETED`) → priority **53 / MEDIUM** (recomputed by hand from the stored inputs and the documented weights) → admin assigned `WATER_DEPARTMENT` + officer → officer saw it → `IN_PROGRESS` + remark visible to the citizen → `RESOLVED` + resolution visible to the citizen |
| Admin suite | PASS: `tools/e2e_admin_check.sh` 41/0, exit 0, self-cleaning |
| Shared-issue suite | PASS: `tools/e2e_issue_grouping_check.sh` 46/0, exit 0, self-cleaning |
| Authorization smoke check | PASS: anonymous complaints/admin 401; citizen token on `/api/admin/**` 401; officer token on admin endpoints 401 |
| Password recovery by default | PASS: known and unknown identities answered with the *same* generic message, `resetToken` null in both, no credential in any response |
| Browser verification | **PASS (Chromium)**: admin dashboard, citizen dashboard and officer portal driven through the real login; correct data, aligned action column, 5-row notification preview, 390 px table scrolls inside its wrapper, **zero console errors** on the settled pages |
| Source repair this pass | **One**: the admin dashboard stat cards rendered as a single run-on line (`d-block` beat `pc-stat-card`'s flex column) — fixed in `frontend/admin-dashboard.html`, re-measured in the browser |
| Live AI and SMTP | BLOCKED: provider key and SMTP host are not configured; the pipeline ran on the deterministic mock provider |
| Open technical finding | Hibernate still warns that `MySQLDialect` sees MariaDB 10.4.32 as version 5.5.5; behaviour is correct on both products, the warning is cosmetic and was not "fixed" unverified |
| Data hygiene | Cleanup after the runs restored the exact pre-run state: **23 complaints / 21 issue groups**, 0 empty groups, 0 orphan rows; the pre-existing `CMP-0022` row was left untouched |

Evidence and exact commands are in [TEST_RESULTS.md](TEST_RESULTS.md), with the
checklist in [TEST_AUDIT.md](TEST_AUDIT.md). Module status is still **partially
verified** in the strict sense: everything above is real evidence, but there is
no live AI provider, no real SMTP provider and only one browser engine.

## 1. Overall completion status (historical 2026-10-16 run)

| | |
|---|---|
| **Status** | **Complete, with one open non-blocking defect and two externally BLOCKED verifications.** |
| Requirements | 39 PASS · 1 PASS (superseded design) · 1 NOT APPLICABLE · 1 PARTIAL · 0 FAIL — see §2 |
| Build | `mvn -q test` → **164 tests, 0 failures, 0 errors, 0 skipped**, exit 0 |
| Live end-to-end | **47/0** admin (with recovery flow), **46/0** grouping, workflow **exit 0**, **36/36** reset security, **77/77** portal navigation |
| Static gates | locale parity **1391/1391, 0 missing**, exit 0; `node --check` clean |
| Database | 23 complaints / 21 issue groups, 0 orphans, 0 empty issues, 0 leftover test accounts |
| Open item | One intermittent lost-update race in the async analysis pipeline (pre-existing, not fixed — §5) |
| Blocked | Real third-party SMTP delivery, live AI provider classification (§5) |

**Work done in this pass (2026-10-16):** audited the implementation against every FR/NFR/AC in the
SRS for the first time, closed two real defects, corrected documentation that contradicted the code,
re-ran the entire verification gate, and removed the rows the verification itself created.

---

## 2. Requirements checklist summary

Full verdicts with per-requirement evidence: **[REQUIREMENTS_MATRIX.md](REQUIREMENTS_MATRIX.md)**.

| Set | PASS | PASS (superseded design) | NOT APPLICABLE | PARTIAL | BLOCKED | FAIL |
|---|---|---|---|---|---|---|
| Functional (FR-001…FR-040) | 38 | 2 (FR-022, FR-023/025 storage & errors → MySQL) | 1 (FR-037 deletion — the requirement itself says not to implement it) | 0 | 0 | **0** |
| Non-functional (NFR-001…NFR-010) | 9 (NFR-008 bounded) | 0 | 0 | **1 (NFR-003 Reliability)** | 0 | **0** |
| Acceptance criteria (AC-001…AC-018) | 18 (AC-009 superseded) | – | 0 | 0 | 0 | **0** |
| Brief's own checklist (§2 of the task) | 13/13 | – | – | – | – | **0** |

The single **PARTIAL** is NFR-003: reliability is proven on every path that was exercised, but one
intermittent race between the analysis apply and a staff update is still open (§5.1). It is reported
here rather than hidden, and it did not reproduce in this pass's live runs.

---

## 3. Features/modules fixed, and the files changed

### 3.1 This pass (2026-10-16)

| # | Defect / task | Root cause | Files changed |
|---|---|---|---|
| 1 | **Citizen dashboard showed the entire notification feed** (47 rows / ~10 052 px of scrolling) | Only the staff dashboards used the shared `notifications-page.js` module with `data-notification-limit="5"`; the citizen dashboard had its own uncapped inline renderer, and `citizen-notifications.html` carried a second copy of it | `frontend/citizen-dashboard.html`, `frontend/citizen-notifications.html` |
| 2 | **Locale parity gate failing** — 23 strings English-only (`ui.request_a_reset`, `ui.verify_code`, `ui.your_reset_token_is_ready`, `ui.open_shared_issue`, …) | The English catalog grows from scanned UI text, so new recovery screens entered `en.json` with no Hindi/Marathi counterparts | `frontend/locales/hi.json`, `frontend/locales/mr.json` |
| 3 | **Officer sidebar inconsistent** (detail page had 5 entries, every other officer page 6) | The `Sign out` sidebar entry was never added to the detail page — pre-existing (the 2026-10-12 release shows the same 5 vs 6) | `frontend/officer-complaint-detail.html` |
| 4 | **A navigation check asserted something that never existed** (remarks on the officer *queue*) | Judge error in the harness, not in the app: remarks live on the officer detail page; the 2026-09-26 snapshot's `officer-queue.html` also has zero `remark` occurrences | `tools/e2e_portal_navigation.py` |
| 5 | **Requirements were never mapped to evidence** | No such artefact existed in the project | `REQUIREMENTS_MATRIX.md` (new) |
| 6 | **Docs contradicted the code** (`APP_EXPOSE_RESET_TOKEN` documented as defaulting to `true`, stale test counts, stale locale counts, "token is returned in the API response") | Documentation drift across passes | `README.md`, `backend/README.md`, `frontend/README.md`, `PROJECT_CONTEXT.md`, `FINAL_AUDIT_REPORT.md`, `docs/08`, `docs/09`, `docs/10`, `docs/11`, `docs/12`, `docs/13` |
| 7 | **`e2e_admin_check.sh` left an empty issue group behind after every run** | Its cleanup deletes the complaint row directly through SQL, below the service layer that dissolves an issue once its last report is gone (the grouping tooling already applied that rule) | `tools/e2e_admin_check.sh` — cleanup now dissolves any issue left with no reports. **Verified:** run after the fix → 41/0, exit 0, and 0 empty groups / 0 orphan rows afterwards |
| 8 | **Admin dashboard stat cards ran together on one line** (“TOTAL COMPLAINTS41all departments →”) | The card is an `<a>` carrying Bootstrap's `d-block`, and Bootstrap utilities use `!important`, so `display:block` beat `.pc-stat-card { display:flex; flex-direction:column }` and the label/value/hint flowed inline | `frontend/admin-dashboard.html` — dropped the redundant `d-block` (the flex class already makes the link a block-level flex container). **Verified in Chromium (2026-10-18):** card computes to `flex`, label/value/hint at distinct tops (167/188/219 px), screenshot taken, inline script still parses, i18n/nav/table gates re-run clean |

Also regenerated by the project's own gate (not hand-edited): `frontend/locales/en.json`.

### 3.2 Carried from the earlier repair (verified still in place this pass)

Password recovery hardened to the **token** mechanism by default (`app.reset.otp.enabled=false`,
`app.reset.expose-token=false`), admin action-column alignment, portal simplification, and the
63 MB → 6.3 MB cleanup. Details: `REPAIR_REPORT_2026-10-16.md`.

---

## 4. Password recovery and real email delivery

| Check | Result |
|---|---|
| Shipped default contract (no SMTP, no opt-in) | `POST /auth/password/forgot` → `{"success":true, "resetToken":null, "mode":"TOKEN", "delivered":false}` — **no credential in any response** |
| Boundary suite `tools/e2e_password_reset_security.py` | **36/36 passed, exit 0** (unknown vs known identity answered identically, hash-only storage, expiry, single use, forged token rejected, rate limits, log hygiene, no orphan credential left behind) |
| End-to-end through the admin suite (with `API_DEV` = the opt-in instance) | **PASS** — token issued on the opt-in instance → reset 204 → old password rejected → new password signs in → replay refused (400) |
| Mail transport | A real SMTP conversation against a local sink was demonstrated in the earlier pass (18/18: one message delivered, token extracted from the message body, reset completed with it, link carries no credential) |
| **Real third-party delivery** | **BLOCKED — not verified.** No mail provider credentials exist in this environment. Set `APP_SMTP_HOST`/`APP_SMTP_PORT`/`APP_SMTP_USERNAME`/`APP_SMTP_PASSWORD` (leave `APP_EXPOSE_RESET_TOKEN` and `APP_RESET_OTP_ENABLED` unset) and request a reset for a real inbox to close this. |
| Token leakage | Never in a response, URL, page, browser storage or log by default; the boot log states the mode and prints no secret |

---

## 5. Remaining blockers and open items (nothing hidden)

1. **NFR-003 PARTIAL — intermittent lost-update race (code defect, not fixed).** The background
   analysis apply and a staff update can interleave so the staff write stores an older snapshot back
   over the committed analysis: the complaint then stays `PENDING_ANALYSIS`, and because
   `IssueGroupingService.propagateStatus` deliberately skips members still in `PENDING_ANALYSIS`,
   every later officer status change for that row is silently ignored. Evidence, the affected
   complaint (`CMP-0840`), the three involved files and the recommended fix (optimistic `@Version`
   on `complaints`, or a field-merging `update()`) are in `REPAIR_REPORT_2026-10-16.md` §7(a).
   It was reproduced once in three runs on 2026-10-16 and **did not reproduce** in this pass
   (41/0, 47/0, 46/0, exit 0). **Exact next step:** add a concurrency test that interleaves
   `applyAnalysisResult` with a `PATCH /complaints/{id}` and fix it under that test.
2. **BLOCKED — live AI classification.** `PUBLIC_COMPLAINT_AI_KEY` is unset, so the deterministic
   mock provider produced every analysis in these runs; mock output must never be presented as live
   AI analysis. **Next step:** set the key and re-run one submission, asserting a real category.
3. **BLOCKED — real SMTP delivery** (§4).
4. **Visual coverage is single-engine.** Pixel screenshots *did* work in this pass (admin table,
   citizen dashboard), so §7's alignment is now visually confirmed as well as measured — but only
   in the Chromium runtime available here; no Firefox/Safari/Edge or physical-device matrix exists.
5. **Measurements are single-host** (local MariaDB, one machine): they describe this machine, not a
   capacity claim.
6. **Pre-existing test rows in the demo register.** `CMP-0022` (a 2026-10-12 "INTEGRATION TEST"
   row) is pre-existing and was deliberately left untouched; deleting existing records is a
   data-affecting change that needs the owner's go-ahead.
7. **`tools/e2e_issue_grouping_check.sh` cleans *before* a run, not after.** A run therefore leaves
   its marked rows for the next run to collect. That is the tool's design; be aware of it before
   reading the complaint count after a verification pass. The 2026-10-18 sprint removed its own
   17 leftover marker rows with the scoped script kept at `.tmp_verify/cleanup_test_rows.sql`.
8. **The API accepts a complaint with an empty location; the citizen form requires one.**
   `POST /api/complaints` with `"location":""` returns 201 and stores an empty string, while
   `citizen-submit-complaint.html` marks Location required and rejects anything shorter than four
   characters. `docs/02_SRS.md` §8 leaves the location field to the final UI design and only
   forbids *misleading* location data, and the service stores blank rather than inventing a place,
   so this was left as-is and recorded instead of being changed unverified. Decide the contract
   deliberately: make the server reject a blank location (and update the web tests that submit
   without one), or drop the `required` marker from the form.

9. **Cosmetic: a staff token on `/api/admin/**` gets 401, not 403.** `AdminService.requireAdmin`
   throws `UnauthorizedAccessException` for both "not signed in" and "signed in as the wrong
   role", so an officer sees 401. Access is correctly refused; only the status code is imprecise,
   and the frontend treats 401 as "signed out" (it would log the officer out of the admin page they
   should not have opened). Left unchanged on purpose: it is wired through the shared exception
   mapping used by every protected route, and changing it unverified would be riskier than the
   imprecision. If it is ever changed, split the exception into 401 (no session) and 403 (wrong
   role) and update the web tests that assert 401 today.

---

## 6. How to resume verification (exact commands, including the traps)

```bash
# 0. Database first (XAMPP/WAMP MySQL on 3306). The schemas already exist here.
#    If MySQL is not running:  /c/xampp/mysql/bin/mysqld.exe --defaults-file=/c/xampp/mysql/bin/my.ini --standalone &

# 1. Backend suite (do NOT run `mvn clean` while a backend is running from the jar on Windows)
cd backend && mvn -q test && cd ..

# 2. Frontend + a verification backend instance
python tools/noserve.py > .tmp_verify/logs/frontend.log 2>&1 &          # serves frontend on :50062
SERVER_PORT=8091 APP_SUBMISSIONS_PER_MINUTE=1000 \
  java -jar backend/target/public-complaint-backend-0.1.0-SNAPSHOT.jar &   # high submission budget for the scripts

# 3. Live end-to-end. NOTE: '-u root' belongs INSIDE MYSQL_CLI for the admin script
#    (the workflow script appends it itself). Omitting it fails only the cleanup step.
API=http://localhost:8091/api MYSQL_CLI="/c/xampp/mysql/bin/mysql.exe -u root" bash tools/e2e_admin_check.sh
API=http://localhost:8091/api MYSQL_CLI="/c/xampp/mysql/bin/mysql.exe -u root" bash tools/e2e_issue_grouping_check.sh
API_BASE_URL=http://localhost:8091/api MYSQL_CLI="/c/xampp/mysql/bin/mysql.exe" bash tools/e2e_workflow_check.sh

# 4. Password recovery (needs the shipped default on 8080 AND the dev opt-in on 8081):
SERVER_PORT=8081 APP_EXPOSE_RESET_TOKEN=true \
  java -jar backend/target/public-complaint-backend-0.1.0-SNAPSHOT.jar > .tmp_verify/backend_8081.log 2>&1 &
python tools/e2e_password_reset_security.py

# 5. Static gates (capture the exit status directly — piping into `tail` reports tail's status):
python tools/i18n_build.py --check > out.txt 2>&1; echo "gate exit=$?"
python tools/e2e_portal_navigation.py
```

Resume notes learned the hard way: no second backend JVM may poll the same database while a queue
measurement runs; `i18n_build.py --check` rewrites `en.json` and prunes dead keys from `hi`/`mr`
while reporting; and a navigation/reload aborts the in-flight `/api/notifications` request, which
logs a caught `TypeError: Failed to fetch` — on a settled page exactly two such requests complete,
so that message is an artefact of leaving a page, not a failing endpoint.

---

## 7. Portal simplification: before → after

| Portal | Before | After |
|---|---|---|
| **Citizen** | sidebar 8 entries incl. `How It Works` / `Help & FAQ`; dashboard 17 visible actions incl. a `Quick Actions` panel that duplicated the sidebar and a `Need Help?` panel; **full notification feed (47 rows) at the bottom** | sidebar **6** (Dashboard, Submit Complaint, My Complaints, Notifications, Profile, Settings); dashboard **13** actions; **notifications are a 5-row preview** with `View all`; primary action first (✚ Submit Complaint) |
| **Officer** | dashboard 10 actions incl. a duplicated `Quick Actions` panel; detail page missing the sidebar `Sign out` entry | dashboard **7**; status/remarks on the detail page where the work happens; sidebar now identical (6 entries) on every officer page |
| **Super-admin** | dashboard 13 actions incl. the same duplicated panel; **`admin-issues.html` (shared issues, merge/split, uncertain matches) was unreachable from the navigation** | dashboard **10**; **`🔗 Shared Issues` added (8 → 9 entries)**; all data columns retained |

Retained on every page: language selector (`en/hi/mr`), theme toggle, notifications, profile/settings,
and the real API data (verified by `tools/e2e_portal_navigation.py` at **77/77** and in the browser).

---

## 8. Project size: original, final, reduction

Measurement method: `du -sk` on the project root, same command before and after.

| Point in time | Total | Build output (`backend/target`) |
|---|---|---|
| Before the earlier cleanup (2026-10-16 morning) | **63.0 MB** | ≈57 MB |
| Immediately after that cleanup | **6.3 MB** | 0 |
| Now (after the verification builds) | **62.2 MB** | 56.2 MB |
| **Source tree** (no `.git`, no `backend/target`, no scratch) | **3.7 MB / 232 files** | — |

- **Durable reduction:** ≈2.7 MB (43 %) of the non-build tree. The headline 63 → 6.3 MB figure is
  dominated by Maven output, which any `mvn package` recreates — reported as such rather than
  claimed as a lasting saving.
- **Removed and verified unnecessary:** `backend/target/**` (regenerated byte-for-byte), 121
  unreferenced diagnostic captures, the agent's temporary `frontend/__layout_probe.html` (it was
  being *served*), baseline extractions and superseded `.bak` copies.
- **Deliberately kept:** all source, configuration, schemas + migrations, seeds, every test, all
  documentation, startup scripts, `tools/`, the database snapshots and the diagnostics that reports
  cite as evidence. **No source, schema, seed, test or documentation file was deleted**, and nothing
  outside the project was touched.

---

## 9. Markdown documentation reviewed and updated

All **25** `.md` files were inspected (inventory + targeted sweeps for stale claims: config defaults,
endpoint names, sizes, test counts, locale counts, flows). Rewritten or corrected in this pass:

| File | Change |
|---|---|
| `COMPLETION_STATUS.md` | Rewritten to this §12-format report |
| `REQUIREMENTS_MATRIX.md` | **New** — every FR/NFR/AC and the brief's checklist with status + evidence |
| `docs/10_TESTING_AND_RELEASE_REPORT.md` | New §11 (this pass: gaps, measurements, commands, data hygiene); §2 note now points at the current readings |
| `docs/09_MULTILINGUAL.md` | Current gate block (1391/1391), the 23-string finding and repair, the gate's enforcement proven by a negative test; historical readings date-stamped |
| `docs/08_FINAL_STRUCTURE_AND_WORKFLOW.md` | Reset-token default corrected; historical locale/test figures date-stamped; new 2026-10-16 snapshot (notification panel, officer sidebar) |
| `docs/11_USER_MANUALS.md` | §4.4 password-reset modes rewritten to the shipped behaviour; config table clarified |
| `docs/12_API_REFERENCE.md` | `resetToken` paragraph and the env table corrected (`APP_EXPOSE_RESET_TOKEN` default `false`, `APP_RESET_OTP_ENABLED` added) |
| `docs/13_PERFORMANCE_AND_RELIABILITY.md` | Test-suite row updated to 164 tests with the date |
| `README.md`, `backend/README.md` | Env tables corrected (default `false`, `APP_RESET_OTP_ENABLED`), recovery paragraph rewritten |
| `frontend/README.md` | Notification module described as shared by all three portals; dashboard preview documented; the consolidation recorded |
| `PROJECT_CONTEXT.md` | Recovery default corrected; notification wiring updated (all three dashboards, capped preview); env list extended |
| `FINAL_AUDIT_REPORT.md` | Locale figures corrected; the SMTP limitation rewritten to the shipped behaviour |

Unchanged (checked, consistent): `docs/01_PRD.md`, `docs/02_SRS.md`, `docs/03_SDD.md`,
`docs/04_OOP_DESIGN.md`, `docs/05_AI_INTEGRATION.md`, `docs/06_TDD.md`, `docs/07_PROJECT_RULES.md`,
`data/README.md`, `lib/README.md`, `database/DEMO_ACCOUNTS.md`, `database/export/README.md`,
`REPAIR_REPORT_2026-10-16.md`.

---

## 10. Build, test and startup verification (this pass)

| # | Check | Result |
|---|---|---|
| 1 | `mvn -q test` | **164 tests, 0 failures, 0 errors, 0 skipped**, exit 0 (17 suites; aggregate of the surefire XML, not a log grep) |
| 2 | `tools/e2e_admin_check.sh` (verification instance) | **41 passed, 0 failed**, exit 0 — and **47 passed, 0 failed** with `API_DEV` supplied (recovery flow) |
| 3 | `tools/e2e_issue_grouping_check.sh` | **46 passed, 0 failed**, exit 0 |
| 4 | `tools/e2e_workflow_check.sh` | **exit 0** (citizen → admin → officer → citizen, notifications at each hop) |
| 5 | `tools/e2e_password_reset_security.py` | **36/36 passed**, exit 0 |
| 6 | `tools/e2e_portal_navigation.py` | **77/77 passed**, exit 0 (was 73/75 before the officer sidebar fix) |
| 7 | `tools/i18n_build.py --check` | **1391/1391 keys, 0 missing, 0 untranslated**, exit 0; negative test (one key deleted) → **exit 1** |
| 8 | `node --check` on the touched JS modules | OK |
| 9 | Startup verification | Backend on **8080** (shipped defaults), **8081** (dev opt-in), **8091** (verification instance) all `/api/health` 200; frontend on **50062** serving every portal page |
| 10 | Browser verification | Citizen dashboard (5 notification rows, badge 39), citizen notifications page (47 rows, filter 39), admin complaints table (8/8 action pairs one line, gap 8 px, 0 overlap/clip at **390/1024/1366 px**), officer detail page (6 sidebar entries, remark form present, complaint loads, 5 API calls all 200) |
| 11 | Database integrity after all runs | 23 complaints / 21 issue groups, **0 empty issues, 0 orphan remarks/jobs, 0 leftover test accounts, 0 leftover test departments**; the rows this pass created were removed (pre-delete dump: `.tmp_verify/backup/app_data_before_run_cleanup_oct16.sql`), and the admin suite's cleanup now keeps it that way (item 7 in §3.1) |

Frontend console: no errors on a settled page. Navigating away aborts the in-flight
`/api/notifications` request, which logs a **caught** `TypeError: Failed to fetch`
(`auth-api.js` reports every transport failure, including a navigation abort). Measured on the
admin, citizen and officer pages: a settled page makes exactly the expected number of API calls
(5 on the officer detail page, 2 notification fetches on the citizen dashboard) and **all of them
complete** — the aborted pair belongs to the outgoing document.

---

## 11. Honest scope notes

- The task named `D:\AI_Public_Complaint_System_FINAL_INTEGRATED`. That path is **not a directory**
  on this machine — it exists only as `AI_Public_Complaint_System_FINAL_INTEGRATED.zip` (2026-09-26
  export). The live working copy is `D:\Public-Complaint-Intelligence`, which contains the state the
  task describes (three portals, async analysis, shared issues, the previous recovery attempt). All
  work and verification happened there; if the zip was the intended target, it is an older snapshot
  and would need the same repairs re-applied.
- The only new artefact is `REQUIREMENTS_MATRIX.md`; scope was otherwise limited to the defects the
  task named plus the audit it requested.
- Automated evidence is labelled as such; manual/browser checks are identified in §10.10.
- No real third-party mail provider and no live AI provider key exist in this environment; those two
  are the only externally BLOCKED verifications and neither is claimed as done.
