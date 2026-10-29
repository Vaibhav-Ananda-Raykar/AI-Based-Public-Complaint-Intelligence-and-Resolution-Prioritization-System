# Test Results

## 0. Safety-triage pass — 2026-10-23 (latest run)

Repair of CMP-0914 (bridge reported close to collapse shown as generic
`OTHER / LOW`) and the deterministic safety floor. Root causes, files and the
full scenario table are in
[REPAIR_REPORT_CMP-0914_2026-10-23.md](REPAIR_REPORT_CMP-0914_2026-10-23.md)
and [docs/14_SAFETY_TRIAGE.md](docs/14_SAFETY_TRIAGE.md).

| # | Check | Exact command | Result |
|---|---|---|---|
| S1 | Full backend suite | `cd backend && mvn -o test` (exit status captured directly) | **PASS** — exit 0; **211 tests, 0 failures, 0 errors**; log `.tmp_verify/logs/mvn_safety_triage_final3.log` |
| S2 | New triage/override tests | `mvn -o test -Dtest=SafetyTriageTests,SafetyOverridePipelineTests,AnalysisIntegrityTests,AnalysisPipelineTests,AIAnalysisGuardTests,AnalysisResultWriterTests` | **PASS** — 56 tests, 0 failures; log `.tmp_verify/logs/mvn_safety_focused.log` |
| S3 | Schema migration | `mysql -u root < database/migrations/2026-10-23_safety_triage.sql` | **PASS** — exit 0; `safety_override`, `review_reason` present |
| S4 | Existing CMP-0914 re-analysed through the worker | reset to `PENDING_ANALYSIS` + fresh job, then poll DB/API | **PASS** — `PUBLIC_SAFETY / STRUCTURAL_COLLAPSE_RISK / 10 / CRITICAL / HIGH / 90 / CRITICAL / ANALYZED / STRUCTURAL_COLLAPSE`; description unchanged; ISS-0613 also 90/CRITICAL |
| S5 | Live submissions (bridge, live wire, routine bridge, normal water, two concurrent) | `.tmp_verify/live_safety_check.py` against running backend | **PASS** — bridge 90/CRITICAL; live wire 90/CRITICAL; routine bridge 12/LOW; normal water 55/MEDIUM; concurrent rows kept their own categories |
| S6 | Uncertain structural report | live submission CMP-0921 | **PASS** — `REVIEW_REQUIRED`, no category/priority invented, `review_reason` stored and rendered separately |
| S7 | Admin Portal rendering | Chromium DOM read + screenshots | **PASS** — heading is the citizen's text, Critical badge, Analysis shows Safety Override and 90/100; review card shows the reason separately. `screenshots/cmp-0914-admin-verified.png`, `screenshots/cmp-0921-admin-review.png` |

**Not run / not claimed:** a real third-party LLM provider (the configured
provider is the deterministic mock); separate Firefox/Edge/Safari runs.

---

## 0a. Translation-fix pass — 2026-10-19

Focused pass on the untranslated text reported in the three portals ("Complaint",
the admin citizen-name label, the officer location label) and on the root causes
behind it. Root causes and the file-by-file change list are in
[docs/09_MULTILINGUAL.md](docs/09_MULTILINGUAL.md) §6.

