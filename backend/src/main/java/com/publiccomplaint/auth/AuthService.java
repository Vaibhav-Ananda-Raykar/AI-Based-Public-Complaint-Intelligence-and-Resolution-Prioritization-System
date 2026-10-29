package com.publiccomplaint.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Authentication across the two account schemas: registration creates rows in
 * {@code citizen_portal.citizen_users}; login accepts citizens
 * ({@code citizen_portal.citizen_users}) and staff
 * ({@code staff_portal.staff_users}). Sessions store the account id plus a
 * role/department snapshot instead of a cross-schema foreign key, so a session
 * resolves without joining across schemas; the snapshot lets complaint
 * authorization decide ownership and department scope from the session row.
 *
 * <p>Password recovery has two mechanisms that share one completion step:</p>
 *
 * <ul>
 *   <li><strong>Email OTP (preferred)</strong> — {@link #requestPasswordOtp}
 *       emails a 6-digit code; {@link #verifyPasswordOtp} checks it and mints a
 *       single-use reset token. Only reachable when a mail transport is
 *       configured, so an unconfigured deployment never shows a code screen it
 *       cannot serve.</li>
 *   <li><strong>Reset token (fallback)</strong> — {@link #requestPasswordReset}
 *       issues the token directly, exactly as before.</li>
 * </ul>
 *
 * <p>Both end in {@link #resetPassword}, which is the only place a password is
 * changed: an OTP is never sufficient on its own, it only authorises the
 * request that carries the new password.</p>
 */
@Service
public class AuthService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuthService.class);

    /** Reset token / verification-ticket lifetime (the documented 15 minutes). */
    private static final Duration RESET_TTL = Duration.ofMinutes(15);

    /** Digits in a recovery code. Six is the brief's preferred length. */
    private static final int OTP_DIGITS = 6;

    /**
     * Shared generator for tokens and codes. {@code SecureRandom} is itself
     * thread-safe and expensive to seed, so one instance is used for every
     * credential the service creates rather than one per call.
     */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /**
     * One message for "no such account", "wrong code", "expired" and "already
     * used". They are deliberately indistinguishable: any difference in wording
     * would let the endpoint be used to discover which addresses have accounts.
     */
    private static final String INVALID_CODE_MESSAGE =
            "That code is not valid or has expired. Request a new one.";

    /** Shown once the failure budget for an identity is spent. */
    private static final String TOO_MANY_ATTEMPTS_MESSAGE =
            "Too many incorrect codes. Wait a few minutes before requesting a new one.";

    private final AccountService accounts;
    private final AuthSessionRepository sessions;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordResetOtpRepository otpChallenges;
    private final PasswordHasher hasher;
    private final DemoPasswordOverrideRepository demoOverrides;
    private final PasswordResetNotifier resetNotifier;
    private final ResetRequestThrottle resetThrottle;
    private final RecoveryVerificationLimiter verifyLimiter;

    /* Recovery-code tuning. Every field carries a working default, so the plain
       constructors used by unit tests behave like an unconfigured deployment. */
    @org.springframework.beans.factory.annotation.Value("${app.reset.otp.ttl-seconds:300}")
    private long otpTtlSeconds = 300;
    @org.springframework.beans.factory.annotation.Value("${app.reset.otp.max-attempts:5}")
    private int otpMaxAttempts = 5;
    @org.springframework.beans.factory.annotation.Value("${app.reset.otp.degraded-seconds:60}")
    private long otpDegradedSeconds = 60;

    /**
     * Set when a code could not be handed to the mail transport. Every recovery
     * response inside the following {@code app.reset.otp.degraded-seconds}
     * window reports the delivery failure — for addresses with accounts and
     * addresses without them alike — so the caller is never told "a code has
     * been sent" when it has not, and that honesty cannot be turned into an
     * account-existence oracle.
     */
    private volatile long otpDeliveryDegradedUntil = 0;

    /**
     * The token flow's mirror of {@link #otpDeliveryDegradedUntil}: set when a
     * configured transport refused a reset-link message. Inside the window every
     * token-flow response — for addresses with accounts and without them alike —
     * reports that delivery failed, so
     *   (a) a send failure is never reported as a success (the provider never
     *       confirmed it), and
     *   (b) the failure answer stays non-enumerating, because it depends only on
     *       transport health, never on whether an address has an account.
     * When no transport is configured the window is never opened: the local flow
     * makes no delivery claim at all.
     */
    private volatile long tokenDeliveryDegradedUntil = 0;

    private final DemoAccountInitializer demoAccounts;

    @org.springframework.beans.factory.annotation.Autowired
    public AuthService(AccountService accounts, AuthSessionRepository sessions,
                       PasswordResetTokenRepository resetTokens, PasswordHasher hasher,
                       DemoAccountInitializer demoAccounts, DemoPasswordOverrideRepository demoOverrides,
                       PasswordResetNotifier resetNotifier, ResetRequestThrottle resetThrottle,
                       PasswordResetOtpRepository otpChallenges, RecoveryVerificationLimiter verifyLimiter) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.resetTokens = resetTokens;
        this.hasher = hasher;
        this.demoAccounts = demoAccounts;
        this.demoOverrides = demoOverrides;
        this.resetNotifier = resetNotifier;
        this.resetThrottle = resetThrottle;
        this.otpChallenges = otpChallenges;
        this.verifyLimiter = verifyLimiter;
    }

    /**
     * Constructor for unit tests: no email transport and no throttling, so the
     * token-generation and password-update behavior is exercised directly.
     */
    public AuthService(AccountService accounts, AuthSessionRepository sessions,
                       PasswordResetTokenRepository resetTokens, PasswordHasher hasher,
                       DemoAccountInitializer demoAccounts, DemoPasswordOverrideRepository demoOverrides) {
        this(accounts, sessions, resetTokens, hasher, demoAccounts, demoOverrides, null, null, null, null);
    }

    /**
     * Constructor for the password-recovery-code unit tests: a real (in practice
     * mocked) code repository and limiter, but still no mail transport.
     */
    public AuthService(AccountService accounts, AuthSessionRepository sessions,
                       PasswordResetTokenRepository resetTokens, PasswordHasher hasher,
                       DemoAccountInitializer demoAccounts, DemoPasswordOverrideRepository demoOverrides,
                       PasswordResetOtpRepository otpChallenges, PasswordResetNotifier resetNotifier,
                       RecoveryVerificationLimiter verifyLimiter) {
        this(accounts, sessions, resetTokens, hasher, demoAccounts, demoOverrides, resetNotifier, null,
                otpChallenges, verifyLimiter);
    }

    @Transactional
    public UserEntity register(String name, String email, String mobile, String password) {
        email = email.trim().toLowerCase();
        mobile = mobile == null ? null : mobile.replaceAll("\\s|-", "");
        if (accounts.citizenEmailExists(email)) {
            throw new IllegalArgumentException("An account with this email already exists.");
        }
        if (mobile != null && !mobile.isBlank() && accounts.citizenMobileExists(mobile)) {
            throw new IllegalArgumentException("An account with this mobile number already exists.");
        }
        CitizenUserEntity saved = accounts.register(name.trim(), email, mobile, hasher.hash(password));
        return UserEntity.from(saved);
    }

    @Transactional
    public String login(String identity, String password) {
        /* Self-heal hook: on the very first login after a start this waits for
           the demo-account verification to finish, so a drifted hash is
           repaired before this attempt is judged (no boot race, no spurious
           "Invalid credentials" right after startup). No-op afterwards. */
        demoAccounts.ensureVerified();
        String i = identity.trim();
        Optional<AccountPrincipal> found = lookup(i);
        if (found.isEmpty()) {
            /* Diagnostics only (no secrets): pinpoint WHICH of the three failure
               steps fired. "Account not found" right after a restart usually means
               the server owning port 3306 changed — correlate with the boot-time
               "Auth database target" line in the backend log. */
            LOGGER.warn("Login rejected: no account matches '{}' in citizen_portal.citizen_users / staff_portal.staff_users on the server owning port 3306 (see the 'Auth database target' boot line).", i);
            throw new IllegalArgumentException("Invalid credentials.");
        }
        AccountPrincipal u = found.get();
        if (!"ACTIVE".equals(u.getStatus())) {
            LOGGER.warn("Login rejected: account '{}' has status '{}' instead of ACTIVE.", u.getEmail(), u.getStatus());
            throw new IllegalArgumentException("Invalid credentials.");
        }
        if (!hasher.matches(password, u.getPasswordHash())) {
            LOGGER.warn("Login rejected: password does not match the stored hash for '{}'.", u.getEmail());
            throw new IllegalArgumentException("Invalid credentials.");
        }
        LOGGER.info("Login ok: '{}' authenticated with role {}.", u.getEmail(), u.getRole());
        byte[] raw = new byte[32];
        SECURE_RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        AuthSessionEntity s = new AuthSessionEntity();
        s.setTokenHash(hashToken(token));
        s.setAccountId(u.getId());
        s.setAccountRole(u.getRole());
        s.setAccountDepartment(u.getDepartment());
        s.setAccountName(u.getFullName());
        s.setAccountEmail(u.getEmail());
        s.setExpiresAt(LocalDateTime.now().plusHours(12));
        sessions.save(s);
        return token;
    }

    /**
     * Resolves a session token to the live account. The row is looked up in
     * the schema the snapshot role points at; citizens resolve from
     * citizen_portal, officers/admins from staff_portal.
     */
    public AccountPrincipal authenticate(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return sessions.findByTokenHashAndExpiresAtAfter(hashToken(token), LocalDateTime.now())
                .map(session -> accounts.findAccountByIdAndRole(session.getAccountId(), session.getAccountRole()).orElse(null))
                .orElse(null);
    }

    @Transactional
    public void logout(String token) {
        if (token != null) {
            sessions.deleteByTokenHash(hashToken(token));
        }
    }

    /**
     * Issues a single-use, 15-minute reset token and, when email delivery is
     * configured, sends it to the account's address. Returns the raw token for
     * the local development flow, or {@code null} when no active account
     * matches or the request was throttled — the caller must not distinguish
     * those cases in a response.
     *
     * <p>This is the fallback path. It is used when recovery-code delivery is
     * unavailable, so the mechanism that already worked keeps working.</p>
     *
     * <p>Delivery outcome is recorded rather than thrown: a message the provider
     * refused opens {@link #tokenDeliveryDegradedUntil}, which the controller
     * turns into an honest "could not send" answer for every caller for the next
     * few seconds (see {@link #isTokenDeliveryDegraded()}).</p>
     */
    @Transactional
    public String requestPasswordReset(String identity) {
        String value = identity == null ? "" : identity.trim();
        /* Abuse protection first: a rapid repeat for the same identity is
           dropped silently so it cannot be used to probe accounts or to flood
           a mailbox. */
        if (resetThrottle != null && !resetThrottle.allow(value)) {
            LOGGER.info("Password-reset request throttled; no new token issued.");
            return null;
        }
        AccountPrincipal user = lookupAccount(value);
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return null;
        }
        String token = issueResetToken(user, RESET_TTL);
        /* Delivery is best-effort and outside the caller's control flow: a mail
           outage must not fail recovery, and the notifier never logs the token.
           The boolean is what keeps the public response honest — a send that was
           refused is recorded here so the controller can stop claiming a link
           was sent. With no transport configured nothing is attempted and no
           claim is made (the local flow), so the window stays closed. */
        if (resetNotifier != null) {
            boolean sent = false;
            try {
                sent = resetNotifier.sendResetToken(user.getEmail(), token);
            } catch (RuntimeException e) {
                /* The interface forbids throwing; this is belt and braces. */
                LOGGER.warn("Password-reset delivery failed: {}", e.getMessage());
            }
            /* Only a transport that EXISTS and then refuses opens the window: an
               unconfigured deployment makes no delivery claim at all, so there is
               nothing to retract and nothing to tell other callers. */
            if (!sent && resetNotifier.isConfigured()) {
                tokenDeliveryDegradedUntil = System.currentTimeMillis()
                        + Math.max(0, otpDegradedSeconds) * 1000L;
                LOGGER.warn("Password-reset email was not delivered; recovery responses report a delivery "
                        + "failure for the next {} s.", otpDegradedSeconds);
            }
        }
        return token;
    }

    /** True while a recent refused send means "a reset link has been sent" must not be claimed. */
    public boolean isTokenDeliveryDegraded() {
        return System.currentTimeMillis() < tokenDeliveryDegradedUntil;
    }

    /**
     * Starts email-code recovery: generates an unpredictable 6-digit code, keeps
     * only its PBKDF2 hash, invalidates every earlier code for the account and
     * asks the transport to deliver it.
     *
     * <p>Returns {@link OtpRequestOutcome#ACCEPTED_SILENTLY} for an unknown or
     * inactive identity and for a throttled repeat, indistinguishably from a
     * real request. Only {@link OtpRequestOutcome#DELIVERY_FAILED} is allowed to
     * change the public response, and it is reported for every caller during the
     * degraded window, not just for the account whose message bounced.</p>
     */
    @Transactional
    public OtpRequestOutcome requestPasswordOtp(String identity) {
        String value = identity == null ? "" : identity.trim();
        if (resetThrottle != null && !resetThrottle.allow(value)) {
            LOGGER.info("Password-recovery code request throttled; no new code issued.");
            return OtpRequestOutcome.ACCEPTED_SILENTLY;
        }
        /* A code can only travel by email, so a mobile-number identity keeps the
           token flow: never generate a code that has nowhere to go. */
        AccountPrincipal user = value.contains("@") ? lookupAccount(value) : null;
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return OtpRequestOutcome.ACCEPTED_SILENTLY;
        }
        String code = newCode();
        otpChallenges.deleteByAccountIdAndAccountRole(user.getId(), user.getRole());
        PasswordResetOtpEntity challenge = new PasswordResetOtpEntity();
        challenge.setAccountId(user.getId());
        challenge.setAccountRole(user.getRole());
        challenge.setOtpHash(hasher.hash(code));
        challenge.setAttempts(0);
        challenge.setMaxAttempts(otpMaxAttempts);
        challenge.setExpiresAt(LocalDateTime.now().plusSeconds(otpTtlSeconds));
        otpChallenges.save(challenge);

        boolean sent = false;
        if (resetNotifier != null) {
            try {
                sent = resetNotifier.sendResetOtp(user.getEmail(), code);
            } catch (RuntimeException e) {
                LOGGER.warn("Password-recovery code delivery failed: {}", e.getMessage());
            }
        }
        if (!sent) {
            /* No code may survive a message that never left: keeping it would
               leave a live credential nobody can read. */
            otpChallenges.deleteByAccountIdAndAccountRole(user.getId(), user.getRole());
            otpDeliveryDegradedUntil = System.currentTimeMillis() + Math.max(0, otpDegradedSeconds) * 1000L;
            LOGGER.warn("Password-recovery code was not delivered; recovery responses report a delivery "
                    + "failure for the next {} s.", otpDegradedSeconds);
            return OtpRequestOutcome.DELIVERY_FAILED;
        }
        LOGGER.info("Password-recovery code delivered for a {} account.", user.getRole());
        return OtpRequestOutcome.SENT;
    }

    /** True while a recent delivery failure means "a code has been sent" must not be claimed. */
    public boolean isOtpDeliveryDegraded() {
        return System.currentTimeMillis() < otpDeliveryDegradedUntil;
    }

    /**
     * Verifies a recovery code and, only on success, mints the single-use reset
     * token that authorises the password change. The code itself is not enough:
     * {@link #resetPassword} still demands the token, so a verification step can
     * never by itself overwrite a password.
     *
     * <p>Every rejection throws the same {@link IllegalArgumentException} text
     * except the spent-failure-budget case, which is reached by unknown
     * identities too (see {@link RecoveryVerificationLimiter}).</p>
     */
    @Transactional
    public String verifyPasswordOtp(String identity, String otp) {
        String value = identity == null ? "" : identity.trim();
        String code = otp == null ? "" : otp.trim();
        if (verifyLimiter != null && verifyLimiter.isLocked(value)) {
            throw new com.publiccomplaint.api.TooManyRequestsException(TOO_MANY_ATTEMPTS_MESSAGE);
        }
        if (!code.matches("\\d{" + OTP_DIGITS + "}")) {
            recordFailure(value);
            throw new IllegalArgumentException("Enter the " + OTP_DIGITS + "-digit code from your email.");
        }
        if (otpChallenges == null) {
            /* Unit-test constructor without code storage: nothing can match. */
            throw new IllegalArgumentException(INVALID_CODE_MESSAGE);
        }
        AccountPrincipal user = lookupAccount(value);
        LocalDateTime now = LocalDateTime.now();
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            throw rejectCode(value);
        }

        PasswordResetOtpEntity challenge = otpChallenges
                .findFirstByAccountIdAndAccountRoleAndConsumedAtIsNullAndExpiresAtAfterOrderByIdDesc(
                        user.getId(), user.getRole(), now)
                .orElse(null);
        if (challenge == null) {
            throw rejectCode(value);
        }

        /* Spend the attempt first: ten parallel guesses must not each read
           attempts = 0 and all get a free try. */
        if (otpChallenges.countAttempt(challenge.getId(), now) == 0) {
            throw rejectCode(value);
        }

        PasswordResetOtpEntity liveChallenge = otpChallenges.findById(challenge.getId())
                .orElseThrow(() -> new IllegalArgumentException(INVALID_CODE_MESSAGE));
        if (liveChallenge.getAttempts() > liveChallenge.getMaxAttempts()) {
            /* Burn it: the code cannot be guessed any further. */
            otpChallenges.consume(liveChallenge.getId(), now);
            LOGGER.info("Password-recovery code attempt limit reached; the code was invalidated.");
            throw new IllegalArgumentException(TOO_MANY_ATTEMPTS_MESSAGE);
        }
        if (!hasher.matches(code, liveChallenge.getOtpHash())) {
            throw rejectCode(value);
        }
        /* Conditional consume: 1 means this caller redeemed the code, 0 means a
           parallel request got there first — which must not hand out a second
           reset token for the same code. */
        if (otpChallenges.consume(liveChallenge.getId(), now) != 1) {
            throw rejectCode(value);
        }
        if (verifyLimiter != null) {
            verifyLimiter.clear(value);
        }
        otpChallenges.deleteByAccountIdAndAccountRole(user.getId(), user.getRole());
        LOGGER.info("Password-recovery code verified for a {} account; a reset token was issued.", user.getRole());
        return issueResetToken(user, RESET_TTL);
    }

    /**
     * Completes recovery: validates the new password, requires a live single-use
     * token, replaces the stored hash, revokes every session of the account and
     * clears both outstanding tokens and recovery codes.
     */
    @Transactional
    public void resetPassword(String token, String newPassword) {
        requireStrongPassword(newPassword);
        PasswordResetTokenEntity reset = resetTokens
                .findByTokenHashAndExpiresAtAfter(hashToken(token == null ? "" : token), LocalDateTime.now())
                .orElseThrow(() -> new IllegalArgumentException("Reset token is invalid or expired. Request a new one."));
        AccountPrincipal user = accounts.findAccountByIdAndRole(reset.getAccountId(), reset.getAccountRole())
                .orElseThrow(() -> new IllegalArgumentException("The account for this reset token no longer exists."));
        String newHash = hasher.hash(newPassword);
        accounts.updatePassword(user, newHash);
        /* Demo accounts carry a startup self-heal that would otherwise see the
           new hash as drift and restore the documented seed literal at the next
           restart. Record the user's choice so self-heal restores THIS password
           instead (staff_portal.demo_password_overrides). */
        if (demoAccounts != null && demoAccounts.isDemoEmail(user.getEmail())) {
            DemoPasswordOverrideEntity override = demoOverrides
                    .findByAccountEmailIgnoreCase(user.getEmail())
                    .orElseGet(DemoPasswordOverrideEntity::new);
            override.setAccountEmail(user.getEmail());
            override.setPasswordHash(newHash);
            demoOverrides.save(override);
        }
        resetTokens.deleteByAccountIdAndAccountRole(user.getId(), user.getRole());
        /* The recovery challenge dies with the password it authorised. */
        if (otpChallenges != null) {
            otpChallenges.deleteByAccountIdAndAccountRole(user.getId(), user.getRole());
        }
        if (verifyLimiter != null) {
            verifyLimiter.clear(user.getEmail());
        }
        sessions.deleteByAccountIdAndAccountRole(user.getId(), user.getRole());
    }

    /** Same password rule as registration: 8+ characters, upper, lower and a digit. */
    private static void requireStrongPassword(String password) {
        boolean longEnough = password != null && password.length() >= 8;
        boolean hasUpper = password != null && password.matches(".*[A-Z].*");
        boolean hasLower = password != null && password.matches(".*[a-z].*");
        boolean hasDigit = password != null && password.matches(".*\\d.*");
        if (!longEnough || !hasUpper || !hasLower || !hasDigit) {
            throw new IllegalArgumentException(
                    "Password must be at least 8 characters and include uppercase, lowercase and a digit.");
        }
    }

    /** How long a delivered code stays valid, for the interface's expiry hint. */
    public long otpTtlSeconds() {
        return otpTtlSeconds;
    }

    /** How many times one code may be tried, for documentation and tests. */
    public int otpMaxAttempts() {
        return otpMaxAttempts;
    }

    /**
     * Mints a single-use reset token for the account, replacing any earlier one.
     * Shared by the fallback flow and by a successful code verification, so both
     * mechanisms hand the password change exactly the same kind of credential.
     */
    private String issueResetToken(AccountPrincipal user, Duration ttl) {
        byte[] raw = new byte[32];
        SECURE_RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        resetTokens.deleteByAccountIdAndAccountRole(user.getId(), user.getRole());
        PasswordResetTokenEntity reset = new PasswordResetTokenEntity();
        reset.setTokenHash(hashToken(token));
        reset.setAccountId(user.getId());
        reset.setAccountRole(user.getRole());
        reset.setExpiresAt(LocalDateTime.now().plus(ttl));
        resetTokens.save(reset);
        return token;
    }

    /** Finds the account behind an email address or a (possibly formatted) mobile number. */
    private Optional<AccountPrincipal> lookup(String value) {
        return value.contains("@")
                ? accounts.findAccountByEmail(value)
                : accounts.findAccountByMobile(value.replaceAll("\\s|-", ""));
    }

    /** {@link #lookup} for callers that treat "missing" as "no answer", not as an error. */
    private AccountPrincipal lookupAccount(String value) {
        if (value.isEmpty()) {
            return null;
        }
        return lookup(value).orElse(null);
    }

    /**
     * Spends one failure in the identity's recovery-verification budget and
     * returns the error to throw. Every rejection uses the same message, so the
     * answer never reveals whether the address has an account.
     */
    private IllegalArgumentException rejectCode(String identity) {
        recordFailure(identity);
        return new IllegalArgumentException(INVALID_CODE_MESSAGE);
    }

    /** Spends one failure in the identity's recovery-verification budget. */
    private void recordFailure(String value) {
        if (verifyLimiter != null) {
            verifyLimiter.recordFailure(value);
        }
    }

    /** An unpredictable, uniformly distributed 6-digit code. */
    private static String newCode() {
        return String.format("%0" + OTP_DIGITS + "d", SECURE_RANDOM.nextInt(1_000_000));
    }

    public static String hashToken(String token) {
        try {
            return Hex.hex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * What happened to a recovery-code request. {@code SENT} and
     * {@code ACCEPTED_SILENTLY} must produce the identical public response — the
     * caller may only act on {@code DELIVERY_FAILED}.
     */
    public enum OtpRequestOutcome {
        /** A code was generated and the transport accepted the message. */
        SENT,
        /** Accepted, but no message was attempted (unknown identity or throttled). */
        ACCEPTED_SILENTLY,
        /** The transport refused the message; no usable code remains. */
        DELIVERY_FAILED
    }

    static final class Hex {
        static String hex(byte[] b) {
            StringBuilder s = new StringBuilder();
            for (byte x : b) {
                s.append(String.format("%02x", x));
            }
            return s.toString();
        }
    }
}
