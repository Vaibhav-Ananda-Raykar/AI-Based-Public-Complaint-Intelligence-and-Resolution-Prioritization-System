package com.publiccomplaint.ai;

/**
 * Checked exception for AI-layer failures (docs/04_OOP_DESIGN.md section 20).
 *
 * <p>Checked on purpose: an AI failure is an expected, recoverable condition
 * (docs/02_SRS.md NFR — a temporary AI error must not crash the application),
 * so callers are forced to handle it and show a meaningful, user-readable
 * error (docs/07_PROJECT_RULES.md rule 38) instead of crashing.</p>
 *
 * <p>Covers configuration (missing API key), network, API, and timeout errors
 * from any {@link AIProvider}. The exception hierarchy is deliberately small
 * (docs/03_SDD.md section 36) — subclasses are added only when they carry
 * meaningfully different handling.</p>
 */
public class AIException extends Exception {

    public AIException(String message) {
        super(message);
    }

    public AIException(String message, Throwable cause) {
        super(message, cause);
    }
}
