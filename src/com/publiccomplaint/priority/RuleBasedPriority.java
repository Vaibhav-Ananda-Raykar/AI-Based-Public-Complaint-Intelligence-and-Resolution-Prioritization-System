package com.publiccomplaint.priority;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyOverride;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;

/**
 * Deterministic, rule-based priority calculation (docs/03_SDD.md section 17).
 *
 * <p>APPLICATION-DEFINED MODEL - these weights and thresholds are project rules,
 * NOT official government standards (docs/07_PROJECT_RULES.md rule 28).</p>
 *
 * <p><b>Exact formula (documented as required by SDD section 17):</b></p>
 * <pre>
 * Normalization:
 *   severityNorm        = severity / 10 * 100                (severity 1..10)
 *   safetyNorm          = LOW=0, MEDIUM=50, HIGH=100
 *   urgencyNorm         = LOW=0, MEDIUM=33, HIGH=67, CRITICAL=100
 *   affectedPeopleNorm  = min(affectedPeople / 500 * 100, 100)   (capped at 500)
 *   reportsNorm         = citizenReports <= 1 ? 0
 *                       : min(100, round(100 * log2(citizenReports)
 *                                            / log2(REPORTS_FULL_CAP)))
 *                                                     (log curve, capped at 25 reports)
 *
 * Weighted score = round(0.30 * severityNorm
 *                      + 0.25 * safetyNorm
 *                      + 0.20 * urgencyNorm
 *                      + 0.15 * affectedPeopleNorm
 *                      + 0.10 * reportsNorm)
 * </pre>
 *
 * <p><b>Report-count contribution (Recurrence/Relations component).</b> The
 * component is fed the number of citizen reports linked to the same shared
 * issue, <i>including this one</i>, so a single complaint contributes nothing
 * and an issue reported by many citizens scores higher than an otherwise
 * identical issue reported once. The curve is logarithmic rather than linear
 * because the first few duplicate reports are far stronger evidence than the
 * twentieth: it rises steeply at the start (2 reports = 22, 3 = 34, 5 = 50),
 * keeps rising (10 reports = 72) and saturates at {@link #REPORTS_FULL_CAP}
 * (25 or more reports = 100). It is therefore <b>monotonic</b> - for equal
 * inputs a larger report count never lowers the score - and <b>bounded</b>,
 * so no number of reports can push the score past the documented maximum or
 * override the AI-assessed severity, urgency and safety risk. A single
 * credible life-threatening report still reaches CRITICAL on its own (severity
 * 10 + HIGH safety + CRITICAL urgency = 90 without any recurrence).</p>
 *
 * <p>Weights are exact integers in hundredths (30/25/20/15/10) and always sum
 * to exactly 1.0, so the result stays inside 0-100 for any valid input without
 * clamping (docs/06_TDD.md section 13). Classification thresholds
 * (0-39 LOW, 40-69 MEDIUM, 70-89 HIGH, 90-100 CRITICAL) live in
 * {@link PriorityResult}.</p>
 *
 * <p><b>Deterministic safety floor.</b> When the analysis carries a confirmed
 * {@link SafetyOverride} marker, {@code SafetyTriage} has already established
 * from the citizen's own text that a credible, potentially imminent threat to
 * life exists (a structure at risk of collapse, or a live conductor in a
 * dangerous situation). The weighted score is still calculated exactly as
 * above - there is no second scoring system - but the returned score is floored
 * at {@link PriorityResult#CRITICAL_MIN} (90), so such a report can never be
 * displayed as LOW or MEDIUM merely because the AI understated severity,
 * urgency, affected people or the safety risk. The floor only raises a score;
 * it never lowers one, and ordinary complaints (no marker) are completely
 * unaffected.</p>
 *
 * <p>The report count is a Java-derived input supplied by the caller (from
 * {@code IssueGroupingService}: the persisted members of the complaint's shared
 * issue group, counted in SQL). This class never invents recurrence data; when
 * no group information exists the single-argument overload is used and the
 * component is 0 (rule: "do not create fake recurrence data"). Because the
 * caller recomputes the component from persisted membership rather than
 * incrementing a counter, repeating the calculation can never inflate a score.</p>
 *
 * <p>Stateless, deterministic, and independent: no AI calls, I/O, or GUI code.</p>
 */
public class RuleBasedPriority implements PriorityStrategy {

    /** Application-defined weights in hundredths, summing to exactly 100. */
    public static final int WEIGHT_SEVERITY = 30;
    public static final int WEIGHT_SAFETY_RISK = 25;
    public static final int WEIGHT_URGENCY = 20;
    public static final int WEIGHT_AFFECTED_PEOPLE = 15;
    public static final int WEIGHT_RELATIONS = 10;

    /**
     * Affected-people cap: any count at or above this value normalizes to the
     * full component. A documented capped/scaled approach so an extremely
     * large number cannot break the score (docs/02_SRS.md FR-015, Module 4 spec).
     */
    public static final int AFFECTED_PEOPLE_CAP = 500;

