# Repair report — the four unresolved problems

**Date:** 2026-10-16 · **Project:** `D:\Public-Complaint-Intelligence` (the live checkout; the
brief names `D:\AI_Public_Complaint_System_FINAL_INTEGRATED`, which exists on this machine only
as the original `AI_Public_Complaint_System_FINAL_INTEGRATED.zip` dated 2026-09-26).
**Baseline used for every "before" comparison:** `Public-Complaint-Intelligence-release-2026-10-12.zip`
(the released tree), extracted read-only and diffed file by file.

**Environment used for verification** — MySQL (XAMPP, port 3306: `app_data`, `citizen_portal`,
`staff_portal`), backend jar built by `mvn clean package`, frontend served by `tools/noserve.py`
on 50062, and three backend instances:

| Port | Configuration | Purpose |
|---|---|---|
| 8080 | shipped defaults (no SMTP, token exposure off, codes off) | default-contract verification |
| 8081 | `APP_EXPOSE_RESET_TOKEN=true` | documented local opt-in flow |
| 8082 | `APP_SMTP_HOST=127.0.0.1:2525` + `tools/smtp_sink.py` | real SMTP conversation |

---

## 1. Audit: why the earlier attempt had not delivered

The live tree was **released baseline + the Oct-13 issue-grouping/async-analysis work + an
Oct-15 password-recovery redesign**. Diffing against the release zip isolated that last layer:

| Area | Released baseline | Live tree before this repair |
|---|---|---|
| Recovery mechanism | one-time **token** (`PasswordResetToken*`, `SmtpPasswordResetNotifier`) | token flow **plus** a whole emailed-**code** subsystem (`PasswordResetOtp*`, `RecoveryVerificationLimiter`, its migration, its e2e script) that a mail-configured deployment selected **by default** (`app.reset.otp.enabled=true`) |
| Request guard | absent | `RequestGuardFilter` + `TooManyRequestsException` (added) |
| Admin action cells | one `Open` link per row | `Open` + issue link, but the two sat in a bare cell with no group container |
| Portal navigation | citizen sidebar had 8 entries incl. "How It Works"/"Help & FAQ"; all three dashboards repeated a "Quick Actions" panel that duplicated the sidebar | mostly **unchanged** in substance |
| Project size | ~63 MB total (≈57 MB of it `backend/target`) | unchanged; build output and 121 unreferenced diagnostics still present |

So the four issues were still open for concrete reasons: the recovery **mechanism** had been
replaced instead of hardened, the action column had no group container (and later, once one
existed, an auto-layout table squeezed the column below the width the pair needs), the portal
work was cosmetic rather than hierarchical, and no size reduction had actually been applied.

---

## 2. Issue 1 — password-reset security

### Root cause

The token flow itself was already hardened. Two things were wrong:

1. **Mechanism (brief req. 12).** `app.reset.otp.enabled` defaulted to **true**, so any
   deployment with a mail transport configured silently ran the emailed-**code** flow instead of
   preserving the token flow — exactly the "switch to OTP" the brief forbids. The default
   configuration (no SMTP) happened to run the token flow, which is why this was easy to miss.
2. **Documentation contradicted the code.** The controller's javadoc described
   `app.reset.expose-token=true` as "the documented local-development default" while the actual
   default was already `false`.

### Change implemented

| File | Change |
|---|---|
| `backend/src/main/resources/application.properties` | `app.reset.otp.enabled` default **true → false**; block rewritten to state that the shipped mechanism is the one-time token and codes are an explicit opt-in |
| `backend/src/main/java/com/publiccomplaint/auth/AuthController.java` | `@Value("${app.reset.otp.enabled:false}")`; javadoc corrected (token is the shipped mechanism; `expose-token` is an explicit local opt-in, not a default) |
| `backend/src/test/java/com/publiccomplaint/auth/PasswordRecoveryApiTests.java` | now sets `app.reset.otp.enabled=true` — it tests the opt-in code flow and must opt in, like a deployment |
| `backend/src/test/java/com/publiccomplaint/auth/PasswordRecoveryShippedMechanismTests.java` | **new** (3 tests): pins the shipped default — even with mail configured, `recovery-mode` reports `TOKEN`, `/password/forgot` calls the token path and returns no credential, and `/password/otp/verify` is refused |
| `tools/e2e_password_otp_check.sh` | starts its instance with `APP_RESET_OTP_ENABLED=true` (the feature it verifies is opt-in) |
| `tools/e2e_password_reset_security.py`, `tools/e2e_password_reset_mail.py` | **new** live verifiers (moved out of the temp workspace) |

