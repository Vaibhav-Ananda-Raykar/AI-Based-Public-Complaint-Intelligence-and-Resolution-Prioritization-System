package com.publiccomplaint.model;

import java.util.Optional;

/**
 * Result of the Java priority calculation (docs/04_OOP_DESIGN.md section 16).
 *
 * <p>The score is always in 0-100 and the level always matches the documented
 * thresholds, so callers cannot construct an inconsistent pair. The level is
 * derived here rather than trusted from outside, keeping the classification
 * logic in exactly one place.</p>
 *
 * <p>Also carries the per-factor contributions so the GUI can explain the score
 * (docs/07_PROJECT_RULES.md rule 29). Contributions are optional and may be absent
 * while calculating priority during live analysis.</p>
 *
 * <p>Pure data + level derivation. No AI calls, I/O, or calculation strategy.</p>
 */
public class PriorityResult {

    /** Documented priority thresholds (docs/03_SDD.md section 19). */
    public static final int MEDIUM_MIN = 40;
    public static final int HIGH_MIN = 70;
    public static final int CRITICAL_MIN = 90;

    private final int score;
    private final PriorityLevel level;
    private final Optional<Factors> factors;

    /**
     * @param score   priority score, clamped to 0-100
     * @param factors optional score-explanation contributions; may be null
     */
    public PriorityResult(int score, Factors factors) {
        if (score < 0 || score > 100) {
            throw new IllegalArgumentException("score must be in 0-100, got " + score);
        }
        this.score = score;
        this.level = deriveLevel(score);
        this.factors = Optional.ofNullable(factors);
    }

    /** Convenience constructor for results without an explanation breakdown. */
    public PriorityResult(int score) {
        this(score, null);
    }

    private static PriorityLevel deriveLevel(int score) {
        if (score >= CRITICAL_MIN) {
            return PriorityLevel.CRITICAL;
        }
        if (score >= HIGH_MIN) {
            return PriorityLevel.HIGH;
        }
        if (score >= MEDIUM_MIN) {
            return PriorityLevel.MEDIUM;
        }
        return PriorityLevel.LOW;
    }

    public int getScore() {
        return score;
    }

    public PriorityLevel getLevel() {
        return level;
    }

    /**
     * @return the per-factor contributions when this result was produced by a
     *         priority strategy, or empty for results created without a breakdown
     */
    public Optional<Factors> getFactors() {
        return factors;
    }

    @Override
    public String toString() {
        return "PriorityResult{score=" + score + ", level=" + level + '}';
    }

    /**
     * Score explanation (docs/07_PROJECT_RULES.md rule 29). Each contribution is
     * the factor's normalized 0-100 component before weighting is applied; the
     * strategy that builds this object documents the weighting.
     */
    public static final class Factors {
        private final int severityContribution;
        private final int safetyRiskContribution;
        private final int urgencyContribution;
        private final int affectedPeopleContribution;
        private final int relationsContribution;

        public Factors(int severityContribution, int safetyRiskContribution,
                       int urgencyContribution, int affectedPeopleContribution,
                       int relationsContribution) {
            this.severityContribution = requireRange(severityContribution, "severity");
            this.safetyRiskContribution = requireRange(safetyRiskContribution, "safetyRisk");
            this.urgencyContribution = requireRange(urgencyContribution, "urgency");
            this.affectedPeopleContribution = requireRange(affectedPeopleContribution, "affectedPeople");
            this.relationsContribution = requireRange(relationsContribution, "relations");
        }

        private static int requireRange(int value, String name) {
            if (value < 0 || value > 100) {
                throw new IllegalArgumentException(name + " contribution must be in 0-100, got " + value);
            }
            return value;
        }

        public int getSeverityContribution() {
            return severityContribution;
        }

        public int getSafetyRiskContribution() {
            return safetyRiskContribution;
        }

        public int getUrgencyContribution() {
            return urgencyContribution;
        }

        public int getAffectedPeopleContribution() {
            return affectedPeopleContribution;
        }

        public int getRelationsContribution() {
            return relationsContribution;
        }

        @Override
        public String toString() {
            return "Factors{severity=" + severityContribution
                    + ", safetyRisk=" + safetyRiskContribution
                    + ", urgency=" + urgencyContribution
                    + ", affectedPeople=" + affectedPeopleContribution
                    + ", relations=" + relationsContribution + '}';
        }
    }
}