| # | Check | Exact command | Result |
|---|---|---|---|
| T1 | Localization parity gate after the fix | `python tools/i18n_build.py --check` (exit status captured directly, no pipe) | **PASS** — exit 0; `built locales/en.json: 1413 entries (595 semantic + 818 ui)`; hi 1413/1413, mr 1413/1413, 0 missing, 0 untranslated, 0 UI strings without an English entry |
| T2 | Edited JS parses | `node --check frontend/js/i18n.js`, `node --check frontend/js/design-system.js` | **PASS** — both exit 0 |
| T3 | Every page's inline script parses (all 30 HTML files, each inline block extracted and checked) | script extracting `<script>` bodies → `node --check` per block | **PASS** — 0 syntax errors |
| T4 | Live stack up | `java -jar backend/target/public-complaint-backend-0.1.0-SNAPSHOT.jar` + `python tools/noserve.py` (MariaDB 10.4 already running) | **PASS** — `GET /api/health` 200, frontend 200, real logins used for all three portals |
| T5 | Admin portal, Hindi — bell titles (previously "Complaint assigned" / "Complaint awaiting assignment" / "Review required") | Chromium DOM read on `admin-dashboard.html`, `admin-complaints.html` | **PASS** — शिकायत सौंपी गई, शिकायत को विभाग सौंपने की प्रतीक्षा है, समीक्षा आवश्यक; leftover-Latin scan (excluding ids/names/descriptions) **0 entries** |
| T6 | Admin review card (previously `WATER · WATER_DEPARTMENT`, "1 complaint waiting for review.", English aria labels) | Chromium DOM read, hi then mr via the real `#pc-lang` selector | **PASS** — header `1 शिकायत समीक्षा की प्रतीक्षा में है।`, keys शिकायत / स्थान, values `जल · जल विभाग`, `50 / 100 · मध्यम`, aria `शिकायत CMP-0019 की समीक्षा करें` …; after switching to mr: तक्रार / ठिकाण / `पाणी · पाणी विभाग`, no mixed-language row |
| T7 | Officer portal (previously "Complaint assigned to you", "Department update recorded", raw "Location" label) | Chromium DOM read on `officer-queue.html` and `officer-complaint-detail.html?id=CMP-0020` (hi + mr) | **PASS** — headers तक्रार आयडी / नागरिक / ठिकाण; titles तक्रार तुम्हाला नेमून दिली, विभागीय अद्ययावत नोंदवले; detail hint `ही तक्रार निराकरण झाले आहे — पुढे पुनरावलोकनाची गरज नाही.`; urgency/safety labels उच्च/मध्यम |
| T8 | Citizen portal ("Complaint" column, bell titles) | Chromium DOM read on `citizen-dashboard.html`, `citizen-complaint-detail.html?id=CMP-0022`, `citizen-my-complaints.html` (hi + mr) | **PASS** — th शिकायत; five bell titles Hindi; detail labels स्थान / तात्कालिकता / सुरक्षा जोखिम; my-complaints headers Marathi |
| T9 | Admin citizen-name handling | Chromium DOM read on `admin-complaints.html` (hi, mr) and the row renderer source | **PASS** — the **label** "Citizen" renders नागरिक / नागरिक; the **name cell** carries `data-i18n-skip` and is never rewritten (the only Latin text in those cells is the stored name itself, e.g. "Arjun Mehta") |
| T10 | Location values preserved | DOM comparison before/after a language switch on officer queue and review card | **PASS** — stored locations ("College main gate, Ward 7", "Ward 4 - Shivaji Nagar", "Integration Test Lane, Ward 4") are byte-identical in en/hi/mr; only the label around them changes |
| T11 | Stored ISO timestamp no longer shown raw | `pc.displayDate('2026-10-05T19:23:50')` in the live page, and the rendered resolution card | **PASS** — `5 ऑक्टो, 2026` (localized, Latin digits kept); already-formatted demo dates are returned unchanged |
| T12 | No regression in the i18n engine on pages that render before the catalogs load | console inspection on every page visited | **PASS after fix** — one real defect was found live (`labelKey` threw `hasOwnProperty` on a null index when a page rendered before the catalogs were ready; it aborted the admin review render). Fixed with an early `!ready || !reverse` return, then re-verified in T6 |
| T13 | Other-page checks re-run after the fixes (dashboard stat cards, officer dashboard, citizen detail) | Chromium DOM reads | **PASS** — stat cards Hindi (`कुल शिकायतें6अब तक कुल`), officer detail keys Marathi, citizen detail keys Hindi |

**Not run / not claimed**

