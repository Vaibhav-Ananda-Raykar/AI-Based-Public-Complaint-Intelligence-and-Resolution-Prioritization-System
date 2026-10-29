package com.publiccomplaint.auth;

import com.publiccomplaint.api.UnauthorizedAccessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP layer of the three portals' authentication: registration, login,
 * logout, the "who am I" check and password recovery.
 *
 * <p>This class only validates the request bodies and shapes the responses;
 * credentials, sessions and reset tokens are handled by {@link AuthService}.
 * Validation messages are user-facing, so they are written out in full rather
 * than assembled from fragments.</p>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /* Validation rules, kept together so the business rules are easy to find. */
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_EMAIL_LENGTH = 120;
    private static final String EMAIL_PATTERN = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$";
    private static final String MOBILE_PATTERN = "^[6-9]\\d{9}$";
    private static final String PASSWORD_PATTERN = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,}$";

    /* Recovery mechanisms. Codes are always six digits. */
    private static final String MODE_OTP = "OTP";
    private static final String MODE_TOKEN = "TOKEN";
    private static final int OTP_DIGITS = 6;

    private final AuthService authService;
    private final PasswordResetNotifier resetNotifier;

    /**
     * Defaults to FALSE: a normal response never carries a reset token (the
     * token then travels only by email). {@code APP_EXPOSE_RESET_TOKEN=true} is
     * the explicit, local-development-only opt-in for a deployment with no SMTP.
     */
    private final boolean exposeResetToken;

    /**
     * FALSE by default: the shipped recovery mechanism is the one-time token,
     * sent by email. A deployment that would rather have users type an emailed
     * code opts in with {@code APP_RESET_OTP_ENABLED=true}.
     */
    private final boolean otpEnabled;

    private final long otpTtlSeconds;

    public AuthController(
            AuthService authService,
            PasswordResetNotifier resetNotifier,
            @Value("${app.reset.expose-token:false}") boolean exposeResetToken,
            @Value("${app.reset.otp.enabled:false}") boolean otpEnabled,
            @Value("${app.reset.otp.ttl-seconds:300}") long otpTtlSeconds) {
        this.authService = authService;
        this.resetNotifier = resetNotifier;
        this.exposeResetToken = exposeResetToken;
        this.otpEnabled = otpEnabled;
        this.otpTtlSeconds = otpTtlSeconds;
    }

    /* ------------------------------------------------------------------
       Request and response bodies
       Records keep the JSON contract in one obvious place: the component name
       is the JSON field name.
    ------------------------------------------------------------------ */

    public record RegisterRequest(String fullName, String email, String mobile, String password) {
    }

    public record LoginRequest(String identity, String password) {
    }

    public record UserDto(Long id, String fullName, String email, String mobile, String role, String department) {
    }

    public record AuthResponse(boolean success, String message, String token, UserDto user) {
    }

    public record ForgotPasswordRequest(String identity) {
    }

    /**
     * Recovery request response. {@code mode} tells the interface which step
     * comes next (a code, or the one-time token), {@code resetToken} is filled
     * ONLY by the explicitly-enabled local development flow (never by default),
     * and {@code delivered} reports transport health — "the mail transport is up
     * and the last attempt was accepted" — never whether this address has an
     * account. The recovery CODE is never part of a response.
     */
    public record ForgotPasswordResponse(
            boolean success, String message, String resetToken, String mode, boolean delivered) {
    }

    /** Which recovery mechanism this deployment can actually serve. No account data. */
    public record RecoveryModeResponse(
            boolean success,
            String message,
            String mode,
            boolean emailDeliveryConfigured,
            int otpDigits,
            long otpExpiresInSeconds,
            boolean tokenExposed) {
    }

    public record OtpVerifyRequest(String identity, String otp) {
    }

    /** The one-time ticket that authorises the password change — never the code itself. */
    public record OtpVerifyResponse(boolean success, String message, String resetTicket) {
    }

    public record ResetPasswordRequest(String token, String newPassword) {
    }

    /* ------------------------------------------------------------------
       Registration and sign-in
    ------------------------------------------------------------------ */

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@RequestBody RegisterRequest request) {
        validateRegistration(request);

        UserEntity newUser = authService.register(
                request.fullName(), request.email(), request.mobile(), request.password());
        String token = authService.login(request.email(), request.password());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AuthResponse(true, "Registration successful.", token, toDto(newUser)));
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest request) {
        if (request == null || request.identity() == null || request.password() == null) {
            throw new IllegalArgumentException("Identity and password are required.");
        }
        String token = authService.login(request.identity(), request.password());
        AccountPrincipal signedInUser = authService.authenticate(token);
        return new AuthResponse(true, "Login successful.", token, toDto(signedInUser));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String header) {
        authService.logout(AuthToken.fromAuthorizationHeader(header));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public AuthResponse me(@RequestHeader(value = "Authorization", required = false) String header) {
        AccountPrincipal user = authService.authenticate(AuthToken.fromAuthorizationHeader(header));
        if (user == null) {
            throw new UnauthorizedAccessException("Authentication required.");
        }
        return new AuthResponse(true, "Authenticated.", null, toDto(user));
    }

    /* ------------------------------------------------------------------
       Password recovery
    ------------------------------------------------------------------ */

    /**
     * Reports which recovery mechanism this deployment serves, so the interface
     * never shows a code screen that cannot deliver a code. It exposes
     * deployment configuration only — never whether a particular address has an
     * account.
     *
     * <p>The shipped answer is TOKEN: the token flow is the mechanism a default
     * deployment serves. OTP is reported only when the deployment has opted into
     * codes ({@code app.reset.otp.enabled=true}) AND a mail transport exists to
     * carry them.</p>
     */
    @GetMapping("/password/recovery-mode")
    public RecoveryModeResponse recoveryMode() {
        boolean emailDeliveryConfigured = isEmailDeliveryConfigured();
        boolean serveRecoveryCodes = otpEnabled && emailDeliveryConfigured;

        String message = serveRecoveryCodes
                ? "Enter your email address to receive a one-time code."
                : "Enter your email or mobile number to request a reset.";

        return new RecoveryModeResponse(
                true,
                message,
                serveRecoveryCodes ? MODE_OTP : MODE_TOKEN,
                emailDeliveryConfigured,
                OTP_DIGITS,
                otpTtlSeconds,
                exposeResetToken);
    }

    /**
     * Requests a password reset. The response is deliberately uniform: an
     * unknown identity, a throttled request and a real request are
     * indistinguishable, so the endpoint cannot be used to discover which emails
     * have accounts.
     *
     * <p>The shipped mechanism is the one-time TOKEN, which travels by email. A
     * deployment that explicitly opts into emailed codes
     * ({@code app.reset.otp.enabled=true}) is served the 6-digit code instead,
     * and even then the code is NEVER returned in this response. The one-time
     * token is echoed back only while {@code app.reset.expose-token} is true —
     * the explicit local-development opt-in for a box with no SMTP, never the
     * shipped behaviour.</p>
     */
    @PostMapping("/password/forgot")
    public ForgotPasswordResponse forgotPassword(@RequestBody ForgotPasswordRequest request) {
        if (request == null || request.identity() == null || request.identity().isBlank()) {
            throw new IllegalArgumentException("Email or mobile number is required.");
        }
        String identity = request.identity().trim();

        /* A code can only travel by email, so the code flow is offered only when
           a transport exists AND the identity is an address. Otherwise the
           request falls through to the token flow, which works offline. */
        if (otpEnabled && isEmailDeliveryConfigured() && identity.contains("@")) {
            return requestRecoveryCode(identity);
        }
        return issueResetToken(identity);
    }

    private ForgotPasswordResponse requestRecoveryCode(String emailAddress) {
        authService.requestPasswordOtp(emailAddress);

        if (authService.isOtpDeliveryDegraded()) {
            /* Stated plainly, and stated to EVERY caller during the degraded
               window, so it cannot be read as "this address has an account". */
            return new ForgotPasswordResponse(
                    true,
                    "We could not send the recovery code right now. "
                            + "Please try again in a moment, or contact an administrator.",
                    null,
                    MODE_OTP,
                    false);
        }
        return new ForgotPasswordResponse(
                true,
                "If an account matches that email address, a one-time code has been sent to it.",
                null,
                MODE_OTP,
                true);
    }

    private ForgotPasswordResponse issueResetToken(String identity) {
        String token = authService.requestPasswordReset(identity);
        boolean emailDeliveryConfigured = isEmailDeliveryConfigured();

        /* A refused send is never reported as a success. The answer is given to
           EVERY caller during the window — including callers whose address has
           no account — so honesty about transport health cannot become a way to
           discover which addresses are registered. */
        if (authService.isTokenDeliveryDegraded()) {
            return new ForgotPasswordResponse(
                    true,
                    "We could not send the recovery email right now. "
                            + "Please try again in a moment, or contact an administrator.",
                    null,
                    MODE_TOKEN,
                    false);
        }

        if (!exposeResetToken || token == null) {
            /* The normal response: no token is ever returned, and the wording is
               the same conditional sentence for registered and unregistered
               addresses. Transport health is identical for every caller at this
               moment: true only while a provider is configured and has not just
               refused a message. */
            String message = emailDeliveryConfigured
                    ? "If an account matches that email or mobile number, a reset link has been sent "
                            + "to its email address."
                    : "If an account matches that email or mobile number, reset instructions were issued. "
                            + "Contact an administrator if you do not receive them.";
            return new ForgotPasswordResponse(true, message, null, MODE_TOKEN, emailDeliveryConfigured);
        }

        /* Local development only (APP_EXPOSE_RESET_TOKEN=true): the mechanism
           that already worked keeps working where there is no SMTP to carry it. */
        return new ForgotPasswordResponse(
                true,
                "Use this one-time local reset token within 15 minutes.",
                token,
                MODE_TOKEN,
                false);
    }

    /**
     * Verifies a recovery code. On success the response carries a single-use
     * reset TICKET (never the code), which {@code /password/reset} exchanges for
     * the new password — a code on its own can never change a password.
     *
     * <p>Failures never reveal whether the address has an account: an unknown
     * address, a wrong code and an expired code all answer with the same message,
     * and the spent-failure-budget answer (429) is reached by unknown addresses
     * too, because failures are counted per identity by
     * {@link RecoveryVerificationLimiter}.</p>
     */
    @PostMapping("/password/otp/verify")
    public OtpVerifyResponse verifyRecoveryCode(@RequestBody OtpVerifyRequest request) {
        if (request == null || request.identity() == null || request.identity().isBlank()
                || request.otp() == null) {
            throw new IllegalArgumentException("Email address and code are required.");
        }
        if (!otpEnabled) {
            throw new IllegalArgumentException(
                    "Recovery codes are not enabled on this deployment. Request a reset link instead.");
        }
        String resetTicket = authService.verifyPasswordOtp(request.identity(), request.otp());
        return new OtpVerifyResponse(true, "Code verified. Choose your new password.", resetTicket);
    }

    @PostMapping("/password/reset")
    public ResponseEntity<Void> resetPassword(@RequestBody ResetPasswordRequest request) {
        if (request == null || request.token() == null || request.newPassword() == null) {
            throw new IllegalArgumentException("Reset token and new password are required.");
        }
        authService.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    /* ------------------------------------------------------------------
       Helpers
    ------------------------------------------------------------------ */

    private boolean isEmailDeliveryConfigured() {
        return resetNotifier != null && resetNotifier.isConfigured();
    }

    /** Rejects an invalid registration before any account row is written. */
    private void validateRegistration(RegisterRequest request) {
        if (request == null || request.fullName() == null || request.email() == null
                || request.password() == null) {
            throw new IllegalArgumentException("Name, email and password are required.");
        }

        String fullName = request.fullName().trim();
        if (fullName.isEmpty() || fullName.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Name must contain 1 to 100 characters.");
        }

        String email = request.email().trim();
        if (email.length() > MAX_EMAIL_LENGTH || !email.matches(EMAIL_PATTERN)) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }

        /* The mobile number is optional; when given it must be a 10-digit Indian
           number starting with 6-9. Spaces and dashes are formatting only. */
        String mobile = request.mobile();
        if (mobile != null && !mobile.isBlank()
                && !mobile.replaceAll("\\s|-", "").matches(MOBILE_PATTERN)) {
            throw new IllegalArgumentException(
                    "Enter a valid 10-digit mobile number starting with 6 to 9.");
        }

        if (!request.password().matches(PASSWORD_PATTERN)) {
            throw new IllegalArgumentException(
                    "Password must be at least 8 characters and include uppercase, lowercase and a digit.");
        }
    }

    private static UserDto toDto(AccountPrincipal user) {
        return new UserDto(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getMobile(),
                user.getRole(),
                user.getDepartment());
    }
}
