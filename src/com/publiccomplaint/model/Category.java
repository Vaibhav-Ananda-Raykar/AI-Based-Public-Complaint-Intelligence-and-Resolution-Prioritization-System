package com.publiccomplaint.model;

import java.util.Optional;

/**
 * Fixed complaint categories (docs/02_SRS.md FR-010, docs/05_AI_INTEGRATION.md section 6).
 *
 * The AI must choose one of these values and must not invent new categories.
 * Unknown values are handled by the parser, never by silently guessing here.
 */
public enum Category {
    ROAD,
    WATER,
    ELECTRICITY,
    WASTE,
    DRAINAGE,
    STREETLIGHT,
    TRAFFIC,
    PUBLIC_SAFETY,
    PARK,
    OTHER;

    /**
     * Case-insensitive lookup used when parsing AI responses (Module 3).
     *
     * @return the matching category, or empty if the value is not a known category
     *         (the parser decides whether to reject or normalize to OTHER).
     */
    public static Optional<Category> fromString(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase().replace(' ', '_').replace('-', '_');
        for (Category category : values()) {
            if (category.name().equals(normalized)) {
                return Optional.of(category);
            }
        }
        return Optional.empty();
    }
}
