package com.publiccomplaint.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Bounds how often ONE identity may fail recovery-code verification.
 *
 * <p>The per-code attempt counter in {@code password_reset_otps} already stops a
 * single code from being guessed indefinitely, but on its own it also answers a
 * question the endpoint must not answer: "does this address have an account?".
 * A real account would eventually reply "too many incorrect codes" while an
 * unknown address kept replying "invalid or expired code". Counting failures
 * per identity — for known and unknown addresses alike — makes both cases
 * converge on the same answer, so the message stays uniform.</p>
 *
 * <p>Like {@link ResetRequestThrottle} this is deliberately in-process and
 * dependency-free (docs/07 rule 16), with a bounded map so a flood of distinct
 * identities cannot exhaust memory. It carries counters only: no email address
 * is stored, and the keys are hashed before they are used.</p>
 */
@Component
public class RecoveryVerificationLimiter {

    private static final int MAX_ENTRIES = 5000;

    /** When the map passes this size, expired windows are dropped. */
    private final Map<String, Window> failures = new ConcurrentHashMap<>();
    private final Duration window;
    private final int maxFailures;

    public RecoveryVerificationLimiter(
            @Value("${app.reset.otp.verify-max-failures:10}") int maxFailures,
            @Value("${app.reset.otp.verify-window-seconds:300}") long windowSeconds) {
        this.maxFailures = Math.max(1, maxFailures);
        this.window = Duration.ofSeconds(Math.max(1, windowSeconds));
    }

    /** True while this identity has spent its whole failure budget. */
    public boolean isLocked(String identity) {
        Window current = failures.get(key(identity));
        return current != null && current.count >= maxFailures && !current.expired();
    }

    /** Spends one failure for this identity. */
    public void recordFailure(String identity) {
        String key = key(identity);
        Instant now = Instant.now();
        failures.compute(key, (k, current) ->
                current == null || current.expiredAt(now) ? new Window(now, 1) : new Window(current.start, current.count + 1));
        if (failures.size() > MAX_ENTRIES) {
            failures.entrySet().removeIf(entry -> entry.getValue().expiredAt(now));
        }
    }

    /** Forgets this identity's failures — called after a successful verification. */
    public void clear(String identity) {
        failures.remove(key(identity));
    }

    /** Hashes the identity so the map never holds a raw email address. */
    private static String key(String identity) {
        return AuthService.hashToken(identity == null ? "" : identity.trim().toLowerCase());
    }

    /** Failure count for one identity since {@code start}. */
    private final class Window {
        private final Instant start;
        private final int count;

        Window(Instant start, int count) {
            this.start = start;
            this.count = count;
        }

        boolean expired() {
            return expiredAt(Instant.now());
        }

        boolean expiredAt(Instant now) {
            return Duration.between(start, now).compareTo(window) >= 0;
        }
    }
}
