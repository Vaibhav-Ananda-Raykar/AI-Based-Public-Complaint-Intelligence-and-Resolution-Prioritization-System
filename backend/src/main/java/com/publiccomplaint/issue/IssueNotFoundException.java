package com.publiccomplaint.issue;

/**
 * Raised when a shared issue reference does not exist, or exists but is invisible
 * to the caller. Mapped to 404 by the global exception handler, exactly like an
 * unknown complaint id.
 */
public class IssueNotFoundException extends RuntimeException {

    public IssueNotFoundException(String issueId) {
        super("Issue not found: " + issueId);
    }
}
