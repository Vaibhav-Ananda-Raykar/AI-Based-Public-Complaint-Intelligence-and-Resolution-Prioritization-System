package com.publiccomplaint.api;

/**
 * A caller has spent its allowance for one abuse-guarded operation (too many
 * recovery-code verifications, too many recovery requests). Mapped to
 * <strong>429</strong> by the global exception handler, using the shared error
 * shape the frontend already understands.
 *
 * <p>The message is written to be shown to the user as-is and never says
 * whether an account exists.</p>
 */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
