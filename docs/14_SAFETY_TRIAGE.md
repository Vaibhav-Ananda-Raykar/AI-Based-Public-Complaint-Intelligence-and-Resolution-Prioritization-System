# Deterministic Safety Triage (CMP-0914 repair)

## 1. What went wrong

A citizen reported:

> the river road bridge pillar is got huge crack due to its time stamp is over.
> if it fall during traffic down then it will make huge problem.

The Admin Panel showed `Complaint recorded; details require manual review.`, the
status `AI Analyzed`, and priority `Low`.

The stored row was:

```text
category=OTHER  problem_type=GENERAL_ISSUE
severity=4      urgency=LOW      safety_risk=LOW      affected_people=0
department=GENERAL_ADMINISTRATION
summary=Complaint recorded; details require manual review.
priority_score=12  priority_level=LOW  status=ANALYZED
```

Two independent defects produced that display:

1. **Classification.** The configured provider is `MockAIProvider`. It has
   scenario responses for potholes, water, electricity, streetlights, waste and
   trees; a bridge text matched none of them, so it returned the generic
   `OTHER / GENERAL_ISSUE / severity 4 / LOW / LOW / 0` fallback. The schema
   parser accepted it because it was valid JSON, and nothing checked whether a
   valid response was about *this* complaint. The generic fallback was then
   stored as a successful analysis (`ANALYZED`).
2. **Priority.** `RuleBasedPriority` weighted the AI's low inputs:
   `0.30×40 + 0.25×0 + 0.20×0 + 0.15×0 + 0.10×0 = 12 → LOW`. Even maximum AI
   inputs without affected people/recurrence only reach 75, so the documented
   formula had no way to express "confirmed imminent danger" for one report.

The generic heading was therefore **not** a frontend translation or a status
message: it was the persisted AI `summary`, which every complaint list used as
the display title (`c.summary || description...`). The complaint description
itself was always stored correctly.

## 2. The fix

### 2.1 Deterministic triage before scoring

`src/com/publiccomplaint/safety/SafetyTriage.java` reads only the citizen's
stored description and returns `NONE`, `UNCERTAIN` or `CONFIRMED`. It never
calls an AI provider and never modifies the description.

| Rule | Confirmed when | Result |
|---|---|---|
| Structural | A structure word (bridge, flyover, overpass, building, wall, pillar, column, beam, slab, roof, balcony, tower, dam, culvert, staircase) plus collapse/failure language ("near to collapse", "collapsed", "structural failure", "gave way", "caved in", "about to fall"), **or** a severe damage qualifier in a danger context ("huge crack" + "traffic"/"people"), **or** clearly unsafe movement ("leaning dangerously over the footpath") | `CONFIRMED` / `STRUCTURAL_COLLAPSE` |
| Electrical | An actual conductor token (`electric`/`electricity`, `power line`, `live wire`, `exposed wire`, electric/overhead cable, `high tension`) plus a danger cue (`shock`, `electrocution`, `fallen`, `exposed`, `spark`, `fire`, `water`/`pond`, `died`, `hanging`, `snapped`, `broken`, `active current`, `current leak`) | `CONFIRMED` / `ELECTRICAL_HAZARD` |
| Structural, unconfirmed | A structure plus damage language (crack, damaged, weakened, corroded, broken, sinking, leaning) but no confirmed collapse evidence | `UNCERTAIN` |
| None | Routine work ("painting and routine maintenance", "scheduled inspection"), a bare landmark mention, negated collapse language, ordinary billing text ("I live in Ward 4, the current bill is wrong"), or no structure/conductor | `NONE` |

The electrical rule is shared with `AIAnalysisGuard.describesElectricalHazard`,
so there is one implementation, not two.

### 2.2 What a confirmed assessment does

`SafetyTriage.apply` (and `emergencyAnalysis` when the provider failed) builds a
validated `AIAnalysisResult` with:

```text
category        PUBLIC_SAFETY (structural) / ELECTRICITY (electrical)
problem_type    STRUCTURAL_COLLAPSE_RISK / ELECTRICAL_HAZARD
severity        10
urgency         CRITICAL
safety_risk     HIGH
department      PUBLIC_SAFETY_DEPARTMENT / ELECTRICAL_DEPARTMENT
summary/action  deterministic, evidence-based text
safetyOverride  STRUCTURAL_COLLAPSE / ELECTRICAL_HAZARD
```

The AI's location and affected-people estimate are kept (the worker still
grounds the location against the citizen's text), but the AI's category,
severity, urgency, safety risk and summary cannot downgrade a confirmed hazard.

