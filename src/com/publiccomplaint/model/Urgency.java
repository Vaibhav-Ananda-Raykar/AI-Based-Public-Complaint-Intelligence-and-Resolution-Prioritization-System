package com.publiccomplaint.model;

import java.util.Optional;

/**
 * Urgency levels (docs/02_SRS.md FR-013). Invalid values must be rejected
 * by the parser, never guessed (docs/06_TDD.md TC-015).
 */
public enum Urgency {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL;

    /**
     * Case-insensitive lookup used when parsing AI responses (Module 3).
     *
     * @return the matching urgency, or empty if the value is not a known level.
     */
    public static Optional<Urgency> fromString(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase().replace(' ', '_').replace('-', '_');
        for (Urgency urgency : values()) {
            if (urgency.name().equals(normalized)) {
                return Optional.of(urgency);
            }
        }
        return Optional.empty();
    }
}
