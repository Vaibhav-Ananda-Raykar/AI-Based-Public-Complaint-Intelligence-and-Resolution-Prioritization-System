package com.publiccomplaint.model;

import java.util.Locale;

/**
 * Deterministic safety classification attached to an analysis, kept separate
 * from the AI's own category/severity values.
 *
 * <p>The AI response is untrusted and may understate a danger (or return its
 * generic "unknown issue" fallback). {@code SafetyTriage} therefore evaluates
 * the citizen's own text against documented rules before the priority is
 * calculated. When a rule matches, this marker records <em>why</em> the stored
 * classification is more severe than the AI's response: the columns
 * {@code severity}, {@code urgency} and {@code safety_risk} then describe the
 * safety floor, while the citizen's description remains untouched.</p>
 *
 * <p>Persisted in {@code complaints.safety_override}. A value of {@link #NONE}
 * is stored as {@code NULL}, so ordinary AI-classified rows carry no marker and
 * existing rows keep their meaning.</p>
 */
public enum SafetyOverride {

    /** No deterministic rule matched; the classification is the AI's own. */
    NONE,

    /** A structure (bridge, building, wall, pillar, ...) is reported at risk of collapsing. */
    STRUCTURAL_COLLAPSE,

    /** A live/exposed electrical conductor is reported in a dangerous situation. */
    ELECTRICAL_HAZARD;

    /**
     * True when this marker represents a confirmed, potentially imminent
     * danger to life. Such an analysis can never be scored below CRITICAL.
     */
    public boolean isConfirmedImminentDanger() {
        return this != NONE;
    }

    /** Parses a stored column value; null/blank/unknown values mean "no override". */
    public static SafetyOverride from(String value) {
        if (value == null || value.isBlank()) {
            return NONE;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            /* A legacy or hand-edited token must not break the read path; an
               unknown marker is treated as no override rather than inventing one. */
            return NONE;
        }
    }
}