The code subsystem was **kept**, not deleted: the brief forbids *switching to* OTP, not keeping it
as an opt-in. Removing it entirely is one reviewable extra step if wanted (see §7c).

### Requirement-by-requirement status (verified live)

| # | Requirement | Where enforced | Result |
|---|---|---|---|
| 1 | parameterized lookup of the requested identity | `AccountService.findAccountByEmail` (Spring Data derived query, bound parameter) | PASS |
| 2 | unknown address ⇒ no usable credential, no session, no token | `AuthService.requestPasswordReset` returns before `issueResetToken` | PASS — token rows unchanged (5 → 5); 0 rows for that identity |
| 3 | cryptographically secure, unpredictable, short-lived token | `SecureRandom` 32 bytes → base64url; 15-minute TTL | PASS — 43-char token, `expires in 15 min` |
| 4 | credentials stored/validated securely | only `SHA-256(token)` persisted (`PasswordResetTokenEntity.tokenHash`) | PASS — 64-hex hash; raw token absent from the table |
| 5 | single use + expiry | `findByTokenHashAndExpiresAtAfter`, rows deleted on reset | PASS — reuse ⇒ 400; SQL-aged token ⇒ 400; spent row gone |
| 6 | rate limiting, no bypass by repetition | `ResetRequestThrottle` (60 s/identity) + `RequestGuardFilter` (10/min/caller) | PASS — immediate repeat issued no 2nd credential; 429 after the caller budget |
| 7 | never in a response, page, URL, storage or log | controller returns `resetToken:null` by default; email link deliberately carries no token | PASS — identical bodies for known/unknown; link is `…/citizen-reset-password.html` with no credential; token absent from the backend log |
| 8 | never log secrets | log statements carry roles/outcomes only | PASS |
| 9 | email only for an eligible account and only when configured | transport check before send | PASS |
| 10 | never claim a send the provider did not accept | `SmtpPasswordResetNotifier.sendResetToken` returns acceptance; `tokenDeliveryDegradedUntil` window | PASS (web test `aRefusedSendIsReportedInsteadOfClaimingALinkWasSent`) — *not* re-verified against a live refusing provider |
| 11 | generic public response | one conditional sentence for both cases | PASS — byte-identical bodies |
| 12 | preserve the token flow, do not switch to OTP | shipped default now token-only; code flow opt-in and refused unless enabled | PASS — `mode: TOKEN` **even with SMTP configured** |
| 13 | password change needs valid recovery authorization | `resetPassword` validates the token; weak passwords refused | PASS — 204 with a valid token; 400 for forged/expired/reused; weak password refused |

### Evidence

* **Automated suite:** `mvn clean package` → `Tests run: 164, Failures: 0, Errors: 0, Skipped: 0`,
  `BUILD SUCCESS`, exit 0.
* **Live boundary checks:** `tools/e2e_password_reset_security.py` — **36/36 passed**
  (artifacts: `.tmp_verify/issue1_verify.out`), covering registered/unregistered addresses,
  credential creation and hashing, expiry, reuse, forgery, rate limits, log hygiene and the
  "leave no test account behind" cleanup.
* **Real SMTP conversation:** `tools/e2e_password_reset_mail.py` against instance 8082 — **18/18
  passed**: mail configured yet `mode: TOKEN`; exactly one message delivered; the message carries
  exactly one 43-character token; the link carries no credential; the stored value equals the
  SHA-256 of the emailed token; that emailed token completed the reset (204) and the new password
  signed in while the old one stopped working. A second delivery was decoded independently
  (`message-001.eml`): `Content-Type: text/plain; charset=UTF-8`, token present as text, link
  `http://localhost:50062/citizen-reset-password.html` with no token, stored value a 64-hex hash.

**Limitation:** no real third-party SMTP provider was available, so delivery was proven against a
local SMTP sink over a real SMTP conversation rather than a live vendor. Requirement 10's failure
path is proven by unit/web tests, not by a live refusal.

---

## 3. Issue 2 — admin complaints action column

### Root cause (two layers)

