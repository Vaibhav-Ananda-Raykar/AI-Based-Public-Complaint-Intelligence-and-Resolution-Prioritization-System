package com.publiccomplaint.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Minimal abuse protection for the password-reset endpoint: one request per
 * identity per {@code app.reset.min-interval-seconds} window (default 60 s).
 *
 * <p>The project deliberately avoids adding a cache or rate-limit dependency
 * (docs/07 rule 16), and the single-instance academic deployment does not need
 * distributed limits. The map is bounded — when it grows past a small cap the
 * oldest entries are dropped, so a flood of distinct identities cannot exhaust
 * memory.</p>
 *
 * <p>The throttle is silent: a throttled request takes the same generic
 * response as a successful one so it never reveals whether an account exists.</p>
 */
@Component
public class ResetRequestThrottle {

    private static final int MAX_ENTRIES = 5000;

    private final Map<String, Instant> lastRequest = new ConcurrentHashMap<>();
    private final AtomicLong lastSweep = new AtomicLong(0);
    private final Duration minInterval;

    public ResetRequestThrottle(
            @org.springframework.beans.factory.annotation.Value("${app.reset.min-interval-seconds:60}") long minIntervalSeconds) {
        this.minInterval = Duration.ofSeconds(Math.max(0, minIntervalSeconds));
    }

    /**
     * Records a request for {@code key} and reports whether it may proceed.
     * Returns {@code false} while {@code key} is still inside its window.
     */
    public boolean allow(String key) {
        if (key == null || key.isBlank() || minInterval.isZero()) {
            return true;
        }
        Instant now = Instant.now();
        String normalized = key.trim().toLowerCase();
        Instant previous = lastRequest.get(normalized);
        if (previous != null && Duration.between(previous, now).compareTo(minInterval) < 0) {
            return false;
        }
        lastRequest.put(normalized, now);
        sweepIfNeeded(now);
        return true;
    }

    /** Drops expired entries once the map passes the cap, keeping it bounded. */
    private void sweepIfNeeded(Instant now) {
        if (lastRequest.size() <= MAX_ENTRIES) {
            return;
        }
        long stamp = now.toEpochMilli();
        if (lastSweep.getAndSet(stamp) == stamp) {
            return;
        }
        Instant cutoff = now.minus(minInterval);
        lastRequest.entrySet().removeIf(entry -> entry.getValue().isBefore(cutoff));
    }
}
