# 09 — Multilingual UI (English / हिन्दी / मराठी)

Status: **complete**. Last verified **2026-10-19** against the live stack (MariaDB 10.4 on
3306, Spring Boot on 8080, static frontend on 50062). Every user-reachable page was audited
in a non-English language; the parity gate is green for both translations.

```
python tools/i18n_build.py --check
built locales/en.json: 1413 entries (595 semantic + 818 ui)
hi: 1413/1413 keys, 0 missing, 0 untranslated
hi: 0 UI strings have no English catalog entry
mr: 1413/1413 keys, 0 missing, 0 untranslated
mr: 0 UI strings have no English catalog entry
exit status: 0
```

**2026-10-19 finding and repair.** Three classes of text were still English on translated
pages; all three were fixed at the mechanism, not per word (see §6):

1. **Notification titles and request sentences sent by the backend** — the closed vocabulary
   in `NotificationService` (`Complaint assigned`, `Complaint awaiting assignment`,
   `Review required`, `Complaint assigned to you`, `New complaint in your department`,
   `Department update recorded`, and the two request sentences
   *“This complaint needs a department assignment.”* / *“This complaint is assigned to you.
   Review it and update its status.”*) had no catalog entry, so `pc.i18n.txt` returned them
   unchanged. That is why the word “Complaint” survived in all three portals.
2. **`pc.labelize` did not consult the catalog.** Whole columns rendered internal tokens:
   the admin review card showed `WATER · WATER_DEPARTMENT`; urgency/risk cells and filter
   chips showed English (`High`, `Not Analyzed`).
3. **Sentences composed with data** (counts, complaint ids, department names) were built by
   string concatenation in `admin-review.html` / `citizen-submit-complaint.html`, so the DOM
   pass could never re-match them.

**2026-10-16 finding and repair.** The gate was *failing* when this pass ran: the English
catalog had grown to 1391 entries (571 semantic + 820 ui) while `hi.json`/`mr.json` still
held 1368, so 23 recovery and shared-issue strings — `ui.request_a_reset`,
`ui.enter_the_6_digit_code_we_emailed`, `ui.verify_code`, `ui.your_reset_token_is_ready`,
`ui.open_shared_issue` and the like — rendered in English on an otherwise translated page.
All 23 now have Hindi and Marathi entries, and the gate is green as shown above.
The gate is genuinely enforced, not advisory: deleting a single key makes it exit 1
(verified: `hi: 1390/1391 keys, 1 missing → first missing: ui.6_digit_code`, exit status 1).
The 2026-10-10 block quoted below is the historical record, not the current figure.

---

## 1. The contract: copy is translated, data is not

| Translated (UI copy)                                              | Never rewritten (data)                                   |
|-------------------------------------------------------------------|----------------------------------------------------------|
| Page titles, headings, labels, hints, buttons, empty states        | Complaint id (`CMP-0003`), description, summary, location |
| Status / priority / urgency / risk / category / department / role tokens | Citizen and officer names, officer designations     |
| Notification sentences (frame only)                                | The complaint data embedded inside those sentences       |
| Composed counters, pagination lines, timeline lines, chips         | Numbers, scores, dates' digits, `assigned_officer_id`    |
| Relative times, month names, weekday names                         | Internal tokens themselves (stored values never change)  |

Internal tokens are the backend's vocabulary (`ROAD_DEPARTMENT`,
`STREETLIGHT`, `under_review`, `NOT_ANALYZED`, …). The API and the database keep
sending them; only the *label* is localized — e.g. `ROAD_DEPARTMENT` renders as
"Road Department" / "सड़क विभाग" / "रस्ता विभाग", and the stored value is
untouched. This is what makes the audit meaningful: a Hindi sentence that
contains `CMP-0003` or a citizen's name is correct, not a miss.

## 2. How the localization layer works

* `frontend/locales/_en_semantic.json` — hand-authored semantic vocabulary
  (`common`, `nav`, `status`, `priority`, `urgency`, `safetyRisk`, `category`,
  `department`, `role`, `table`, `filters`, `forms`, `messages`, `auth`,
  `dashboard`, `officer`, `admin`, `citizen`, `notifications`, `problemType`,
  `detail`, `landing`, `ui`).
* `tools/i18n_scan.py` — finds user-facing strings in the HTML/inline JS.
* `tools/i18n_build.py` — generates `frontend/locales/en.json` (semantic
  vocabulary + a `ui` section that is an exact copy of every scanned string),
  then prunes stale keys from `hi.json`/`mr.json` and runs the parity gate.
  `--worksheet <lang>` lists what a language still needs.