| Check | Status | Reason |
|---|---|---|
| Native-speaker review of the new Hindi/Marathi strings | NOT RUN | The strings were authored by the agent; T5–T8 prove they are *wired and displayed*, not that a native speaker would word them identically |
| Firefox / Edge / Safari, real devices | NOT RUN | Only the Chromium engine available here was used |
| Live notifications for a *brand-new* complaint in a non-English language | NOT RUN | Would require inserting a test complaint into the shared demo database; the same code paths are covered by the existing rows (every title/sentence shape is exercised by rows already in the database) |

**Pre-existing data artefact (not a code defect).** Two remark rows store an
author name that a past encoding round-trip left as `K. Sharma ┬À ROAD_DEPARTMENT`
(cp437-decoded "·"). `pc.localizeAttribution` now normalises that separator for
**display only** and translates the department part; the stored value is not
rewritten. Fixing the stored bytes would be a data migration, which this pass
did not perform.

---

**Run date:** 2026-10-18 (evening completion sprint)
**Workspace:** `D:\Public-Complaint-Intelligence`
**Environment:** Java 17.0.12, Maven 3.9.16, MariaDB 10.4.32 (XAMPP), Chromium (Freebuff browser panel), Windows 11 + Git Bash.
**Pre-run safety:** full dump of `app_data` written to `.tmp_verify/backup/app_data_before_sprint_20261018_1917.sql` before any mutating check.

Every row below was executed in this session. A row marked BLOCKED was not executed and is not counted as a pass.

## 1. Build and automated suites

| # | Check | Exact command | Result |
|---|---|---|---|
| 1 | Backend clean build + full suite | `mvn -q -f backend/pom.xml clean test` | **PASS** — exit 0; aggregate of the surefire XML: **17 suites, 164 tests, 0 failures, 0 errors, 0 skipped** |
| 2 | Runnable artifact | `mvn -q -f backend/pom.xml package -DskipTests` | **PASS** — exit 0, `backend/target/public-complaint-backend-0.1.0-SNAPSHOT.jar` (54 MB) |
| 3 | Inline page script syntax (the page changed in this session) | extracted the inline `<script>` block of `frontend/admin-dashboard.html`, `node --check` | **PASS** — 1 block, 0 syntax errors |
| 4 | Localization parity gate | `python tools/i18n_build.py --check` | **PASS** — exit 0; hi 1391/1391 keys, mr 1391/1391 keys, 0 missing, 0 untranslated, 0 UI strings without an English entry |
| 5 | Table structure/alignment invariants | `python tools/check_table_alignment.py` | **PASS** — 48 passed, 0 failed (source-structure check) |
| 6 | Portal navigation and served page targets | `python tools/e2e_portal_navigation.py` | **PASS** — 77/77 checks, exit 0 |

## 2. Live startup and core workflow (real backend, real database, real browser)

