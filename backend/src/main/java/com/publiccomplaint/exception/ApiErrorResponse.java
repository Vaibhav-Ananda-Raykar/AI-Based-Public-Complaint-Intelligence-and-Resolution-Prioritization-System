package com.publiccomplaint.exception;

import java.time.Instant;

/**
 * Consistent JSON error shape for every failed request, e.g.
 *
 * <pre>{@code
 * {
 *   "success": false,
 *   "message": "Resource not found",
 *   "status": 404,
 *   "timestamp": "2026-09-25T10:00:00Z"
 * }
 * }</pre>
 *
 * <p>Simple and deliberately not overengineered; validation errors will reuse
 * this shape (with a field-detail map) in later phases.</p>
 *
 * @param success   always {@code false} for errors
 * @param message   human-readable summary of what went wrong
 * @param status    HTTP status code echoed back
 * @param error     HTTP reason phrase, kept for debugging convenience
 * @param timestamp ISO-8601 instant of when the error was produced
 */
public record ApiErrorResponse(
        boolean success,
        String message,
        int status,
        String error,
        String timestamp) {

    public static ApiErrorResponse of(int status, String error, String message) {
        return new ApiErrorResponse(false, message, status, error, Instant.now().toString());
    }
}
