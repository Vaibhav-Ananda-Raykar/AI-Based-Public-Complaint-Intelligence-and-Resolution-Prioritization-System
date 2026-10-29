package com.publiccomplaint.storage;

/**
 * Checked exception for storage-layer failures
 * (docs/06_TDD.md TC-042: "StorageException or equivalent error").
 *
 * <p>Checked on purpose: a failed save/load is an expected, recoverable
 * condition that callers must handle with a meaningful user-facing message
 * (docs/07_PROJECT_RULES.md rule 38) instead of crashing the application
 * (docs/02_SRS.md: a temporary file error must not crash the app).</p>
 */
public class StorageException extends Exception {

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