| # | Check | How it was run | Result |
|---|---|---|---|
| 7 | Database connectivity | `mysql -u root` → `SELECT VERSION()` | **PASS** — MariaDB 10.4.32; `app_data`, `citizen_portal`, `staff_portal` present |
| 8 | Backend startup + health | `java -jar backend/target/…jar` (defaults, port 8080) then `GET /api/health` | **PASS** — HTTP 200 `{"status":"UP"}` |
| 9 | Frontend availability | `python tools/noserve.py`, then `GET /landing.html` | **PASS** — HTTP 200, landing page renders (screenshot taken) |
| 10 | **Full workflow: citizen → persistence → AI → priority → admin assign → officer → citizen** | `API_BASE_URL=http://localhost:8091/api MYSQL_CLI=…/mysql.exe bash tools/e2e_workflow_check.sh` | **PASS** — exit 0. Created `CMP-0882`; SQL read-back confirmed the row; admin saw the identical description; assignment wrote `WATER_DEPARTMENT` / officer `R. Menon`; officer list contained the row; officer `IN_PROGRESS` + remark persisted and appeared in the citizen view; officer `RESOLVED` + resolution text appeared in the citizen view |
| 11 | AI analysis really ran on that complaint | SQL: `SELECT category, priority_score, priority_level FROM app_data.complaints WHERE id='CMP-0882'` | **PASS** — `WATER`, score **53**, level **MEDIUM**, job row `COMPLETED attempts=1`. The provider in this environment was the deterministic mock (no `PUBLIC_COMPLAINT_AI_KEY`), so this proves the pipeline, not live-model quality |
| 12 | Priority rule matches documentation | recomputed by hand from the stored inputs (severity 7, urgency HIGH, safety MEDIUM, 200 affected, 1 report) against `RuleBasedPriority` weights 30/25/20/15/10 | **PASS** — 0.30·70 + 0.25·50 + 0.20·67 + 0.15·40 + 0.10·0 = 52.9 → **53**, exactly the stored value |
| 13 | Admin suite (staff/department CRUD, guards, notifications, recovery opt-in path) | `API=http://localhost:8091/api MYSQL_CLI="…/mysql.exe -u root" bash tools/e2e_admin_check.sh` | **PASS** — 41 passed, 0 failed, exit 0; its own cleanup removed the rows it created |
| 14 | Shared-issue / duplicate grouping suite | `API_BASE_URL=http://localhost:8091/api MYSQL_CLI=… bash tools/e2e_issue_grouping_check.sh` | **PASS** — 46 passed, 0 failed, exit 0 (grouping, counts, merge/split, shared status, cross-citizen privacy, officer department scope) |
| 15 | Anonymous and wrong-role access | curl on the live API | **PASS** — anonymous `/api/complaints` 401, anonymous `/api/admin/departments` 401, citizen token on `/api/admin/staff` 401, officer token on admin endpoints 401; citizen token on its own `/api/complaints` 200 |
| 16 | Password recovery by default (no SMTP, no opt-in) | `POST /api/auth/password/forgot` twice — known and unknown identity | **PASS** — both answered HTTP 200 with the *same* generic message; `resetToken` null in both; `mode: TOKEN`, `delivered: false`. No credential in the response. The credential row this probe created was deleted in cleanup |
| 17 | Browser: admin dashboard renders live data | Chromium, admin login, DOM measurement + screenshot | **PASS** — 6 stat cards, 8 department rows; `/api/auth/me`, `/api/complaints`, `/api/notifications` all 200; **zero console errors** on the settled page |
| 18 | Browser: admin action column aligned | DOM geometry on `admin-dashboard.html` | **PASS** — header and cell left edges/widths identical (e.g. Action column: left 607, width 149); all 8 `View Complaints` buttons sit on one line in their cells |
| 19 | Browser: citizen notification panel is a bounded preview | citizen login, DOM count | **PASS** — exactly **5** notification rows in the dashboard panel, with `View all` → `citizen-notifications.html` (full feed stays on the dedicated page) |
| 20 | Browser: responsive table behaviour at 390 px | Chromium viewport 390×800 on `citizen-dashboard.html` | **PASS** — page itself does not overflow (`scrollWidth 373 ≤ 390`); the 903 px table sits in `.pc-table-wrap` with `overflow-x: auto` and is scrollable, so no clipped columns |
| 21 | Browser: officer portal | officer login (`r.menon@…`), `officer-dashboard.html` | **PASS** — dashboard loads on live data; sidebar entries Dashboard / Complaint Queue / Review Required / Notifications / Profile / Sign out; stat cards render stacked |
| 22 | Invalid input, live | `POST /api/complaints` as a signed-in citizen with empty description, whitespace-only description, and malformed JSON | **PASS** — 400 / 400 / 400; the first returns `{"success":false,"message":"Please enter a complaint description.","status":400,...}`, so the caller gets an accurate message and nothing is stored |
| 23 | Missing-location submission (deliberately probing the contract) | `POST /api/complaints` with a valid description and `"location":""` | **201 — accepted.** Not treated as a defect: `docs/02_SRS.md` §8 leaves the location field to the final UI design and only forbids *misleading* location data, and the service stores a deliberate empty value rather than inventing one. The citizen form itself marks Location required (≥4 characters) and validates it client-side, so every UI submission carries a location while the API stays permissive for other callers. Recorded here because the API and the form disagree — API permissive, form strict |
| 24 | The **documented** startup path from `README.md` | `SERVER_PORT=8092 mvn -f backend/pom.xml spring-boot:run` | **PASS** — started in 4.3 s and served `GET /api/health` 200 on port 8092; the run was time-boxed and shut down afterwards. The long-lived instance used for the checks above was the packaged jar on the default port 8080 |

