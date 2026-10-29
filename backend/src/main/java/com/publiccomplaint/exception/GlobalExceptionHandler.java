package com.publiccomplaint.exception;

import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.api.ComplaintNotFoundException;
import com.publiccomplaint.api.UnauthorizedAccessException;
import com.publiccomplaint.service.ValidationException;
import com.publiccomplaint.storage.StorageException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Global handler that turns every unhandled REST error into the shared
 * {@link ApiErrorResponse} JSON shape, so the frontend always gets a
 * predictable error payload.
 *
 * <p>Foundation scope: generic 404/400/500 plus the Bean Validation hook
 * ({@code @Valid} failures) that the complaint/authentication APIs will use.
 * Domain-specific exceptions get their own handlers here in later phases.</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(UnauthorizedAccessException.class)
    public ResponseEntity<ApiErrorResponse> handleUnauthorized(UnauthorizedAccessException ex) {
        ApiErrorResponse body = ApiErrorResponse.of(HttpStatus.UNAUTHORIZED.value(), HttpStatus.UNAUTHORIZED.getReasonPhrase(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
    }

    /** Any domain/runtime exception not matched more specifically → 500. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        LOGGER.error("Unhandled API exception", ex);
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase(),
                "An unexpected error occurred.");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }


    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleBadRequest(IllegalArgumentException ex) {
        ApiErrorResponse body = ApiErrorResponse.of(HttpStatus.BAD_REQUEST.value(), HttpStatus.BAD_REQUEST.getReasonPhrase(), ex.getMessage());
        return ResponseEntity.badRequest().body(body);
    }

    /**
     * A spent abuse-guard allowance (too many recovery-code verifications) →
     * 429. The message is user-facing as written and says nothing about whether
     * an account exists.
     */
    @ExceptionHandler(com.publiccomplaint.api.TooManyRequestsException.class)
    public ResponseEntity<ApiErrorResponse> handleTooManyRequests(
            com.publiccomplaint.api.TooManyRequestsException ex) {
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                ex.getMessage());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(body);
    }

    /** Invalid complaint input (classic validator message) → 400. */
    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(ValidationException ex) {
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                ex.getMessage());
        return ResponseEntity.badRequest().body(body);
    }

    /** Unknown shared-issue reference → 404 with the shared shape. */
    @ExceptionHandler(com.publiccomplaint.issue.IssueNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleIssueNotFound(
            com.publiccomplaint.issue.IssueNotFoundException ex) {
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    /** Unknown complaint id → 404 with the shared shape. */
    @ExceptionHandler(ComplaintNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleComplaintNotFound(
            ComplaintNotFoundException ex) {
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    /**
     * AI provider or AI-response failure → 502 Bad Gateway: the complaint was
     * not stored; the caller can retry when the AI service recovers. The
     * parser's message is written to be shown to the user as-is.
     */
    @ExceptionHandler(AIException.class)
    public ResponseEntity<ApiErrorResponse> handleAi(AIException ex) {
        LOGGER.warn("AI analysis failed: {}", ex.getMessage(), ex);
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.BAD_GATEWAY.value(),
                HttpStatus.BAD_GATEWAY.getReasonPhrase(),
                "The AI analysis service is currently unavailable. "
                        + "Please try again in a few minutes.");
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
    }

    /**
     * A database lock conflict that survived the submission retry (see
     * {@code ComplaintController.submitWithDeadlockRetry}) → 503 Service
     * Unavailable. A deadlock is transient by definition and the complaint was
     * NOT stored, so the caller must see a retryable answer instead of a bare
     * 500 for someone else's simultaneous submission.
     */
    @ExceptionHandler(org.springframework.dao.ConcurrencyFailureException.class)
    public ResponseEntity<ApiErrorResponse> handleLockConflict(
            org.springframework.dao.ConcurrencyFailureException ex) {
        LOGGER.warn("Database lock conflict not resolved by retrying: {}", ex.getMessage(), ex);
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(),
                "The service is handling several submissions at once. "
                        + "Nothing was saved - please submit again in a moment.");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    /**
     * A Spring Data access failure anywhere (MySQL down, connection refused,
     * query timeout, pool exhausted) → the same 503 as {@link StorageException}.
     *
     * <p>Without this, an authentication-path database failure — a password
     * reset or a recovery-code check while MySQL is down — surfaced as an
     * indistinguishable generic 500, although the documented contract for a
     * database outage is 503. {@code ConcurrencyFailureException} is a subclass
     * and keeps its own, more specific handler.</p>
     */
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    public ResponseEntity<ApiErrorResponse> handleDataAccess(
            org.springframework.dao.DataAccessException ex) {
        LOGGER.error("Database access failure: {}", ex.getMessage(), ex);
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(),
                "The database is currently unavailable. Nothing was saved or changed - "
                        + "please try again in a moment.");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    /**
     * Database/storage failure (MySQL down, wrong configuration, SQL error) →
     * 503 Service Unavailable with an actionable, user-readable message. The
     * cause is logged server-side so operators can diagnose the real failure.
     */
    @ExceptionHandler(StorageException.class)
    public ResponseEntity<ApiErrorResponse> handleStorage(StorageException ex) {
        LOGGER.error("Database/storage failure: {}", ex.getMessage(), ex);
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(),
                "The complaint database is currently unavailable. Please verify "
                        + "that MySQL is running and try again.");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    /**
     * Validation foundation: shapes {@code @Valid @RequestBody} failures as
     * {@code { success, message, status, error, timestamp, fieldErrors }}.
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {

        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }

        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "Validation failed. Check the submitted data.");
        return ResponseEntity.badRequest().body(new ValidationBody(
                body.success(), body.message(), body.status(), body.error(),
                body.timestamp(), fieldErrors));
    }

    /** 404 with the shared shape when no handler matches (incl. unknown /api/... paths). */
    @Override
    protected ResponseEntity<Object> handleNoHandlerFoundException(
            NoHandlerFoundException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                "Resource not found: " + ex.getRequestURL());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    /** 404 with the shared shape when a static-resource lookup misses (no static mapping is exposed). */
    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(
            NoResourceFoundException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                "Resource not found: " + ex.getResourcePath());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    /** Malformed JSON body → 400 with the shared shape. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ApiErrorResponse body = ApiErrorResponse.of(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "Malformed request body.");
        return ResponseEntity.badRequest().body(body);
    }

    /** One-off response record extending the error shape with per-field messages. */
    private record ValidationBody(boolean success, String message, int status,
                                  String error, String timestamp,
                                  Map<String, String> fieldErrors) {
    }
}