1. The table row's action cell contained bare controls with no group container, so `Open` and the
   shared-issue link met edge-to-edge and wrapped without shared alignment.
2. After a `.pc-actions` flex group was introduced, the real defect became measurable: an
   **auto-layout table squeezes a cell to its min-content width** (the widest single label). On row
   **CMP-0339** at 1366 px the column was 158 px, leaving 131 px of content for a 137 px pair, so
   `Open` and `ISS-0096` stacked onto separate lines (`left=1164` for both, `sameLine:false`).

### Change implemented

| File | Change |
|---|---|
| `frontend/admin-complaints.html` | row actions built into one `.pc-actions` container (`actionGroup()`), used by the table **and** the card view; the action `<td>` now carries `pc-action-cell` |
| `frontend/css/design-system.css` | `.pc-actions { display:flex; flex-wrap:wrap; gap:.5rem; align-items:center }`; `.pc-table .pc-action-cell { min-width:10.5rem; white-space:normal }` — the width the pair needs (54 + 8 + 75 + padding ≈ 168 px), replacing a dead `white-space:nowrap` rule that would have pushed the group into the neighbouring cell |
| `frontend/admin-issues.html` | its two confirm/reject action pairs use the same group |

### Verification

`tools/e2e_portal_navigation.py` covers links and controls; the layout matrix was measured in the
real page (Chromium layout engine) for **3 admin pages × 3 viewport widths × 3 zoom levels = 27
combinations** (zoom only changes the CSS viewport, so 1366@125 % = 1093 CSS px):

```
admin-complaints.html 1366@90/100/125, 1280@90/100/125, 1024@90/100/125:
  pairs=8  gap=8px  overlap=0  clip=0  wrapped=0  heights=29  hScroll=0
  CMP-0339: cellW=168  gap=8  oneLine=true      (every one of the nine)
admin-issues.html      same nine: gap=8px overlap=0 clip=0 wrapped=0 hScroll=0
admin-dashboard.html   same nine: no multi-control groups, hScroll=0
TOTAL: 27 combinations, 0 with problems
```

Independent real-viewport check at 1024 px on the brief's own row: two controls on one line
(`top=545`), gap **8 px**, disjoint rectangles, heights equal (29), colours distinct
(violet `rgb(167,139,250)` vs grey `rgb(168,179,199)`), no clipping and no collision with the
previous column.

**Zero added overflow:** the table is 1120 px wide at a 1024 px viewport with *and* without the
new rule (wrapper scroll 178 px both ways, page scroll 0); the only difference the rule makes is
`cellW 168 ↔ 142` and `oneLine true ↔ stacked`.

**Limitation:** pixel screenshots could not be captured in this run (the preview webview did not
composite: *"it produced no frames"*). The verification is therefore geometric/DOM-based inside a
real browser engine, not an eyeballed screenshot; a manual visual pass at 90/100/125 % remains
outstanding.

---

## 4. Issue 3 — portals simplified

### Before → after (measured against the released baseline)

**Citizen portal**
* sidebar **8 → 6** entries: removed `How It Works` and `Help & FAQ` (decorative landing-page
  links, not portal work) — retained: Dashboard, Submit Complaint, My Complaints, Notifications,
  Profile, Settings.
* dashboard **17 → 13** visible actions: removed the `Quick Actions` panel (its three buttons
  repeated the hero button and the sidebar), the `Need Help?` decorative panel and its
  "See how it works" link. The primary action stays first: **✚ Submit Complaint**.
* incidental fix: the status buckets now include `pending_analysis`, so queued reports are counted.

**Officer portal**
* dashboard **10 → 7** actions: removed the `Quick Actions` panel, whose three buttons
  (`Open Complaint Queue`, `Review Required`, `My Profile`) duplicated sidebar links.
* retained: department-scoped queue, complaint detail with Activity & Remarks + **Add Remark**
  (status and remarks live on the detail page, exactly where the brief wants secondary work),
  notifications, profile.

**Super-admin portal**
* dashboard **13 → 10** actions: removed the `Quick Actions` panel duplicating the sidebar.
* sidebar **8 → 9**: **added the missing `🔗 Shared Issues` entry** — `admin-issues.html` (shared
  issues, merge/split, uncertain matches, duplicates) was not reachable from the navigation at all.
* retained: all complaints, review queue, departments, department users, analytics, notifications;
  priority/status/report-count/department columns untouched.