* `frontend/js/i18n.js` — loads the three catalogs, exposes `pc.t(key, params,
  fallback)` and `pc.i18n.label(kind, token)`, runs the DOM pass over
  text/attributes, watches the DOM with a `MutationObserver` (so text rendered
  later still gets translated), remembers each translated node's key so a
  language switch can re-translate it, and persists the choice in
  `localStorage["pc.lang"]`. `#pc-lang` is the selector on every page.
* Composed sentences (things no exact-match pass can reach: "3 unread of 5
  total", "Category Street Lighting · priority High (71/100)", "K. Sharma ·
  Road Department", notification bodies) are rebuilt from `pc.t` templates.
  Pages that render such text register their renderer with
  `pc.i18n.onLangChange(fn)`, which runs once the catalogs are ready and again
  on every language change — a first paint before the catalogs load would
  otherwise bake in the English fallback permanently.
* `pc.renderNotificationDropdown` / `pc.renderNotificationPage` keep a registry
  of the lists they rendered and rebuild them on language change, so no page
  needs to remember to do that for its bell.

## 3. What this pass changed

Frontend only (the backend, database and API were not modified).

**Engine**
* `frontend/js/i18n.js` — `pc.i18n.label()` resolves a canonical token to the
  mixed-case catalog key case-insensitively (`NOT_ANALYZED` →
  `category.notAnalyzed`) instead of pretty-printing the raw token.
* `frontend/js/design-system.js`
  * 16 notification body templates for the demo fixtures and the remaining
    server shapes (review queue, rejected with note, department backlog, new
    officer onboarded, queued, marked-`STATUS` after …, awaiting review, admin
    reviewed, moved from X to Y, received without label, now in progress,
    assigned to department, resolved with photo, closed after resolution,
    commented with quote, AI summary line).
  * `pc.deptLabel(value)` — department label for either a token or the server's
    display name; `pc.localizeAttribution("P. Iyer - Electrical Department")`
    for remark attributions.
  * `pc.formatDate`/`localizeTime` now accept lowercase `am/pm` server stamps.
  * Notification-list registry + re-render on catalog-ready/language change.
* `frontend/js/auth-guard.js` — the "Name · Department" / "Name · Super Admin"
  header slots, the sidebar department slot and the "your department" inline
  text now use catalog labels (`role.admin`, `pc.deptLabel`) and are re-filled
  once the catalogs are ready; the cross-portal notice's role names are
  localized too.

**Pages** (composed strings routed through templates/labels, plus
`onLangChange` render hooks where the page builds its own text)
* Admin: dashboard (stat cards, department table, "% of all (n)"), complaints,
  users (count badge), departments (Parks label, empty roster), analytics
  (category axis labels came from `pc.labelize` — now `pc.i18n.label`), review,
  notifications (unread summary), complaint detail (Problem Type label, AI
  timeline line, "Assigned to {name}", routed/handled lines, officer hint,
  remark attribution).
* Officer: dashboard (greeting, "priority" stat hint, waiting count), queue
  (category label, citizen line, "Assigned to {name}", pagination), complaint
  detail (same set as admin), notifications, profile (department label).
* Citizen: dashboard, submit-complaint, my-complaints (count, pagination,
  chips, aria), complaint detail (stage badge, AI lines, remark attribution),
  notifications, profile, settings.
* Landing page: hero paragraph, About paragraph, disclaimer line — long
  marketing paragraphs are added explicitly because the scanner caps indexed
  strings at 200 characters.

**Vocabulary added**: `problemType.*` (8 AI problem types), `detail.*`,
`landing.*`, `category.ELECTRICITY`, `category.PARK`, `department.PARK_DEPARTMENT`,
`department.GENERAL_DEPARTMENT`, `admin.userCount`, `admin.noActiveOfficers`,
`officer.hintPriority`, `common.andSentence`, `forms.uncertain`.

## 4. Verification performed

* **Gate (2026-10-10)**: `python tools/i18n_build.py --check` → 1280/1280 keys for
  `hi` and `mr`, 0 missing, 0 untranslated, and every scanned UI string has an English
  entry. The gate is an enforced check, not a report: a missing key makes it exit non-zero
  (verified 2026-10-16 by deleting one key). Current reading: **1391/1391** (see the top of
  this document).
* **Gate (2026-10-14, shared issues)**: after the shared-issue feature (issue
  groups, merge/split, uncertain-match review, the admin "Shared Issues" page
  and the report-count columns on every portal) the gate reported `1380/1380`
  keys for `hi` and `mr`, 0 missing, 0 untranslated. The feature added the
  `issues.*` namespace (report and reporter counts, the filter summary, the
  detail card, the merge/split prompts, the citizen shared-issue banner) plus 60
  `ui.*` keys found in the new page.
* **Gate (2026-10-16)**: the 1380/1380 reading above was taken *before* the
  password-recovery screens and the shared-issue link added further English
  strings; by this pass the gate was failing with 23 missing translations (see
  the block at the top of this document). They are translated now, so the current
  reading is **1391/1391, 0 missing, 0 untranslated**, exit 0.
* **Two composition rules the shared-issue work confirmed.** (1) A sentence that
  carries data must be a `{placeholder}` template called through
  `pc.t(key, params, fallback)`: the DOM pass only re-matches exact English
  source strings, so a concatenated `"3 reports"` could never be translated.
  (2) A page that builds its own text must register `pc.i18n.onLangChange`, or
  its composed text stays in the previous language after a switch — this was
  observed on the admin Shared Issues page and fixed there. Input hints that
  live inside JS-built `innerHTML` are invisible to the scanner, so they were
  added to the semantic vocabulary by hand (the DOM pass then translates both
  the generated input and the static filter input that shares the string).
* **Scanner fix (2026-10-14).** A CSS class list passed as a helper argument
  (`el("span", "pc-meta d-block", ...)`) was being indexed as UI copy. The
  scanner now rejects a whole string made of two or more hyphenated lower-case
  tokens, so no such string can appear as an untranslatable catalog entry.
* **Department labels (2026-10-14).** A department code is always shown through
  `pc.deptLabel(...)` / `pc.i18n.label("department", ...)`, never as its raw
  token. Two controls still wrote the token and were fixed: the department
  selector on the admin complaint list (`opt.textContent = d`) and the officer
  picker on the admin Shared Issues page (a name followed by the raw code). A
  code with no catalog label now renders as a readable label instead of an
  ALL-CAPS token — reachable in practice because the legacy mock AI suggests
  `ELECTRICITY_DEPARTMENT` while the deterministic assigner and the database
  both use `ELECTRICAL_DEPARTMENT`. The selector's option *values* stay the
  internal tokens the API filters on, and the options are rebuilt on
  `pc:language-changed` because a composed label is not re-matched by the DOM
  pass.
* **Document encoding repair (2026-10-14).** `docs/09_MULTILINGUAL.md` and
  `frontend/README.md` held UTF-8 text that had been decoded as cp1252 at some
  earlier point: em dashes, arrows, box-drawing characters in the frontend file
  tree and Devanagari words such as "हिन्दी" were showing as latin-1 mojibake.
  Only those runs were decoded back to UTF-8, in place; the line count and all
  ASCII bytes are unchanged.
* **Browser audit (2026-10-14)**: admin Shared Issues (table, filter summary,
  detail card, merge, split, confirm/reject, success and failure toasts, input
  hints), admin complaint list, officer queue (table and card), citizen list and
  citizen complaint detail — each in Hindi and Marathi, including a live
  language switch on the same page. The pages were served by the project's own
  static server against a read-only stub of the REST API (MySQL was not running
  in that session); the real backend for the same code is covered by the Maven
  suite (**122 tests, 0 failures, 0 errors**) and the 12 plain-Java smoke suites
  (**433 checks, 0 failed**).
* **Syntax**: `node --check` on every edited JS file.
* **Backend regression (2026-10-14)**: `mvn -f backend/pom.xml test` →
  `Tests run: 122, Failures: 0, Errors: 0`, `BUILD SUCCESS`; an earlier,
  smaller revision of the suite is why older notes in this repository quote
  23 / 70 / 92 tests for the same command.
* **Browser, live backend, real logins** (citizen `arjun.mehta@example.com`,
  officer `k.sharma@roaddept.example.com`, admin `s.verma@portal.example.com`)
  — every reachable page audited in Hindi and/or Marathi by scanning the
  rendered DOM for Latin-script text nodes that are not catalog copy:

  | Portal | Pages audited | Result |
  |---|---|---|
  | Public | landing (hi), index (redirects to landing) | 0 leftovers |
  | Auth | citizen login/register/forgot/reset (hi), officer login (mr), admin login (hi) | 0 leftovers |
  | Citizen | dashboard (hi), submit (hi), my-complaints (hi+mr), detail (mr), notifications (mr), profile (mr), settings (mr) | 0 leftovers |
  | Officer | dashboard, queue, detail, notifications, profile (all mr) | 0 leftovers |
  | Admin | dashboard (hi), complaints, review, users, departments, analytics, notifications, complaint detail (all mr, detail also en) | 0 leftovers |

  The only Latin text left on those pages is the data listed in §1 (complaint
  titles/descriptions/locations, personal names, designations, ids, filenames).
* **Language switching**: switched mr → en → hi through the real `#pc-lang`
  selector on a data-heavy page; the composed count ("2 सापडल्या" → "2 found" →
  "2 मिलीं"), table labels, filter options and pagination line all followed, and
  the choice survived a reload (`localStorage["pc.lang"]`).
* **English is unchanged by the templates**: the AI timeline line still reads
  "Category Street Lighting · priority High (71/100)" — now via the category
  label instead of the raw `STREETLIGHT` token; "Problem Type: Streetlight
  outage" instead of `STREETLIGHT_OUTAGE`.
* **Layout**: admin dashboard at 1280 px and 900 px — no horizontal overflow,
  no clipped Devanagari cells (checked cell/`scrollWidth` against
  `clientWidth`).

## 5. Known boundaries and open items

* **Data stays English by design.** Complaint text, locations, person names and
  officer designations (`Junior Engineer`, `Section Supervisor`) are stored
  values, exactly like complaint ids. Translating them would mean translating
  user data.
* **Staff notification lists are demo-seeded client data.**
  `pcData.officerNotifications` / `adminNotifications` are the only source for
  staff bells; the backend serves notifications for citizens only. Their titles
  and bodies are localized here, but a real staff notification feed would
  replace the fixtures.
* **Demo-only code paths** (sample complaint timelines in `sample-data.js`,
  the demo persona branch on the officer profile) are reachable only without a
  backend or for the sample persona; their frames are catalogued, their sample
  values are not translated.
* **Scanner limits**: strings longer than 200 characters and bare lowercase
  words are deliberately not auto-indexed (they were the source of earlier
  false positives from code/CSS). A long marketing paragraph or a connective
  fragment between two inline links therefore needs an explicit
  `_en_semantic.json` entry whose English value is the source text with
  whitespace collapsed to single spaces — that exact string is what the runtime
  DOM pass compares against.
* The translation batches used for this pass were applied with throwaway
  scripts under `.tmp_i18n/` (untracked scratch): each one adds the English key
  to `_en_semantic.json`, runs the build, then writes the `hi`/`mr` values for
  keys that exist in English and are still missing in the translation.
* **Not run**: `tools/e2e_workflow_check.sh` submits a real complaint into
  `app_data.complaints` and does not clean up, so it was skipped to leave the
  demo dataset as it was. The API workflow itself is covered by `mvn test` and
  by the live browser session.
* **Screenshots** could not be captured in the preview panel at one point (the
  webview reported no composited frames); verification was done from the
  rendered DOM instead, which is the stronger check for this task.
* `index.html` is only a redirect to `landing.html`; it is not a user-reachable
  page.

## 6. The 2026-10-19 pass (root causes, files, verification)

**Root causes.** (1) The catalog is built from the *static* frontend only
(`i18n_scan.py` walks HTML/JS); the backend composes notification titles and
sentences at runtime, so that vocabulary was invisible to the scanner and had no
key — the word “Complaint” therefore stayed English in every portal. (2)
`pc.labelize()` was a pure pretty-printer and never consulted the catalog, so
raw enum tokens reached the screen. (3) Sentences built by concatenation
(`remaining.length + ' complaint' + …`, `"Open complaint " + id`, the submit
toasts) can never be re-matched by an exact-text DOM pass.

**Files changed**

| File | Change |
|---|---|
| `frontend/locales/_en_semantic.json` | 24 new keys: `notifications.title.*` (6 server titles), `notifications.body.assignedToYou` / `.needsAssignment`, `common.openComplaintAria` / `.openIssueAria` / `.forComplaintAria` / `.removeFilterAria` / `.openIssueTitle`, `admin.reviewComplaintAria` / `.applyCorrectionAria` / `.rejectComplaintAria` / `.reviewWaitingOne` / `.reviewWaitingMany` / `.reviewCleared` / `.reviewNothingFlagged` / `.correctedToast`, `messages.complaintQueued` / `.complaintRouted`, `detail.statusNoReview` |
| `frontend/locales/hi.json`, `mr.json` | the same 24 keys translated (plus the auto-generated `ui.remove_filter`) |
| `frontend/js/i18n.js` | new `pc.i18n.labelKey(value)`: resolves a raw/lower-cased/display value against every enum section and the English reverse index; returns null (never throws) before the catalogs load |
| `frontend/js/design-system.js` | `pc.labelize` and `pc.labelFromEnum` now resolve through `labelKey` (pretty-print kept as fallback); `pc.localizeAttribution` normalises `-` / `–` / `—` / `·` / the cp437 `┬À` separator and only replaces a tail the catalog knows as a department; new `pc.displayDate` formats stored ISO timestamps for display |
| `frontend/admin-review.html` | count sentence is a catalog template; header/queue-cleared sentences and the three aria-labels resolve through the catalog; department column uses `pc.deptLabel`; the card re-renders on `pc.i18n.onLangChange`; correction toast uses `admin.correctedToast` |
| `frontend/admin-complaints.html` | action/issue aria-labels, issue tooltip and filter-remove aria-label through the catalog; `onLangChange(render)` added |
| `frontend/officer-queue.html`, `officer-dashboard.html` | “Open complaint {id}” aria-label through the catalog; filter-remove aria-label |
| `frontend/citizen-my-complaints.html` | filter-remove aria-label |
| `frontend/citizen-submit-complaint.html` | both success toasts are catalog templates (`messages.complaintQueued` / `.complaintRouted`) |
| `frontend/officer-complaint-detail.html` | `detail.statusNoReview` template; resolution date through `pc.displayDate` |
| `frontend/citizen-complaint-detail.html` | resolution date through `pc.displayDate` |

**Verification (live, 2026-10-19)**

* `python tools/i18n_build.py --check` → exit 0, 1413/1413 keys for `hi` and `mr`,
  0 missing, 0 untranslated, 0 UI strings without an English entry.
* `node --check` on the two edited JS files and on every inline `<script>` block
  of every page: 0 syntax errors.
* Browser (Chromium, live backend on 8080, static server on 50062, real logins
  for all three portals):
  * **Admin dashboard (hi)** — notification bell titles read शिकायत सौंपी गई /
    शिकायत को विभाग सौंपने की प्रतीक्षा है; the leftover-English scan (Latin
    text nodes that are not ids/names/descriptions) returned **0 entries**.
  * **Admin review (hi, then mr)** — header “1 शिकायत समीक्षा की प्रतीक्षा में है।”,
    card keys शिकायत / स्थान, values `जल · जल विभाग` and `50 / 100 · मध्यम`, the
    three action aria-labels in Hindi; after switching to Marathi the same page
    reads तक्रार / ठिकाण / पाणी · पाणी विभाग — no English re-introduced, no
    mixed-language row.
  * **Admin complaints (hi, mr)** — headers शिकायत आईडी / नागरिक / … ; bell titles
    शिकायत सौंपी गई, शिकायत हल हुई, तक्रार नेमून दिली, पुनरावलोकन आवश्यक; aria-labels
    तक्रार उघडा CMP-0153 / सामायिक मुद्दा उघडा ISS-0022 तक्रार CMP-0153 साठी.
  * **Officer queue (mr)** — तक्रार आयडी / नागरिक / ठिकाण headers; bell titles
    तक्रार तुम्हाला नेमून दिली and विभागीय अद्ययावत नोंदवले (both previously English).
  * **Officer detail (hi, mr)** — ठिकाण label, तात्कालिकता उच्च, and the hint
    “ही तक्रार निराकरण झाले आहे — पुढे पुनरावलोकनाची गरज नाही.”; the stored
    `2026-10-05T19:23:50` now renders as `5 ऑक्टो, 2026`.
  * **Citizen dashboard (hi)** — th “शिकायत”, all five bell titles Hindi, stat
    cards Hindi; **Citizen detail (hi)** — स्थान label, तात्कालिकता उच्च,
    सुरक्षा जोखिम मध्यम; **Citizen my-complaints (mr)** — तक्रार आयडी … headers.

**Data that is deliberately still English** (contract §1, unchanged): complaint
ids, titles and descriptions, locations, person names, officer designations,
AI-generated summary/recommended action text, and the initials chip.

## 7. Extending it

* **New UI string**: add it to the markup/JS, run
  `python tools/i18n_build.py`, then translate the new `ui.*` key. A string the
  scanner cannot see (long paragraph, bare word) goes into
  `_en_semantic.json` and gets its translations through the same build/prune
  cycle.
* **New vocabulary token** (e.g. a new department or problem type): add the key
  under the matching section in `_en_semantic.json`; `pc.i18n.label(kind,
  token)` and `pc.deptLabel()` pick it up automatically.
* **New composed sentence**: add a `{placeholder}` template key and call
  `pc.t(key, params, englishFallback)`; keep the English fallback so a missing
  catalog still renders readably. Register the page's renderer with
  `pc.i18n.onLangChange` so the sentence follows a language switch.
* **New language**: copy `en.json` to `<code>.json`, translate the values, add
  the entry to `LANGS` in `frontend/js/i18n.js`, and add a `<option>` to the
  `#pc-lang` select. `i18n_build.py --check` then enforces parity for it.
