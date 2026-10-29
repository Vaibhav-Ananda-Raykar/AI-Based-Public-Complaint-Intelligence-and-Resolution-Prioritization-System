package com.publiccomplaint.model;

import java.util.Optional;

/**
 * Safety-risk levels.
 *
 * docs/05_AI_INTEGRATION.md section 10 defines the AI-facing scale as LOW/MEDIUM/HIGH.
 * That more specific rule is preferred over the SRS suggestion that also lists CRITICAL
 * (docs/07_PROJECT_RULES.md rule 57), so the scale stays consistent across the app.
 */
public enum SafetyRisk {
    LOW,
    MEDIUM,
    HIGH;

    /**
     * Case-insensitive lookup used when parsing AI responses (Module 3).
     *
     * @return the matching safety risk, or empty if the value is not a known level.
     */
    public static Optional<SafetyRisk> fromString(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase().replace(' ', '_').replace('-', '_');
        for (SafetyRisk risk : values()) {
            if (risk.name().equals(normalized)) {
                return Optional.of(risk);
            }
        }
        return Optional.empty();
    }
}
