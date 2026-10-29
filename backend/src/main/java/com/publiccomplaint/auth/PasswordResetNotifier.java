package com.publiccomplaint.auth;

/**
 * Delivers a password-reset token to its account holder.
 *
 * <p>Delivery is configuration-driven: when an SMTP host is configured
 * ({@code APP_SMTP_HOST}) the token is emailed as a one-time reset link;
 * otherwise the notifier reports {@link #isConfigured() configured() == false}
 * and the caller falls back to the local, explicitly-labelled development flow
 * instead of pretending an email was sent.</p>
 *
 * <p>Implementations must never throw into the caller: a mail outage must not
 * fail account recovery or leak whether an account exists. Tokens are never
 * written to logs.</p>
 */
public interface PasswordResetNotifier {

    /** True when a real email transport is configured and available. */
    boolean isConfigured();

    /**
     * Attempts to deliver the reset token.
     *
     * <p>Reports what happened because the caller must never tell the user a
     * reset link "has been sent" unless the transport accepted the message: a
     * silently failed send would leave the account holder waiting for an email
     * that will never arrive, and would turn the recovery response into a
     * claim the provider never confirmed. The token itself is never logged.</p>
     *
     * @return {@code true} only when the transport accepted the message;
     *         {@code false} when no transport is configured or sending failed.
     */
    boolean sendResetToken(String email, String resetToken);

    /**
     * Attempts to deliver a short numeric recovery code. Best-effort; never
     * throws.
     *
     * <p>Unlike {@link #sendResetToken} this reports what happened, because the
     * caller must not tell the user "a code has been sent" when the transport
     * refused it: an undelivered code leaves the account holder with no way
     * forward and no way to know. The code itself is never logged.</p>
     *
     * @return {@code true} only when the transport accepted the message;
     *         {@code false} when no transport is configured or sending failed.
     */
    boolean sendResetOtp(String email, String otp);
}