## 3. Defect found and fixed in this session

| Defect | Root cause | Fix | Verification |
|---|---|---|---|
| **Admin dashboard stat cards ran together as one line** — rendered “TOTAL COMPLAINTS41all departments →” with the value jammed between the label and the hint | The card anchor carried Bootstrap's `d-block`, whose `display:block !important` beat `.pc-stat-card`'s `display:flex` (Bootstrap utilities are `!important`), so the three spans flowed inline instead of stacking | `frontend/admin-dashboard.html` — removed the redundant `d-block` utility from the stat-card link, with a comment explaining the conflict | Re-measured in Chromium: card is `display:flex` column, label/value/hint at tops 167 / 188 / 219 px (no overlap); screenshot confirms the intended stacked card. Re-ran checks 3–6 afterwards: all still pass |

## 4. Not run or blocked (not counted as passes)

| Check | Status | Reason and limitation |
|---|---|---|
| Live third-party AI classification | BLOCKED | `PUBLIC_COMPLAINT_AI_KEY` is not set in this environment; every analysis above came from the deterministic mock provider. Do not present mock output as live-model accuracy |
| Real SMTP delivery of a reset mail | BLOCKED | No mail provider credentials. The default contract (no token in any response, generic message) was verified; delivery was not |
| Restart durability re-check on a synthetic row | NOT RUN | Requires a write into the shared demo database that the task told us not to leave behind; the 2026-10-16 pass already proved restart durability with intact data |
| Cross-browser / physical-device matrix | NOT RUN | Only the Chromium engine available in this environment was used. No Firefox/Edge/Safari or real phone was tested |
| HTTP status for an authenticated-but-unauthorized **staff** role | OPEN (cosmetic) | A citizen or officer token on an `/api/admin/**` route returns **401** (via `UnauthorizedAccessException`), not 403. Access is correctly denied; only the status code is imprecise. Left unchanged because it is wired through the shared exception mapping and the frontend reacts to 401 by signing the user out |

## 5. Data hygiene after the runs

The verification scripts write real rows. Everything this session created was removed with a marker-scoped script (`.tmp_verify/cleanup_test_rows.sql`, kept as evidence), never a broad delete:

- Removed: the 17 grouping rows (`PCGROUPINGE2E` marker), the workflow row `CMP-0882`, the missing-location probe row `CMP-0901` (row 23 — it was a real, accepted submission, so it had to go like any other test row) with their remarks/jobs/notification receipts, and the one reset credential issued by the recovery probe.
- Shared issue `ISS-0021` was **kept** — `CMP-0882` had joined it, but it still holds real complaints; only issues left empty (ISS-0592…ISS-0599) were dissolved with their fingerprints/events.
- Counts before the session and after cleanup are **identical: 23 complaints / 21 issue groups**; 0 empty groups, 0 orphan jobs, 0 orphan remarks, 0 orphan fingerprints.
- Pre-existing demo row `CMP-0022` (2026-10-12) was deliberately left untouched, as before.

## 6. Scope statement

Compilation and the unit/web test suite prove the code builds and its isolated behaviours hold; rows 10–24 are the live end-to-end, invalid-input and browser evidence. Items 4 and 5 in §4 are the honest gaps: no live AI provider, no real SMTP provider, and a single browser engine. No application behaviour was changed except the one documented CSS-class fix in §3.