    /**
     * Report-count cap: at or above this many citizen reports for one issue the
     * component is full (see the class documentation for the curve). Bounded on
     * purpose - a very large report count must not be able to dominate the
     * AI-assessed severity, urgency and safety risk.
     */
    public static final int REPORTS_FULL_CAP = 25;

    /** Normalized component value for each SafetyRisk level. */
    private static final int SAFETY_LOW = 0;
    private static final int SAFETY_MEDIUM = 50;
    private static final int SAFETY_HIGH = 100;

    /** Normalized component values for each Urgency level (even 0-100 spacing). */
    private static final int URGENCY_LOW = 0;
    private static final int URGENCY_MEDIUM = 33;
    private static final int URGENCY_HIGH = 67;
    private static final int URGENCY_CRITICAL = 100;

    @Override
    public PriorityResult calculatePriority(AIAnalysisResult analysis) {
        requireAnalysis(analysis);
        return calculatePriority(analysis, 1);
    }

    @Override
    public PriorityResult calculatePriority(AIAnalysisResult analysis, int citizenReports) {
        requireAnalysis(analysis);
        if (citizenReports < 0) {
            throw new IllegalArgumentException(
                    "citizenReports must not be negative, got " + citizenReports);
        }

        int severityNorm = normalizeSeverity(analysis.getSeverity());
        int safetyNorm = normalizeSafetyRisk(analysis.getSafetyRisk());
        int urgencyNorm = normalizeUrgency(analysis.getUrgency());
        int affectedNorm = normalizeAffectedPeople(analysis.getAffectedPeople());
        int reportsNorm = normalizeReports(citizenReports);

        int weighted = Math.round(
                (WEIGHT_SEVERITY * severityNorm
                        + WEIGHT_SAFETY_RISK * safetyNorm
                        + WEIGHT_URGENCY * urgencyNorm
                        + WEIGHT_AFFECTED_PEOPLE * affectedNorm
                        + WEIGHT_RELATIONS * reportsNorm) / 100.0f);
        /* Documented safety floor: a confirmed imminent danger is CRITICAL even
           when the weighted inputs alone would not reach the threshold. */
        int score = analysis.getSafetyOverride().isConfirmedImminentDanger()
                ? Math.max(weighted, PriorityResult.CRITICAL_MIN)
                : weighted;

        PriorityResult.Factors factors = new PriorityResult.Factors(
                severityNorm, safetyNorm, urgencyNorm, affectedNorm, reportsNorm);
        return new PriorityResult(score, factors);
    }

    // ------------------------------------------------------------------
    // Normalization (each component maps into 0-100 before weighting)
    // ------------------------------------------------------------------

    private static int normalizeSeverity(int severity) {
        // severity 1..10 -> 10..100
        return severity * 10;
    }

    private static int normalizeSafetyRisk(SafetyRisk risk) {
        switch (risk) {
            case LOW: return SAFETY_LOW;
            case MEDIUM: return SAFETY_MEDIUM;
            case HIGH: return SAFETY_HIGH;
            default: throw new IllegalArgumentException("unknown safety risk: " + risk);
        }
    }

    private static int normalizeUrgency(Urgency urgency) {
        switch (urgency) {
            case LOW: return URGENCY_LOW;
            case MEDIUM: return URGENCY_MEDIUM;
            case HIGH: return URGENCY_HIGH;
            case CRITICAL: return URGENCY_CRITICAL;
            default: throw new IllegalArgumentException("unknown urgency: " + urgency);
        }
    }

    /**
     * Capped linear scaling: {@code min(count / 500 * 100, 100)}.
     * 0 people (unknown) contributes nothing; 500 or more contributes fully.
     */
    private static int normalizeAffectedPeople(int affectedPeople) {
        long scaled = (long) affectedPeople * 100 / AFFECTED_PEOPLE_CAP;
        return (int) Math.min(scaled, 100);
    }

    /**
     * Bounded logarithmic scaling of the citizen-report count, 0-100:
     * {@code min(100, round(100 * log2(reports) / log2(REPORTS_FULL_CAP)))}.
     * One report (the complaint itself) contributes nothing; two reports already
     * add 22; {@link #REPORTS_FULL_CAP} or more contributes fully. Non-decreasing
     * in {@code citizenReports}, so more reports can never lower a score.
     */
    private static int normalizeReports(int citizenReports) {
        if (citizenReports <= 1) {
            return 0;
        }
        double scaled = 100.0 * (Math.log(citizenReports) / Math.log(2))
                / (Math.log(REPORTS_FULL_CAP) / Math.log(2));
        return (int) Math.min(100L, Math.round(scaled));
    }

    private static void requireAnalysis(AIAnalysisResult analysis) {
        if (analysis == null) {
            throw new IllegalArgumentException("analysis must not be null");
        }
    }
}
