# CMP-0902 repair report — AI content integrity and electrical-hazard classification

**Date:** 2026-10-21
**Scope:** the incident where an electrical-hazard complaint (CMP-0902) was stored
and displayed with an unrelated title, category, department and analysis location.
**Status:** root cause fixed in code; the stored record repaired from the citizen's
original text; regression tests added and executed; the repaired behaviour verified
on the running application (citizen, officer and admin portals).

---

## 1. What happened

The citizen submitted:

> "Near the alum area in pond there is one electrical wire of active current spell
> down in water and there fishes in the pond died because of shock of current"

The row stored in `app_data.complaints` before the repair (verbatim snapshot in
[database/backups/CMP-0902_before_repair_2026-10-20.txt](database/backups/CMP-0902_before_repair_2026-10-20.txt)):

| Field | Stored (wrong) |
|---|---|
| description | the citizen's text — **intact** |
| category / problem_type | `WATER` / `WATER_SHORTAGE` |
| department | `WATER_DEPARTMENT` |
| analysis_location | `Hostel Block B` |
| location (citizen-supplied) | `slum area, main road` — untouched |
| summary | `Water shortage affecting the hostel block.` |
| severity / urgency / safety | 7 / HIGH / MEDIUM |
| priority | 53 / MEDIUM |
| status | `ANALYZED` |

The citizen portal renders the complaint title from `summary`
(`frontend/citizen-complaint-detail.html`: `title: dto.summary || dto.description…`),
which is why the water-shortage sentence appeared as the complaint title in all
three portals.

## 2. Root cause

Traced through the real code path, not inferred from the symptom:

1. **Submission is innocent.** `POST /api/complaints` stores the description and the
   citizen location, allocates the reference from the database counter, queues an
   `complaint_analysis_jobs` row and returns `PENDING_ANALYSIS` with no analysis
   fields. Nothing in the request path calls the AI provider
   (`ComplaintApiService.submit`).
2. **The mock provider matched the wrong scenario.**
   `src/com/publiccomplaint/ai/MockAIProvider.java` evaluated its keyword scenarios
   in this order: pothole → **water** → electricity. The complaint contains the word
   "water" ("…spell down in water…"), so `matchesWaterScenario` matched first and
   returned the canned water-shortage JSON. The electrical conductor and the dead
   fish were never considered.
3. **Nothing checked that the response was about this complaint.**
   `AIResponseParser` validates syntax and enum domains only; a perfectly valid JSON
   object describing a different problem was accepted.
4. **The canned location was stored as analysis data.** The water response's
   `location` ("Hostel Block B") was written to `analysis_location`, contradicting
   both the text and the citizen's own location.
5. **Display made the mismatch prominent.** The title is the AI summary, so a wrong
   summary becomes a wrong title; the citizen location was shown next to an
   unrelated `analysis_location`.

So the defect was **not** stale frontend state, a wrong column mapping, a race
between submissions, or shared-issue grouping: the wrong analysis was accepted at
the single point where AI output enters the database.

## 3. Fix (code)