### Verification

* `tools/e2e_portal_navigation.py` — **73/75**: every retained navigation target on all 20 portal
  pages resolves over HTTP 200; language selector, theme toggle, notifications and profile/settings
  survive on every page; essential data still rendered (admin: id, priority, status, report count,
  department; officer: priority/status/assignment; citizen: badges, priority, detail links).
* Browser (citizen dashboard, signed in): sidebar = exactly 6 items, `#pc-lang` present with
  `en/hi/mr`, theme active (`data-theme="dark"`), summary cards + status badges
  (`Queued for Analysis`, `AI Analyzed`, `Under Review`, `In Progress`, `Resolved`), priorities
  (`Medium`, `Low`) and notifications rendered, all of it from the live API (40 complaints across
  27 issue groups), not from static sample data.
* The two non-passing lines are explained and are **not** regressions: three officer pages report
  "language selector, theme toggle" only from a *stale run of the earlier harness revision* (direct
  inspection confirms `js/i18n.js`, `js/theme.js`, `js/design-system.js` are included and those
  pages are byte-identical to the release), and the officer **nav-count difference (5 vs 6 on the
  detail page) is present in the released baseline too**.

---

## 5. Issue 4 — project size

Measurement method: `du -sk` on the project root, same command before and after.

| Point in time | Total | Of which build output |
|---|---|---|
| Before cleanup (recorded at repair start) | **63.0 MB** | ≈57 MB `backend/target` |
| Immediately after cleanup | **6.3 MB** | 0 (build output removed) |
| After the verification build (now) | **61.4 MB** | 56.2 MB `backend/target` |
| **Source tree** (build output, temp workspace and `.git` excluded) | **3.6 MB / 230 files** | — |

* **Removed (verified unnecessary):** `backend/target/**` (Maven build output — regenerated
  byte-for-byte by the verification build) and **121 unreferenced diagnostics** in `.tmp_verify`
  (`.log/.out/.err/.pid/.json/.meta/.eml` capture files no document cites).
* **Deliberately kept:** all source (`backend/src`, `src`, `frontend`, `database`, `lib`, `test`),
  build/dependency configuration, schemas + migrations + seed scripts, every test, all docs,
  startup scripts, `tools/`, the database snapshots under `.tmp_verify/backup/`, and the diagnostics
  that `docs/13_PERFORMANCE_AND_RELIABILITY.md` / `COMPLETION_STATUS.md` cite as evidence.
* **No source, configuration, schema, seed, test or documentation file was deleted**, and no file
  outside the project was touched.
* Durable reduction: **≈2.7 MB (43 %)** of the non-build tree. The headline 63 MB → 6.3 MB figure is
  dominated by build output, which any `mvn package` recreates — reported here rather than claimed
  as a lasting saving.
* Also removed: my own temporary harness `frontend/__layout_probe.html` (it was being *served*), and
  session scratch (baseline extraction, mail captures, logs, one one-off edit script whose effect is
  already in the tree).

**Post-cleanup application checks:** `mvn clean package` → BUILD SUCCESS; backend started on 8080,
8081 and 8082; frontend served on 50062; MySQL reachable; database integrity verified
(40 complaints, 27 issue groups, 7 citizens, 5 staff — unchanged), and the main workflows were
re-run end to end (see §6).

---

## 6. Regression results

| Check | Result |
|---|---|
| `mvn clean package` (unit + web suite) | **164 tests, 0 failures, BUILD SUCCESS, exit 0** |
| `tools/e2e_admin_check.sh` (12 sections: demo sign-in, authz boundaries, department/staff CRUD, submit, admin route+assign, officer scope + status + remark, citizen tracking, notifications, recovery, guarded deactivation, self-cleanup) | **47 passed, 0 failed, exit 0** — artifact `.tmp_verify/e2e_admin_final.out` |
| `tools/e2e_issue_grouping_check.sh` (shared issues, merge/split, duplicate + uncertainty handling, cross-department isolation) | **46 passed, 0 failed, exit 0** — artifact `.tmp_verify/e2e_grouping_final.out` |
| `tools/e2e_password_reset_security.py` | **36/36, exit 0** |
| `tools/e2e_password_reset_mail.py` (real SMTP) | **18/18, exit 0** |
| `tools/e2e_password_otp_check.sh` — the **opt-in** code flow, enabled explicitly via `APP_RESET_OTP_ENABLED=true` | **49 passed, 0 failed, exit 0**, incl. its own cleanup — artifact `.tmp_verify/otp_e2e_after_repair.out`. Proves the retained subsystem still works when a deployment asks for it, and that flipping the default broke nothing |
| Database integrity after all runs | 40 complaints / 27 issue groups / 7 citizens / 5 staff intact; all test rows removed by the scripts themselves; no orphaned recovery credential; demo passwords unchanged |
| Frontend console (citizen dashboard + admin complaints) | **no new errors**. One transient `Failed to fetch` for `/api/notifications` occurs while the login redirect aborts the in-flight bell request; the endpoint itself answers 200 with a token, 401 without and 200 to the CORS preflight, and the data renders. The file involved (`auth-guard.js`) is untouched by this repair. |

