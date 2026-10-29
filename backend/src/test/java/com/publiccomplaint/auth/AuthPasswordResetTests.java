package com.publiccomplaint.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuthPasswordResetTests {
    @Mock AccountService accounts;
    @Mock AuthSessionRepository sessions;
    @Mock PasswordResetTokenRepository resetTokens;
    @Mock DemoPasswordOverrideRepository demoOverrideRepository;
    private AuthService auth;
    private PasswordHasher hasher;

    @BeforeEach
    void setUp() {
        hasher = new PasswordHasher();
        auth = new AuthService(accounts, sessions, resetTokens, hasher,
                new DemoAccountInitializer(null) {
                    @Override public void ensureVerified() { /* unit test: no database */ }
                },
                demoOverrideRepository);
    }

    @Test
    void resetTokenIsRandomAndOnlyItsHashIsStored() {
        UserEntity user = activeCitizen();
        user.setId(3L);
        when(accounts.findAccountByEmail("CITIZEN@example.com")).thenReturn(Optional.of(user));

        String token = auth.requestPasswordReset("CITIZEN@example.com");

        ArgumentCaptor<PasswordResetTokenEntity> stored = ArgumentCaptor.forClass(PasswordResetTokenEntity.class);
        verify(resetTokens).save(stored.capture());
        assertThat(token).hasSizeGreaterThan(32);
        assertThat(stored.getValue().getTokenHash()).isEqualTo(AuthService.hashToken(token)).isNotEqualTo(token);
        assertThat(stored.getValue().getExpiresAt()).isAfter(LocalDateTime.now()).isBefore(LocalDateTime.now().plusMinutes(16));
        assertThat(stored.getValue().getAccountId()).isEqualTo(3L);
        assertThat(stored.getValue().getAccountRole()).isEqualTo("CITIZEN");
    }

    @Test
    void unknownIdentityGetsNoResetToken() {
        when(accounts.findAccountByEmail("missing@example.com")).thenReturn(Optional.empty());

        assertThat(auth.requestPasswordReset("missing@example.com")).isNull();

        verify(resetTokens, never()).save(any());
    }

    @Test
    void loginNormalizesFormattedMobileNumbers() {
        UserEntity user = activeCitizen();
        user.setId(5L);
        user.setMobile("9876543210");
        user.setPasswordHash(hasher.hash("UpdatedPass123"));
        when(accounts.findAccountByMobile("9876543210")).thenReturn(Optional.of(user));

        String token = auth.login("987-654-3210", "UpdatedPass123");

        assertThat(token).isNotBlank();
        verify(sessions).save(any(AuthSessionEntity.class));
    }

    @Test
    void resetUpdatesPasswordConsumesTokensAndRevokesSessions() {
        UserEntity user = activeCitizen();
        user.setId(7L);
        String token = "known-reset-token";
        PasswordResetTokenEntity stored = new PasswordResetTokenEntity();
        stored.setTokenHash(AuthService.hashToken(token));
        stored.setAccountId(user.getId());
        stored.setAccountRole("CITIZEN");
        stored.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        when(resetTokens.findByTokenHashAndExpiresAtAfter(eq(AuthService.hashToken(token)), any(LocalDateTime.class)))
                .thenReturn(Optional.of(stored));
        when(accounts.findAccountByIdAndRole(7L, "CITIZEN")).thenReturn(Optional.of(user));

        auth.resetPassword(token, "UpdatedPass123");

        org.mockito.ArgumentCaptor<String> newHash = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(accounts).updatePassword(eq(user), newHash.capture());
        assertThat(hasher.matches("UpdatedPass123", newHash.getValue())).isTrue();
        verify(resetTokens).deleteByAccountIdAndAccountRole(7L, "CITIZEN");
        verify(sessions).deleteByAccountIdAndAccountRole(7L, "CITIZEN");
    }

    @Test
    void expiredOrUnknownResetTokenIsRejected() {
        when(resetTokens.findByTokenHashAndExpiresAtAfter(any(), any(LocalDateTime.class))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> auth.resetPassword("expired", "UpdatedPass123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid or expired");
    }

    private static UserEntity activeCitizen() {
        UserEntity user = new UserEntity();
        user.setFullName("Test Citizen");
        user.setEmail("citizen@example.com");
        user.setRole("CITIZEN");
        user.setStatus("ACTIVE");
        user.setPasswordHash("old-hash");
        return user;
    }
}
