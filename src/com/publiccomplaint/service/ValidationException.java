package com.publiccomplaint.service;

/**
 * Thrown when complaint input fails validation (docs/02_SRS.md FR-004, section 49).
 *
 * <p>Checked on purpose: invalid user input is an expected, recoverable condition,
 * so the compiler forces the caller (GUI/service) to handle it and show a clear
 * message instead of proceeding with unusable input. The message is written to be
 * shown to the user as-is (docs/07_PROJECT_RULES.md rule 38).</p>
 */
public class ValidationException extends Exception {

    public ValidationException(String message) {
        super(message);
    }
}
