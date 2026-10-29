package com.publiccomplaint.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Password-recovery tests that do not need a mail server: the abuse throttle,
 * the unconfigured-transport fallback, and the wiring that hands the one-time
 * token to the notifier instead of a log line.
 */
@ExtendWith(MockitoExtension.class)
class PasswordResetDeliveryTests {

    /* ---------------- throttle ---------------- */

    @Test
    void aSecondRequestWithinTheWindowIsThrottled() {
        ResetRequestThrottle throttle = new ResetRequestThrottle(60);

        assertThat(throttle.allow("Citizen@Example.com")).isTrue();
        assertThat(throttle.allow("citizen@example.com")).isFalse();
        assertThat(throttle.allow("someone.else@example.com")).isTrue();
    }

    @Test
    void aZeroIntervalDisablesThrottling() {
        ResetRequestThrottle throttle = new ResetRequestThrottle(0);

        assertThat(throttle.allow("citizen@example.com")).isTrue();
        assertThat(throttle.allow("citizen@example.com")).isTrue();
    }

    @Test
    void aBlankIdentityIsNeverThrottledOnItsOwn() {
        ResetRequestThrottle throttle = new ResetRequestThrottle(60);

        assertThat(throttle.allow(null)).isTrue();
        assertThat(throttle.allow("  ")).isTrue();
    }

    /* ---------------- transport configuration ---------------- */

    @Test
    void anUnconfiguredSmtpTransportReportsSoAndSendingIsASafeNoOp() {
        SmtpPasswordResetNotifier notifier =
                new SmtpPasswordResetNotifier("http://localhost:50062", "no-reply@localhost");

        boolean hostConfigured = System.getenv("APP_SMTP_HOST") != null
                && !System.getenv("APP_SMTP_HOST").isBlank();
        assertThat(notifier.isConfigured()).isEqualTo(hostConfigured);

        /* Must never throw into the caller, configured or not — and must never
           need the token to be valid to stay safe. */
        notifier.sendResetToken("nobody@example.com", "one-time-token");
        notifier.sendResetToken(null, null);
    }

    /* ---------------- AuthService wiring ---------------- */

    @Mock AccountService accounts;
    @Mock AuthSessionRepository sessions;
    @Mock PasswordResetTokenRepository resetTokens;
    @Mock DemoPasswordOverrideRepository overrides;
    @Mock PasswordResetNotifier notifier;
    @Mock ResetRequestThrottle throttle;

    private AuthService auth;
    private PasswordHasher hasher;

    @BeforeEach
    void setUp() {
        hasher = new PasswordHasher();
        auth = new AuthService(accounts, sessions, resetTokens, hasher,
                new DemoAccountInitializer(null) {
                    @Override public void ensureVerified() { /* no database in unit tests */ }
                },
                overrides, notifier, throttle, null, null);
    }

    @Test
    void theTokenIsHandedToTheNotifierAndTheRawValueIsReturnedForLocalUse() {
        UserEntity user = activeCitizen();
        when(throttle.allow(anyString())).thenReturn(true);
        when(accounts.findAccountByEmail("citizen@example.com")).thenReturn(Optional.of(user));

        String token = auth.requestPasswordReset("citizen@example.com");

        assertThat(token).isNotBlank();
        verify(notifier).sendResetToken("citizen@example.com", token);
        /* Only the hash is persisted; the raw token never reaches the database. */
        ArgumentCaptor<PasswordResetTokenEntity> stored =
                ArgumentCaptor.forClass(PasswordResetTokenEntity.class);
        verify(resetTokens).save(stored.capture());
        assertThat(stored.getValue().getTokenHash()).isEqualTo(AuthService.hashToken(token));
    }

    @Test
    void aThrottledRequestIssuesNoTokenAndSendsNoEmail() {
        when(throttle.allow(anyString())).thenReturn(false);

        assertThat(auth.requestPasswordReset("citizen@example.com")).isNull();

        verify(notifier, never()).sendResetToken(any(), any());
        verify(resetTokens, never()).save(any());
    }

    @Test
    void aDeliveryFailureStillReturnsAValidToken() {
        UserEntity user = activeCitizen();
        when(throttle.allow(anyString())).thenReturn(true);
        when(accounts.findAccountByEmail("citizen@example.com")).thenReturn(Optional.of(user));
        org.mockito.Mockito.doThrow(new RuntimeException("smtp down"))
                .when(notifier).sendResetToken(eq("citizen@example.com"), anyString());

        assertThat(auth.requestPasswordReset("citizen@example.com")).isNotBlank();
    }

    @Test
    void anUnknownIdentityIssuesNoToken() {
        when(throttle.allow(anyString())).thenReturn(true);
        when(accounts.findAccountByEmail("missing@example.com")).thenReturn(Optional.empty());

        assertThat(auth.requestPasswordReset("missing@example.com")).isNull();
        verify(notifier, never()).sendResetToken(any(), any());
    }

    private static UserEntity activeCitizen() {
        UserEntity user = new UserEntity();
        user.setId(3L);
        user.setFullName("Test Citizen");
        user.setEmail("citizen@example.com");
        user.setRole("CITIZEN");
        user.setStatus("ACTIVE");
        user.setPasswordHash("old-hash");
        return user;
    }
}