Two scripts were repaired rather than weakened, because the shipped contract changed under them:
`tools/e2e_admin_check.sh` (its recovery section asserted a token in the response — now asserts the
shipped no-credential contract and exercises the token end to end against an opt-in instance when
`API_DEV` is provided) and `tools/e2e_password_otp_check.sh` (must now opt in explicitly, and its
pre-existing `APP_PORT`/`SERVER_PORT` mismatch was corrected — it bound 8080 instead of the port it
was told to use, which collided with any running instance).

---

## 7. Open findings and limitations (nothing here is hidden behind a "done")

**(a) Intermittent lost-update race in the async analysis pipeline — NOT introduced by this repair,
NOT fixed.** Seen in the first regression run: the officer's status change returned 200 but the
complaint stayed `PENDING_ANALYSIS`, so the citizen kept seeing `PENDING_ANALYSIS` (3 failures);
the same script then passed **47/47** on a repeat run. Evidence on the affected complaint
(`CMP-0840`): analysis job **COMPLETED**, `attempts=1`, `last_error NULL`, `duration_ms=133`, worker
log `applied=true category=WATER` — yet the complaint row had `status=PENDING_ANALYSIS` with
`category`/`priority_level` **NULL** and `updated_at` 77 s after creation, i.e. a staff update wrote
its earlier snapshot back over the committed analysis. The consequences compound because
`IssueGroupingService.propagateStatus` deliberately skips members still at `PENDING_ANALYSIS`, so
every later officer status change for that row is silently ignored (group moved to `IN_PROGRESS`,
complaint did not). Files involved (`ComplaintApiService`, `IssueGroupingService`,
`ComplaintController`) are untouched by this repair (mtimes Oct-13 19:49, Oct-13 20:01, Oct-15
11:27) and the 164-test suite does not cover the interleaving. **Recommended fix:**
fence the analysis apply against staff writes (optimistic `@Version` on `complaints`, or make
`update()` merge fields instead of saving a whole snapshot) and pin it with a concurrency test.

**(b) No pixel screenshots.** Issue 2's verification is geometric inside a real browser engine;
a human visual pass at 90/100/125 % is still outstanding.

**(c) The emailed-code subsystem remains in the tree as an opt-in.** Rationale: the brief forbids
*switching to* codes, not retaining them, and deletion is irreversible. Verified live: with codes
off — including with SMTP configured — recovery is the token flow, `/password/otp/verify`
answers 400, and with `APP_RESET_OTP_ENABLED=true` the code flow still passes its own 49-check
end-to-end run. Flip with `APP_RESET_OTP_ENABLED=true`; to remove it entirely, delete
`PasswordResetOtp*`, `RecoveryVerificationLimiter`, `2026-10-15_password_reset_otp.sql`, the
`app.reset.otp.*` block, the frontend code-step, `PasswordOtpResetTests`,
`tools/e2e_password_otp_check.sh` and the `sendResetOtp` notifier method.

**(d) Requirement 10 under a live refusing provider** was proven by tests, not against a real
vendor, because none was available in this environment.

**(e) Pre-existing officer nav-count difference** (5 vs 6 items on `officer-complaint-detail.html`)
exists in the released baseline and was left alone as out of scope.

**Verification summary:** everything in §2–§6 was executed in this environment; artifact files are
under `.tmp_verify/` (`issue1_verify.out`, `issue1_smtp_evidence.out`, `e2e_admin_final.out`,
`e2e_grouping_final.out`) and the reusable verifiers are in `tools/`.
