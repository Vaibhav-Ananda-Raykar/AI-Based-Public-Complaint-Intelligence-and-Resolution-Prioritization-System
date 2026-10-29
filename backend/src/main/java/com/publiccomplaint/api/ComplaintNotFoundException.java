package com.publiccomplaint.api;

/**
 * Thrown when a complaint id does not exist in the database; mapped to HTTP
 * 404 with the shared error shape by {@code GlobalExceptionHandler}.
 */
public class ComplaintNotFoundException extends RuntimeException {

    public ComplaintNotFoundException(String id) {
        super("Complaint not found: " + id);
    }
}
