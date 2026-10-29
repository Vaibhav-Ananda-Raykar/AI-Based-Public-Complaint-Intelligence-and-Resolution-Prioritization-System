package com.publiccomplaint.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Two cheap guards that keep one caller from costing everyone else service:
 * an upper bound on request bodies, and a per-caller limit on submissions.
 *
 * <p>Both are deliberately outside the controllers. A body limit enforced after
 * the JSON has been parsed is not a limit on the memory the server used to parse
 * it, and a rate limit checked in the service still lets the request occupy a
 * worker thread, a connection and (on submission) a database transaction.</p>
 *
 * <p>Two paths carry a per-caller minute budget: complaint submission and the
 * password-recovery endpoints. Recovery is limited here, before any controller
 * runs, because both recovery calls are account-security operations — one sends
 * mail to an address, the other spends a code's attempt budget — and neither
 * should be cheap to call in a loop.</p>
 *
 * <p>The limiter is per instance and in memory on purpose: it is an abuse guard
 * for a single-service deployment, not a distributed quota, and it holds only a
 * counter per caller — no complaint content, no credentials. If this service is
 * ever run as several instances, a shared limiter is the point to reconsider,
 * and that becomes a documented bottleneck rather than a hidden assumption.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestGuardFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestGuardFilter.class);

    /** Path whose rate limit is enforced (complaint submission). */
    private static final String SUBMISSION_PATH = "/api/complaints";

    /**
     * Password-recovery paths that carry the recovery budget: asking for a code,
     * verifying one, and exchanging a reset token for a new password. The third
     * is included on purpose — without a per-caller budget an attacker who
     * exhausts a code's attempt budget could simply hammer the token endpoint
     * instead, bypassing the very control the first two paths enforce. All three
     * are limited per caller before any controller runs.
     */
    private static final java.util.Set<String> RECOVERY_PATHS = java.util.Set.of(
            "/api/auth/password/forgot", "/api/auth/password/otp/verify",
            "/api/auth/password/reset");

    private final int maxBodyBytes;
    private final int submissionsPerMinute;
    private final int recoveryPerMinute;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RequestGuardFilter(@Value("${app.http.max-body-bytes:16384}") int maxBodyBytes,
                              @Value("${app.rate-limit.submissions-per-minute:12}") int submissionsPerMinute,
                              @Value("${app.rate-limit.recovery-per-minute:10}") int recoveryPerMinute) {
        this.maxBodyBytes = Math.max(1024, maxBodyBytes);
        this.submissionsPerMinute = Math.max(1, submissionsPerMinute);
        this.recoveryPerMinute = Math.max(1, recoveryPerMinute);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        long declared = request.getContentLengthLong();
        if (declared > maxBodyBytes) {
            log.warn("Rejected {} {}: declared body of {} bytes exceeds the {} byte limit.",
                    request.getMethod(), request.getRequestURI(), declared, maxBodyBytes);
            writeError(response, HttpStatus.PAYLOAD_TOO_LARGE,
                    "The request body is larger than this endpoint accepts.");
            return;
        }
        int minuteLimit = minuteLimitFor(request);
        if (minuteLimit > 0 && !allow(callerKey(request), minuteLimit)) {
            log.warn("Rate-limited {} from {} ({} per minute allowed).",
                    request.getRequestURI(), callerKey(request), minuteLimit);
            writeError(response, HttpStatus.TOO_MANY_REQUESTS,
                    SUBMISSION_PATH.equals(request.getRequestURI())
                            ? "Too many complaints submitted in a short time. Please wait a moment and try again."
                            : "Too many password-recovery attempts. Please wait a minute and try again.");
            return;
        }
        try {
            chain.doFilter(request.getContentLengthLong() > 0 ? request : bounded(request), response);
        } catch (BodyTooLargeException e) {
            if (!response.isCommitted()) {
                response.reset();
                writeError(response, HttpStatus.PAYLOAD_TOO_LARGE,
                        "The request body is larger than this endpoint accepts.");
            }
        }
    }

    /**
     * The per-caller minute budget for this request, or {@code -1} when the path
     * carries none. Keyed by exact path, so an unknown path can never inherit a
     * limit meant for another endpoint.
     */
    private int minuteLimitFor(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return -1;
        }
        String path = request.getRequestURI();
        if (SUBMISSION_PATH.equals(path)) {
            return submissionsPerMinute;
        }
        return RECOVERY_PATHS.contains(path) ? recoveryPerMinute : -1;
    }

    /**
     * Identifies the caller without a database round trip: the bearer token
     * (hashed) when present, otherwise the peer address. Two citizens behind one
     * office network are therefore still counted separately once they sign in.
     */
    private static String callerKey(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && !authorization.isBlank()) {
            return "token:" + Integer.toHexString(authorization.hashCode());
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        String address = forwarded != null && !forwarded.isBlank()
                ? forwarded.split(",")[0].trim()
                : request.getRemoteAddr();
        return "ip:" + address;
    }

    private boolean allow(String key, int limit) {
        long minute = System.currentTimeMillis() / 60_000L;
        Window window = windows.compute(key, (k, current) ->
                current == null || current.minute != minute ? new Window(minute, 1) : new Window(minute, current.count + 1));
        if (windows.size() > 10_000) {
            /* Keep the map bounded: a counter per caller, only while active. */
            windows.entrySet().removeIf(e -> e.getValue().minute() != minute);
        }
        return window.count <= limit;
    }

    /** Enforces the limit while the body is being read, for chunked requests. */
    private HttpServletRequest bounded(HttpServletRequest request) {
        return new HttpServletRequestWrapper(request) {
            @Override
            public ServletInputStream getInputStream() throws IOException {
                return new BoundedInputStream(super.getInputStream(), maxBodyBytes);
            }
        };
    }

    private static void writeError(HttpServletResponse response, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"success\":false,\"message\":"
                + jsonString(message)
                + ",\"status\":" + status.value()
                + ",\"error\":" + jsonString(status.getReasonPhrase())
                + ",\"timestamp\":" + jsonString(java.time.Instant.now().toString()) + "}");
    }

    private static String jsonString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Signals that a request without a declared length exceeded the body limit. */
    static final class BodyTooLargeException extends IOException {
        BodyTooLargeException() {
            super("Request body exceeded the configured maximum.");
        }
    }

    /** One caller's counter for the current minute. */
    private record Window(long minute, int count) {
    }

    /** Servlet input stream wrapper that stops reading past a byte budget. */
    private static final class BoundedInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final long limit;
        private long read;

        BoundedInputStream(ServletInputStream delegate, long limit) {
            this.delegate = delegate;
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value >= 0) {
                count(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int readNow = delegate.read(buffer, offset, length);
            if (readNow > 0) {
                count(readNow);
            }
            return readNow;
        }

        private void count(int bytes) throws BodyTooLargeException {
            read += bytes;
            if (read > limit) {
                throw new BodyTooLargeException();
            }
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            delegate.setReadListener(listener);
        }
    }
}