| File | Change |
|---|---|
| `src/com/publiccomplaint/ai/MockAIProvider.java` | New `matchesElectricalHazardScenario` (a real conductor token: electric/power line/live wire/exposed wire/high tension **plus** a danger cue: shock, current, live, fallen, water, pond, died, fire, spark) evaluated **before** the water/pothole scenarios. A plain water complaint still matches water. |
| `src/com/publiccomplaint/ai/AIAnalysisGuard.java` (new) | Semantic safety net used by every analysis: `validate(text, analysis)` rejects a response that classifies an electrical-hazard text as anything other than `ELECTRICITY`/`PUBLIC_SAFETY` (a streetlight response for a live conductor is the same mismatch class and is refused), that reports a water-shortage problem/summary for it, or that understates it (urgency below `HIGH`, or safety risk below `HIGH`). The hazard cues are situational (`shock`, `fell`, `hanging`, `exposed`, `water`, `pond`, `live wire`, …) rather than the bare words "live"/"current", so a routine billing complaint is not promoted to an emergency. `withTrustedLocation` keeps an AI location only when the citizen's own text contains it; otherwise it falls back to the citizen-supplied location, or `Not specified` — it never invents a place. |
| `src/com/publiccomplaint/ai/AIConsistencyException.java` (new) | `AIException` subtype for "valid JSON, wrong complaint", so the worker can distinguish it from a transient provider failure. |
| `src/com/publiccomplaint/ai/AIAnalyzer.java` | Runs `AIAnalysisGuard.validate` after parsing, before any caller can store the result. |
| `backend/.../analysis/AnalysisWorker.java` | Applies `AIAnalysisGuard.withTrustedLocation(text, analysis, row.getLocation())` before the deterministic department routing and the single transactional write; catches `AIConsistencyException` first and routes the complaint to human review (`REVIEW_REQUIRED`) **without writing any analysis column**, instead of retrying a response that is wrong by construction. The description column is only read, never written. |
| `frontend/citizen-complaint-detail.html` | `render()` is now idempotent: it clears the grids, badge containers, timeline and summary before repainting, so the re-render on catalog load / language change no longer duplicates cards or leaves a stale AI summary paragraph. |

The AI location is replaced only when ungrounded; the citizen-provided `location`,
`description`, `id`, `user_id`, `created_at` and remark/resolution history are never
touched by the analysis path (`ComplaintEntityMapper.applyAnalysisFields` writes
analysis fields only — covered by a test).

## 4. Database repair (CMP-0902 only)

Before changing anything, the row, its job and its issue group were exported to
`database/backups/CMP-0902_before_repair_2026-10-20.txt`.

The repair re-ran the corrected pipeline on the citizen's original text and applied
the validated result through the same transactional writer used by the worker, then
recalculated the shared issue:

