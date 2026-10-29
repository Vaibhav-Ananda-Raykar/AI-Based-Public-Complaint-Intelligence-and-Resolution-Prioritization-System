# Repair Report — CMP-0914 bridge collapse classified Low

Date: 2026-10-23
Complaint: `CMP-0914` — *"the river road bridge pillar is got huge crack due to
its time stamp is over. if it fall during traffic down then it will make huge
problem."*

## 1. Root cause of the incorrect priority

`RuleBasedPriority` produced `12 / LOW` from the AI response
(`severity=4`, `urgency=LOW`, `safety_risk=LOW`, `affected_people=0`):

```text
0.30×40 + 0.25×0 + 0.20×0 + 0.15×0 + 0.10×0 = 12 → LOW
```

The response came from `MockAIProvider`'s generic `OTHER` fallback because no
bridge/structural scenario existed. Nothing checked the citizen's text
independently of the AI, and the weighted formula has no input that can express
"confirmed imminent danger": even severity 10 + CRITICAL urgency + HIGH safety
without affected people/recurrence scores 75 (HIGH). A single credible
life-threatening report therefore could not reach CRITICAL at all.

## 2. Root cause of the generic heading

The text `Complaint recorded; details require manual review.` was the
**persisted `summary`** of the generic AI fallback, not a workflow message or a
translation. Every complaint list and detail page built its heading as
`summary || description.slice(0, 70)`, so that fallback summary replaced the
citizen's original text in the heading. The description column itself always
held the correct complaint.

## 3. Files and methods changed

New:

- `src/com/publiccomplaint/safety/SafetyTriage.java` — deterministic structural
  and electrical rules, `assess`, `apply`, `emergencyAnalysis`.
- `src/com/publiccomplaint/model/SafetyOverride.java` — persisted marker
  (`NONE` / `STRUCTURAL_COLLAPSE` / `ELECTRICAL_HAZARD`).
- `backend/src/test/java/com/publiccomplaint/safety/SafetyTriageTests.java`.
- `backend/src/test/java/com/publiccomplaint/analysis/SafetyOverridePipelineTests.java`.
- `database/migrations/2026-10-23_safety_triage.sql`.
- `docs/14_SAFETY_TRIAGE.md`.

Changed:

- `src/com/publiccomplaint/model/AIAnalysisResult.java` — carries the safety
  marker; backward-compatible constructor retained.
- `src/com/publiccomplaint/priority/RuleBasedPriority.java` — documented
  CRITICAL floor (90) for a confirmed marker; no second scoring system.
- `src/com/publiccomplaint/ai/AIAnalysisGuard.java` — electrical detection
  delegates to `SafetyTriage.describesElectricalHazard`; trusted-location rebuild
  preserves the marker.
- `backend/.../analysis/AnalysisWorker.java` — triage before AI; confirmed
  override; deterministic result on provider failure/contradiction; uncertain
  structural reports routed to review.
- `backend/.../analysis/AnalysisResultWriter.java` — `applyAnalysis(..., reviewReason)`
  and `markNeedsReview(id, reason)`; reasons are stored separately.
- `backend/.../issue/IssueGroupingService.java` — review reason persisted with
  the analysis; `analysisOf` rebuilds the marker; issue priority prefers the
  confirmed report so the floor survives recalculation.
- `backend/.../storage/ComplaintEntity.java`, `ComplaintEntityMapper.java`,
  `ComplaintRepository.java`, `ComplaintApiService.java` — new columns, mapping,
  clear-on-staff-decision.
- `backend/.../dto/ComplaintDtos.java`, `api/ComplaintDtoMapper.java` —
  `safetyOverride`, `reviewReason` exposed.
- `src/com/publiccomplaint/ai/MockAIProvider.java` — generic fallback summary
  changed from the manual-review sentence to a neutral "No specific municipal
  issue was identified…" text.
- Frontend heading source (`admin-complaints`, `admin-complaint-detail`,
  `admin-dashboard`, `admin-review`, `citizen-dashboard`,
  `citizen-my-complaints`, `citizen-complaint-detail`, `officer-dashboard`,
  `officer-queue`, `officer-complaint-detail`) now uses the citizen's
  description; the AI summary is shown only in the analysis view. Admin detail
  shows `Safety Override` and a separate manual-review banner/reason.
- `database/schema_setup.sql` — new columns for fresh installs.
- `docs/03_SDD.md`, `docs/12_API_REFERENCE.md` — formula/floor and DTO docs.

No complaint ID is special-cased. The same path handles every submission.

## 4. Database fields affected

```text
app_data.complaints.safety_override  VARCHAR(32) NULL
app_data.complaints.review_reason    VARCHAR(300) NULL
```

Existing rows keep `NULL` (ordinary AI classification). CMP-0914 was re-queued
and re-analysed through the normal worker; no direct value was hand-written.

## 5. Tests executed and actual results

```text
cd backend && mvn -o test
Tests run: 211, Failures: 0, Errors: 0, Skipped: 0   (exit 0)
```

Log: `.tmp_verify/logs/mvn_safety_triage_final3.log`. The new tests cover:

1. bridge near to collapse → CONFIRMED structural / CRITICAL;
2. live electrical wire in pond water → CONFIRMED electrical / CRITICAL;
3. routine bridge maintenance and a bare bridge mention → no override;
4. incomplete AI JSON → `REVIEW_REQUIRED`, no invented fields;
5. AI generic LOW for an imminent hazard → overridden to CRITICAL;
6. provider timeout → deterministic CRITICAL on a confirmed hazard; retry/review
   (never LOW) on an ordinary complaint;
7. normal water complaint → WATER / MEDIUM / no override;
8. two concurrent complaints → each keeps its own id, description and analysis.

Live verification (real backend + MariaDB + Admin Portal):

```text
CMP-0914  PUBLIC_SAFETY  STRUCTURAL_COLLAPSE_RISK  severity 10
          CRITICAL  safety HIGH  score 90  status ANALYZED
          safety_override=STRUCTURAL_COLLAPSE  description unchanged
ISS-0613  PUBLIC_SAFETY  PUBLIC_SAFETY_DEPARTMENT  90 / CRITICAL
```

Admin detail DOM: heading = citizen text; Critical badge; Analysis shows
Public Safety / Structural Collapse Risk / 10 / Critical / High / 90/100 /
Safety Override / deterministic summary. Screenshot:
`screenshots/cmp-0914-admin-verified.png`.

A new bridge submission (CMP-0915) produced the same CRITICAL result; a live
wire submission (CMP-0916) produced `ELECTRICITY` / CRITICAL / 90; a routine
bridge-maintenance submission (CMP-0917) stayed `OTHER` / LOW / 12; a normal
water complaint (CMP-0918) stayed `WATER` / MEDIUM / 55; concurrent submissions
CMP-0919/CMP-0920 kept their own categories; an uncertain crack report
(CMP-0921) went to `REVIEW_REQUIRED` with a separate reason and no invented
classification.

## 6. Remaining limitations

- The triage is a narrow, documented safety floor for structural-collapse and
  live-conductor reports, not a general classifier.
- The live provider here is the deterministic mock; real LLM wording/timeouts
  were not exercised. The parser/validator/override contract is
  provider-independent and unit-tested.
- Pattern matching does not understand every paraphrase; an unusually phrased
  severe report can land in `UNCERTAIN` (human review) rather than `CONFIRMED`.
- Live verification left demo rows CMP-0915 … CMP-0921 in the demo register so
  the complete submission-to-admin path remains inspectable. CMP-0914 does not
  depend on them.
