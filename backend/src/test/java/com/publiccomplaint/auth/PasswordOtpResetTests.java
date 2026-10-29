package com.publiccomplaint.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.publiccomplaint.api.TooManyRequestsException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * Password recovery by email one-time code: generation, storage, verification,
 * single use, expiry, attempt ceilings, delivery failure and the
 * account-enumeration guarantees.
 *
 * <p>The code table is emulated in memory with the same conditional semantics as
 * the SQL it stands in for ("increment the attempt only while the row is live",
 * "consume only while it is live") and the mail transport is a recording
 * implementation rather than a mock. Single use, the attempt ceiling and the
 * delivery-failure path are therefore exercised as behaviour — the test reads
 * the code a real transport would have received — instead of as mock call
 * counts.</p>
 */
/* Lenient stubbing on purpose: the emulated code table installs a complete
   in-memory implementation of the repository, and any single scenario touches
   only part of it. The strict "every stub must be used" rule would fail a test
   for the operations it legitimately did not need. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PasswordOtpResetTests {

    private static final String IDENTITY = "citizen@example.com";
    private static final long CITIZEN_ID = 3L;

    @Mock AccountService accounts;
    @Mock AuthSessionRepository sessions;
    @Mock PasswordResetTokenRepository resetTokens;
    @Mock DemoPasswordOverrideRepository overrides;
    @Mock PasswordResetOtpRepository otpChallenges;

    private PasswordHasher hasher;
    private RecordingNotifier notifier;
    private OtpTable table;
    private UserEntity user;

    @BeforeEach
    void setUp() {
        hasher = new PasswordHasher();
        notifier = new RecordingNotifier();
        table = new OtpTable();
        table.install(otpChallenges);
        user = activeCitizen();
    }

    /** The service with the real limiter and no request throttling. */
    private AuthService service(RecoveryVerificationLimiter limiter, ResetRequestThrottle throttle) {
        return new AuthService(accounts, sessions, resetTokens, hasher,
                new DemoAccountInitializer(null) {
                    @Override public void ensureVerified() { /* unit test: no database */ }
                },
                overrides, notifier, throttle, otpChallenges, limiter);
    }

    private AuthService service() {
        return service(new RecoveryVerificationLimiter(10, 300), new ResetRequestThrottle(0));
    }

    /* ------------------------------------------------------------------ *
     *  Generation, storage and delivery                                   *
     * ------------------------------------------------------------------ */

    @Test
    void aSixDigitCodeIsEmailedAndOnlyItsHashIsStored() {
        when(accounts.findAccountByEmail(IDENTITY)).thenReturn(Optional.of(user));

        assertThat(service().requestPasswordOtp(IDENTITY))
                .isEqualTo(AuthService.OtpRequestOutcome.SENT);

        String code = notifier.lastCode();
        assertThat(code).matches("\\d{6}");
        PasswordResetOtpEntity stored = table.only();
        assertThat(stored.getOtpHash()).isNotEqualTo(code).contains("$");
        assertThat(hasher.matches(code, stored.getOtpHash())).isTrue();
        assertThat(stored.getAccountId()).isEqualTo(CITIZEN_ID);
        assertThat(stored.getAccountRole()).isEqualTo("CITIZEN");
        assertThat(stored.getMaxAttempts()).isEqualTo(5);
        /* Short, configurable window: five minutes, not hours. */
        assertThat(stored.getExpiresAt())
                .isAfter(LocalDateTime.now())
                .isBefore(LocalDateTime.now().plusSeconds(301));
    }

    @Test
    void codesAreRandomNotSequentialOrRepeated() {
        when(accounts.findAccountByEmail(IDENTITY)).thenReturn(Optional.of(user));
        AuthService auth = service();

        List<String> codes = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            auth.requestPasswordOtp(IDENTITY);
            codes.add(notifier.lastCode());
        }

        assertThat(codes).doesNotHaveDuplicates();
        assertThat(codes).allMatch(code -> code.matches("\\d{6}"));
    }

    @Test
    void anUnconfiguredTransportIsReportedAndLeavesNoUsableCode() {
        when(accounts.findAccountByEmail(IDENTITY)).thenReturn(Optional.of(user));
        notifier.configured = false;

        AuthService auth = service();

        assertThat(auth.requestPasswordOtp(IDENTITY))
                .isEqualTo(AuthService.OtpRequestOutcome.DELIVERY_FAILED);
        /* A code nobody can read must not stay live. */
        assertThat(table.size()).isZero();
        assertThat(auth.isOtpDeliveryDegraded()).isTrue();
    }

    @Test
    void aTransportFailureIsReportedWithoutClaimingTheCodeWasSent() {
        when(accounts.findAccountByEmail(IDENTITY)).thenReturn(Optional.of(user));
        notifier.failure = new RuntimeException("550 mailbox unavailable");

        AuthService auth = service();

        assertThat(auth.requestPasswordOtp(IDENTITY))
                .isEqualTo(AuthService.OtpRequestOutcome.DELIVERY_FAILED);
        assertThat(table.size()).isZero();
        assertThat(auth.isOtpDeliveryDegraded()).isTrue();
    }

    /* ------------------------------------------------------------------ *
     *  Verification                                                       *
     * ------------------------------------------------------------------ */

    @Test
    void theCorrectCodeMintsASingleUseResetTicket() {
        givenLiveCode("123456", LocalDateTime.now().plusMinutes(5), 5);

        String ticket = service().verifyPasswordOtp(IDENTITY, "123456");

        assertThat(ticket).isNotBlank().hasSizeGreaterThan(32);
        ArgumentCaptor<PasswordResetTokenEntity> stored =
                ArgumentCaptor.forClass(PasswordResetTokenEntity.class);
        verify(resetTokens).save(stored.capture());
        assertThat(stored.getValue().getTokenHash()).isEqualTo(AuthService.hashToken(ticket));
        assertThat(stored.getValue().getAccountId()).isEqualTo(CITIZEN_ID);
        assertThat(stored.getValue().getExpiresAt()).isAfter(LocalDateTime.now());
        /* The code is cleared by the verification that used it: nothing is left
           for a second attempt to guess. */
        assertThat(table.size()).isZero();
    }

    @Test
    void aWrongCodeIsRejectedWithTheGenericMessageAndCountsAsAnAttempt() {
        givenLiveCode("123456", LocalDateTime.now().plusMinutes(5), 5);

        assertThatThrownBy(() -> service().verifyPasswordOtp(IDENTITY, "999999"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not valid or has expired");

        assertThat(table.only().getAttempts()).isEqualTo(1);
        assertThat(table.only().getConsumedAt()).isNull();
        verify(resetTokens, never()).save(any());
    }

    @Test
    void anExpiredCodeIsRejected() {
        givenLiveCode("123456", LocalDateTime.now().minusSeconds(1), 5);

        assertThatThrownBy(() -> service().verifyPasswordOtp(IDENTITY, "123456"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not valid or has expired");
        verify(resetTokens, never()).save(any());
    }

    @Test
    void aCodeCannotBeRedeemedTwice() {
        givenLiveCode("123456", LocalDateTime.now().plusMinutes(5), 5);
        AuthService auth = service();

        assertThat(auth.verifyPasswordOtp(IDENTITY, "123456")).isNotBlank();

        assertThatThrownBy(() -> auth.verifyPasswordOtp(IDENTITY, "123456"))
                .isInstanceOf(IllegalArgumentException.class);
        /* Exactly one reset ticket for one code. */
        verify(resetTokens, times(1)).save(any());
    }

    @Test
    void aNewRequestInvalidatesThePreviousCode() {
        givenLiveCode("111111", LocalDateTime.now().plusMinutes(5), 5);
        when(accounts.findAccountByEmail(IDENTITY)).thenReturn(Optional.of(user));
        AuthService auth = service();

        auth.requestPasswordOtp(IDENTITY);

        assertThat(table.size()).isEqualTo(1);
        assertThatThrownBy(() -> auth.verifyPasswordOtp(IDENTITY, "111111"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(auth.verifyPasswordOtp(IDENTITY, notifier.lastCode())).isNotBlank();
    }

    @Test
    void theAttemptCeilingInvalidatesTheCodeInsteadOfLeavingItGuessable() {
        givenLiveCode("123456", LocalDateTime.now().plusMinutes(5), 3);
        AuthService auth = service();

        for (int attempt = 0; attempt < 3; attempt++) {
            assertThatThrownBy(() -> auth.verifyPasswordOtp(IDENTITY, "000000"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("not valid or has expired");
        }
        /* The ceiling is reached: even the right code is refused, and the code
           is burned rather than left open for more guesses. */
        assertThatThrownBy(() -> auth.verifyPasswordOtp(IDENTITY, "123456"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Too many incorrect codes");
        assertThat(table.only().getConsumedAt()).isNotNull();
        verify(resetTokens, never()).save(any());
    }

    @Test
    void aSuccessfulVerificationClearsTheIdentityFailureBudget() {
        givenLiveCode("123456", LocalDateTime.now().plusMinutes(5), 5);
        RecoveryVerificationLimiter limiter = new RecoveryVerificationLimiter(2, 300);
        AuthService auth = service(limiter, new ResetRequestThrottle(0));

        assertThatThrownBy(() -> auth.verifyPasswordOtp(IDENTITY, "000000"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(auth.verifyPasswordOtp(IDENTITY, "123456")).isNotBlank();

        assertThat(limiter.isLocked(IDENTITY)).isFalse();
    }

    @Test
    void exhaustingTheIdentityFailureBudgetBlocksFurtherGuessing() {
        givenLiveCode("123456", LocalDateTime.now().plusMinutes(5), 5);
        AuthService auth = service(new RecoveryVerificationLimiter(2, 300), new ResetRequestThrottle(0));

        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> auth.verifyPasswordOtp(IDENTITY, "000000"))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        assertThatThrownBy(() -> auth.verifyPasswordOtp(IDENTITY, "123456"))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("Too many incorrect codes");
    }

    @Test
    void anUnknownAddressIsAnsweredLikeARealOne() {
        when(accounts.findAccountByEmail("nobody@example.com")).thenReturn(Optional.empty());
        AuthService auth = service();

        /* No code is generated and no mail is attempted... */
        assertThat(auth.requestPasswordOtp("nobody@example.com"))
                .isEqualTo(AuthService.OtpRequestOutcome.ACCEPTED_SILENTLY);
        assertThat(table.size()).isZero();
        assertThat(notifier.deliveries()).isZero();

        /* ...and a code submitted for it gets the very same rejection a wrong
           code for a real account gets, so the endpoint stays non-enumerating. */
        assertThatThrownBy(() -> auth.verifyPasswordOtp("nobody@example.com", "123456"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not valid or has expired");
    }

    @Test
    void simultaneousVerificationRedeemsTheCodeExactlyOnce() throws Exception {
        givenLiveCode("123456", LocalDateTime.now().plusMinutes(5), 5);
        AuthService auth = service();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger tickets = new AtomicInteger();
        AtomicInteger rejections = new AtomicInteger();

        try {
            List<Future<?>> running = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                running.add(pool.submit(() -> {
                    try {
                        start.await();
                        auth.verifyPasswordOtp(IDENTITY, "123456");
                        tickets.incrementAndGet();
                    } catch (IllegalArgumentException e) {
                        rejections.incrementAndGet();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            start.countDown();
            for (Future<?> f : running) {
                f.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(tickets.get()).as("exactly one verification may win").isEqualTo(1);
        assertThat(rejections.get()).as("the loser is rejected").isEqualTo(1);
        /* Redeemed once means gone: no live code survives the race. */
        assertThat(table.size()).isZero();
        verify(resetTokens, times(1)).save(any());
    }

    /* ------------------------------------------------------------------ *
     *  Completing the recovery                                            *
     * ------------------------------------------------------------------ */

    @Test
    void aSuccessfulResetReplacesThePasswordAndRevokesOldSessions() {
        user.setPasswordHash(hasher.hash("OldPass123"));
        givenLiveTicket("ticket-1");

        service().resetPassword("ticket-1", "NewPass123");

        ArgumentCaptor<String> newHash = ArgumentCaptor.forClass(String.class);
        verify(accounts).updatePassword(eq(user), newHash.capture());
        assertThat(hasher.matches("NewPass123", newHash.getValue())).isTrue();
        assertThat(hasher.matches("OldPass123", newHash.getValue())).isFalse();
        /* Any session opened with the old password is gone. */
        verify(sessions).deleteByAccountIdAndAccountRole(CITIZEN_ID, "CITIZEN");
        /* The ticket and any surviving code are cleared. */
        verify(resetTokens).deleteByAccountIdAndAccountRole(CITIZEN_ID, "CITIZEN");
        verify(otpChallenges).deleteByAccountIdAndAccountRole(CITIZEN_ID, "CITIZEN");
    }

    @Test
    void aCodeCannotBeUsedAsAResetToken() {
        when(resetTokens.findByTokenHashAndExpiresAtAfter(anyString(), any(LocalDateTime.class)))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().resetPassword("123456", "NewPass123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid or expired");
        verify(accounts, never()).updatePassword(any(), any());
    }

    @Test
    void aWeakNewPasswordIsRefusedBeforeAnyLookup() {
        assertThatThrownBy(() -> service().resetPassword("ticket-1", "short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 8 characters");
        verify(resetTokens, never()).findByTokenHashAndExpiresAtAfter(anyString(), any(LocalDateTime.class));
        verify(accounts, never()).updatePassword(any(), any());
    }

    @Test
    void aDatabaseFailureWhileChangingThePasswordSurfacesAsADataAccessFailure() {
        when(resetTokens.findByTokenHashAndExpiresAtAfter(anyString(), any(LocalDateTime.class)))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("connection refused"));

        assertThatThrownBy(() -> service().resetPassword("ticket-1", "NewPass123"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        /* Nothing was written: the caller may safely retry. */
        verify(accounts, never()).updatePassword(any(), any());
    }

    @Test
    void repeatedRequestsAreThrottledWithoutSendingMoreMail() {
        when(accounts.findAccountByEmail(IDENTITY)).thenReturn(Optional.of(user));
        AuthService auth = service(new RecoveryVerificationLimiter(10, 300), new ResetRequestThrottle(60));

        assertThat(auth.requestPasswordOtp(IDENTITY)).isEqualTo(AuthService.OtpRequestOutcome.SENT);
        assertThat(auth.requestPasswordOtp(IDENTITY))
                .isEqualTo(AuthService.OtpRequestOutcome.ACCEPTED_SILENTLY);
        assertThat(notifier.deliveries()).isEqualTo(1);
    }

    /* ------------------------------------------------------------------ *
     *  Fixtures                                                           *
     * ------------------------------------------------------------------ */

    private UserEntity activeCitizen() {
        UserEntity u = new UserEntity();
        u.setId(CITIZEN_ID);
        u.setFullName("Test Citizen");
        u.setEmail(IDENTITY);
        u.setRole("CITIZEN");
        u.setStatus("ACTIVE");
        u.setPasswordHash("old-hash");
        return u;
    }

    /** Puts one live code for the test account into the emulated table. */
    private PasswordResetOtpEntity givenLiveCode(String code, LocalDateTime expiresAt, int maxAttempts) {
        PasswordResetOtpEntity e = new PasswordResetOtpEntity();
        e.setAccountId(CITIZEN_ID);
        e.setAccountRole("CITIZEN");
        e.setOtpHash(hasher.hash(code));
        e.setAttempts(0);
        e.setMaxAttempts(maxAttempts);
        e.setExpiresAt(expiresAt);
        table.add(e);
        when(accounts.findAccountByEmail(IDENTITY)).thenReturn(Optional.of(user));
        return e;
    }

    /** Puts one live reset ticket for the test account into the mocked store. */
    private void givenLiveTicket(String token) {
        PasswordResetTokenEntity ticket = new PasswordResetTokenEntity();
        ticket.setTokenHash(AuthService.hashToken(token));
        ticket.setAccountId(CITIZEN_ID);
        ticket.setAccountRole("CITIZEN");
        ticket.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        when(resetTokens.findByTokenHashAndExpiresAtAfter(eq(AuthService.hashToken(token)), any(LocalDateTime.class)))
                .thenReturn(Optional.of(ticket));
        when(accounts.findAccountByIdAndRole(CITIZEN_ID, "CITIZEN")).thenReturn(Optional.of(user));
    }

    /**
     * A mail transport that records what a real server would have received, so a
     * test can read the code that was actually emailed.
     */
    private static final class RecordingNotifier implements PasswordResetNotifier {
        private final List<String> mails = new ArrayList<>();
        private boolean configured = true;
        private RuntimeException failure;

        @Override public boolean isConfigured() { return configured; }

        @Override public boolean sendResetToken(String email, String resetToken) {
            if (!configured) {
                return false;
            }
            mails.add("token");
            return true;
        }

        @Override public boolean sendResetOtp(String email, String otp) {
            if (failure != null) {
                throw failure;
            }
            if (!configured) {
                return false;
            }
            mails.add(otp);
            return true;
        }

        String lastCode() {
            return mails.isEmpty() ? null : mails.get(mails.size() - 1);
        }

        int deliveries() {
            return mails.size();
        }
    }

    /**
     * Emulates {@code staff_portal.password_reset_otps} on top of the mocked
     * repository: every stored row gets an id (as the database would assign),
     * the attempt counter only moves on a live row, and consumption is
     * conditional — the same guarantees the SQL gives, which is what makes the
     * single-use and attempt-ceiling assertions meaningful rather than
     * mock-count trivia.
     */
    private static final class OtpTable {

        private final List<PasswordResetOtpEntity> rows = new ArrayList<>();
        private long nextId = 1;

        void install(PasswordResetOtpRepository repo) {
            org.mockito.Mockito.when(repo.save(any(PasswordResetOtpEntity.class))).thenAnswer(inv -> {
                PasswordResetOtpEntity e = inv.getArgument(0);
                synchronized (this) {
                    return store(e);
                }
            });
            org.mockito.Mockito.when(repo.findById(anyLong())).thenAnswer(inv -> {
                Long id = inv.getArgument(0);
                synchronized (this) {
                    return rows.stream().filter(e -> id.equals(e.getId())).findFirst();
                }
            });
            org.mockito.Mockito.when(repo
                    .findFirstByAccountIdAndAccountRoleAndConsumedAtIsNullAndExpiresAtAfterOrderByIdDesc(
                            anyLong(), anyString(), any(LocalDateTime.class)))
                    .thenAnswer(inv -> {
                        Long account = inv.getArgument(0);
                        String role = inv.getArgument(1);
                        LocalDateTime now = inv.getArgument(2);
                        synchronized (this) {
                            return rows.stream()
                                    .filter(e -> account.equals(e.getAccountId())
                                            && role.equals(e.getAccountRole())
                                            && e.getConsumedAt() == null
                                            && e.getExpiresAt().isAfter(now))
                                    .max(Comparator.comparingLong(PasswordResetOtpEntity::getId));
                        }
                    });
            org.mockito.Mockito.when(repo.countAttempt(anyLong(), any(LocalDateTime.class))).thenAnswer(inv -> {
                Long id = inv.getArgument(0);
                LocalDateTime now = inv.getArgument(1);
                synchronized (this) {
                    PasswordResetOtpEntity live = live(id, now);
                    if (live == null) {
                        return 0;
                    }
                    live.setAttempts(live.getAttempts() + 1);
                    return 1;
                }
            });
            org.mockito.Mockito.when(repo.consume(anyLong(), any(LocalDateTime.class))).thenAnswer(inv -> {
                Long id = inv.getArgument(0);
                LocalDateTime now = inv.getArgument(1);
                synchronized (this) {
                    PasswordResetOtpEntity live = live(id, now);
                    if (live == null) {
                        return 0;
                    }
                    live.setConsumedAt(now);
                    return 1;
                }
            });
            org.mockito.Mockito.doAnswer(inv -> {
                Long account = inv.getArgument(0);
                String role = inv.getArgument(1);
                synchronized (this) {
                    rows.removeIf(e -> account.equals(e.getAccountId()) && role.equals(e.getAccountRole()));
                }
                return null;
            }).when(repo).deleteByAccountIdAndAccountRole(anyLong(), anyString());
        }

        /** Stores the row and stamps the id the database would have assigned. */
        private PasswordResetOtpEntity store(PasswordResetOtpEntity entity) {
            long id = nextId++;
            org.springframework.test.util.ReflectionTestUtils.setField(entity, "id", id);
            rows.add(entity);
            return entity;
        }

        /** The row with this id, only while it is still live. Callers hold the lock. */
        private PasswordResetOtpEntity live(Long id, LocalDateTime now) {
            return rows.stream()
                    .filter(e -> id.equals(e.getId()) && e.getConsumedAt() == null && e.getExpiresAt().isAfter(now))
                    .findFirst()
                    .orElse(null);
        }

        synchronized void add(PasswordResetOtpEntity entity) {
            store(entity);
        }

        synchronized PasswordResetOtpEntity only() {
            return rows.isEmpty() ? null : rows.get(0);
        }

        synchronized int size() {
            return rows.size();
        }
    }
}