| Field | Before | After |
|---|---|---|
| category / problem_type | WATER / WATER_SHORTAGE | **ELECTRICITY / EXPOSED_WIRING** |
| department | WATER_DEPARTMENT | **ELECTRICAL_DEPARTMENT** |
| analysis_location | Hostel Block B (canned) | **slum area, main road** (the citizen's submitted location; the AI value was not grounded in the text) |
| summary | Water shortage affecting the hostel block. | **Exposed electrical wiring posing a shock hazard.** |
| suggested_action | Restore supply and inspect the pipeline. | **Inspect the exposed electrical line and isolate the hazard immediately.** |
| severity / urgency / safety | 7 / HIGH / MEDIUM | **9 / CRITICAL / HIGH** |
| priority | 53 / MEDIUM | **75 / HIGH** |
| issue group ISS-0601 | WATER / WATER_DEPARTMENT / 7 / 53 | **ELECTRICITY / ELECTRICAL_DEPARTMENT / 9 / 75**, representative still CMP-0902 |
| description, location, id, user_id, created_at, remarks, status | — | **unchanged** (status stayed `ANALYZED`; `analyzed_at` records the re-analysis) |

No complaint was deleted. A follow-up query for other rows with electrical/hazard
wording but a non-electrical category returned **zero** rows, so CMP-0902 was the
only affected record (the canned water summary is shared by five genuine water
complaints, which are correctly classified).

## 5. Tests added and executed

`cd backend && mvn -o test` → **189 tests, 0 failures, 0 errors, 0 skipped, BUILD
SUCCESS** (log: `.tmp_verify/logs/mvn_test_final4.log`). New/changed suites:

| Scenario | Test | Result |
|---|---|---|
| **A — electrical hazard** | `AIAnalysisGuardTests.electricalHazardIsClassifiedAsElectricityAndRoutedToTheElectricalDepartment` (+ detection cases) | PASS — ELECTRICITY, electrical department, HIGH/CRITICAL urgency, HIGH safety risk |
| **B — water shortage** | `AIAnalysisGuardTests.waterShortageStaysAWaterComplaint` | PASS — WATER / WATER_DEPARTMENT, never ELECTRICITY |
| **C — AI failure** | `AnalysisIntegrityTests.providerFailureLeavesTheComplaintUnanalysedAndFlagsIt`, `AIAnalysisGuardTests.analyzerStillPropagatesProviderFailures` | PASS — no analysis written, complaint flagged |
| **D — concurrent submissions** | `ConcurrentSubmissionTests.simultaneousSubmissionsKeepTheirOwnTextLocationAndOwner` (two citizens released by a barrier, every stored row checked for id/text/location/owner, both queued under their own id) + `SubmissionPipelineTests` + `ComplaintApiWebTests.deadlockedSubmissionIsRetriedAndStillAccepted`; proven live in §6 | PASS |
| **E — cross-portal consistency** | `CrossPortalConsistencyTests.citizenAndStaffViewsOfOneComplaintAgreeOnEveryAnalysedField` | PASS |
| **F — contradictory AI output** | `AIAnalysisGuardTests.waterShortageAnalysisForAnElectricalHazardIsRejected`, `waterShortageSummaryIsRejectedEvenWhenTheCategorySaysElectricity`, `understatedUrgencyOrSafetyForAHazardIsRejected`, `streetlightAnalysisForAHazardIsRejected`, `mediumUrgencyOrSafetyUnderstatesAHazard`, `analyzerRejectsAProviderThatReturnsTheWaterShortageResponseForAHazard`, `AnalysisIntegrityTests.contradictoryAnalysisIsFlaggedForReviewWithoutWritingAnyField` | PASS |
| Guard precision | `AIAnalysisGuardTests.routineElectricityWordingIsNotMistakenForAHazard` — "I live in Ward 4 and the current electricity bill…" and a paid-bill outage are **not** hazards | PASS |
| Data integrity | `AnalysisIntegrityTests.citizenDescriptionIsPassedVerbatim`, `ungroundedAiLocationIsReplacedBeforeStorage`, `groundedAiLocationIsKept`, `mappingAnalysisFieldsDoesNotTouchCitizenFields` | PASS |

## 6. Live verification (real backend, real MySQL, real browser)

Backend jar rebuilt from the fixed sources; MariaDB 10.4 and
`tools/noserve.py` running; all sessions were real logins.

| # | Check | Evidence |
|---|---|---|
| L1 | Fresh electrical-hazard submission (Priya Nair) | `CMP-0908` → `ANALYZED`, `ELECTRICITY`, `EXPOSED_WIRING`, `ELECTRICAL_DEPARTMENT`, severity 9, `CRITICAL`, safety `HIGH`, priority 77 `HIGH`; `analysisLocation` = the citizen's location; description and location byte-identical to the request |
| L2 | Citizen portal | `citizen-complaint-detail.html?id=CMP-0908` and `?id=CMP-0902` show "Exposed electrical wiring posing a shock hazard.", Category Electricity, Electrical Department, the original description, one instance of each card |
| L3 | Officer portal | `officer-complaint-detail.html?id=CMP-0908` as `p.iyer@…` shows the same id, category, department, location, description, severity 9, Critical, High, score 77. A water-department officer gets **401** for the same id (department scoping intact) |
| L4 | Admin portal | `admin-complaint-detail.html?id=CMP-0902` as `s.verma@…` shows the repaired values (Electricity / Electrical Department / slum area, main road / original description / 75 / High) |
| L5 | **D — two citizens at once** | Arjun (CMP-0909) and Priya (CMP-0910) submitted simultaneously: distinct ids, distinct owners, distinct descriptions; CMP-0909 → ELECTRICITY/ELECTRICAL_DEPARTMENT, CMP-0910 → WATER/WATER_DEPARTMENT. No crossover |
| L6 | **C — provider failure** | Backend restarted with an invalid `PUBLIC_COMPLAINT_AI_KEY`; `CMP-0911` was stored, retried 3× ("The AI service rejected the API key…"), job `FAILED`, complaint `REVIEW_REQUIRED`, all analysis columns null, description/location preserved |
| L7 | **F — contradictory response** | Backend pointed at a local OpenAI-compatible stub returning the exact water-shortage JSON for an electrical-hazard complaint; `CMP-0912` → job `FAILED` with "AI analysis contradicts the complaint: an electrical hazard was described, but the response classified it as WATER…", complaint `REVIEW_REQUIRED`, **no** category/department/summary written |
| L8 | Failed analysis is shown honestly | `citizen-complaint-detail.html?id=CMP-0912` shows "Review required… the AI could not classify this complaint confidently", Category "Not analyzed", Department "Pending review", the title/description from the citizen's text — no fabricated analysis |
| L9 | Duplicate grouping | CMP-0908 was grouped (score 86) with CMP-0903, an earlier electrical-hazard report; both rows and issue ISS-0602 are ELECTRICITY/ELECTRICAL_DEPARTMENT. Grouping never mixed categories |
| L10 | No regression | Full `mvn -o test` run after all edits: 189/189 pass; fresh CMP-0913 after the tightened guard is still `ANALYZED` / ELECTRICITY / CRITICAL / HIGH |

The backend was left running with the default deterministic mock provider on
`:8080`; the frontend is on `:50062`.

## 7. Remaining defects and honest limitations

1. **The default provider is a deterministic mock.** Its summary sentences, location
   and `affected_people` values are canned test data, not genuine analysis. The
   repaired CMP-0902 therefore carries the mock's "100 affected people"/"severity 9"
   values; they are labelled as AI-assisted and not final in the UI. A real
   `PUBLIC_COMPLAINT_AI_KEY` must be configured for meaningful production output.
2. **The semantic guard is deliberately narrow.** It only rejects contradictions for
   electrical-hazard text (the documented safety floor). A contradictory summary for
   a non-electrical complaint would still pass schema validation; broadening the
   check needs per-category rules rather than another keyword.
3. **CMP-0902's `location` is the citizen's own text** ("slum area, main road"). It
   differs from the wording in the description ("alum area … pond"), but it is a
   citizen-supplied field and the brief forbids inventing a more precise location, so
   it was preserved. Only the AI `analysis_location` was corrected.
4. **Verification rows remain in the demo database**: CMP-0903 (earlier pass) and
   CMP-0908…CMP-0912 (this pass). They are valid rows with correct analyses and were
   deliberately not deleted (deleting complaints would cascade through jobs, remarks,
   notifications and issue-group counts).
5. **No code snapshot:** this folder is not itself a Git repository (`git status` resolves to the parent directory), so the pre-repair code could not be diffed or restored from version control. The database snapshot is the only pre-change artefact; the changed files are listed in §8.
6. **Not run:** a real third-party AI provider (no credentials), a genuine load test
   (`tools/load_test_pipeline.sh` was not re-run in this pass; concurrency was proven
   with the two-citizen live test above), and browser screenshots (the preview
   webview produced no frames; portal content was verified from the live DOM text).

## 8. Files touched by this repair

- `src/com/publiccomplaint/ai/MockAIProvider.java`
- `src/com/publiccomplaint/ai/AIAnalysisGuard.java` *(new)*
- `src/com/publiccomplaint/ai/AIConsistencyException.java` *(new)*
- `src/com/publiccomplaint/ai/AIAnalyzer.java`
- `backend/src/main/java/com/publiccomplaint/analysis/AnalysisWorker.java`
- `frontend/citizen-complaint-detail.html`
- `backend/src/test/java/com/publiccomplaint/ai/AIAnalysisGuardTests.java` *(new)*
- `backend/src/test/java/com/publiccomplaint/analysis/AnalysisIntegrityTests.java` *(new)*
- `backend/src/test/java/com/publiccomplaint/api/CrossPortalConsistencyTests.java` *(new)*
- `backend/src/test/java/com/publiccomplaint/api/ConcurrentSubmissionTests.java` *(new)*
- `database/backups/CMP-0902_before_repair_2026-10-20.txt` *(pre-repair snapshot)*