`RuleBasedPriority` calculates the documented weighted score exactly as before
and then applies the **safety floor**:

```text
if safetyOverride is confirmed: score = max(weightedScore, 90)
```

The floor raises only, never lowers, and is applied both to a single report and
to the issue-level recalculation. `IssueGroupingService` prefers a report with a
confirmed marker when choosing the most serious report, so the floor survives
when a duplicate report has more affected people.

### 2.3 Failure, contradiction and uncertainty

`AnalysisWorker` now runs the triage before the provider:

| Situation | Behaviour |
|---|---|
| Confirmed + valid AI response | Deterministic classification replaces the AI fields; status `ANALYZED`. |
| Confirmed + contradictory AI response (`AIConsistencyException`) | Deterministic classification is stored; the contradiction is logged and recorded as `review_reason`. |
| Confirmed + provider timeout/malformed response (`AIException`) | Deterministic classification is stored instead of returning the complaint to the queue; the provider failure is recorded as `review_reason`. |
| Unconfirmed + provider failure | Existing bounded retry/backoff; when attempts are exhausted the complaint is `REVIEW_REQUIRED`. No analysis columns are invented. |
| Uncertain structural damage | No classification is invented. The report keeps its text, is moved to `REVIEW_REQUIRED`, and `review_reason` states that a human must assess the danger. |
| No rule matched | Ordinary AI classification and scoring, unchanged. |

### 2.4 Persistence and display

New columns in `app_data.complaints` (migration
`database/migrations/2026-10-23_safety_triage.sql`):

```text
safety_override  VARCHAR(32) NULL   STRUCTURAL_COLLAPSE | ELECTRICAL_HAZARD
review_reason    VARCHAR(300) NULL  why a human must review the report
```

Both are exposed by the complaint DTO (`safetyOverride`, `reviewReason`). The
Admin detail page shows the override inside the Analysis card and the review
reason in a separate warning banner; the review queue shows the reason under the
description. The complaint heading in every portal is now the citizen's
description, **not** `summary`; the AI summary is shown only in the analysis
card. A review reason is cleared when staff moves the report out of review.

## 3. Verified scenarios

Browser/API verification on 2026-10-23 with the real MariaDB, backend and Admin
Portal:

| # | Scenario | Result |
|---|---|---|
| 1 | Bridge near to collapse (new submission) | `PUBLIC_SAFETY`, severity 10, CRITICAL, HIGH safety, score 90, `STRUCTURAL_COLLAPSE` |
| 1b | Existing CMP-0914 re-analysed | same result; description unchanged; issue ISS-0613 also CRITICAL/90 |
| 2 | Live electrical wire fallen into a pond | `ELECTRICITY`, CRITICAL, score 90, `ELECTRICAL_HAZARD` |
| 3 | Routine bridge painting/maintenance | `OTHER`, LOW, score 12, no override |
| 4 | Incomplete AI response | `REVIEW_REQUIRED`, no category/summary invented, reason stored |
| 5 | AI generic fallback for an imminent hazard | overridden to CRITICAL by the rule |
| 6 | Provider timeout on a confirmed hazard | deterministic CRITICAL result + provider failure in `review_reason`; on an ordinary complaint, retry/review, never LOW |
| 7 | Normal water complaint | `WATER`, MEDIUM (55), no override |
| 8 | Two complaints submitted/analysed concurrently | each kept its own id, category, problem type and description |

The regression suite is `SafetyTriageTests`, `SafetyOverridePipelineTests`,
`AIAnalysisGuardTests`, `AnalysisIntegrityTests`, `IssueGroupingTests` and the
existing pipeline/API suites: `mvn -o test` → **211 tests, 0 failures** (log:
`.tmp_verify/logs/mvn_safety_triage_final3.log`).

## 4. Remaining limitations

- The triage is a **safety floor**, not a general classifier. It recognises the
  two documented hazard families, not every possible life-threatening report;
  other categories still rely on AI classification plus administrator review.
- The live provider on this machine is the deterministic mock. Real LLM
  behaviour (different summaries, omissions, refusals) was not exercised; the
  parser/validator/override contract is provider-independent and unit-tested.
- Negation and historical language are handled with narrow patterns, not full
  natural-language understanding: an unusually phrased report can still land in
  `UNCERTAIN` (review) rather than `CONFIRMED`.
- The live verification created demo complaint rows (CMP-0915 … CMP-0921) so the
  complete submission-to-admin path could be exercised. They remain in the demo
  register; CMP-0914's own repair is independent of them.
