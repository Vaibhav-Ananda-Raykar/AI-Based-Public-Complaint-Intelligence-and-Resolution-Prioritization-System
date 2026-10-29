package com.publiccomplaint.auth;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Storage for outstanding password-recovery codes.
 *
 * <p>Three operations have to be atomic, because a code is a credential and a
 * burst of guesses or a double-click must not be able to spend it twice:</p>
 *
 * <ul>
 *   <li>{@link #countAttempt} increments the attempt counter in one statement,
 *       so ten parallel guesses cannot each read {@code attempts = 0} and all
 *       get a free try.</li>
 *   <li>{@link #consume} sets {@code consumed_at} only while the row is still
 *       live and returns the affected row count — the caller redeems the code
 *       only when exactly one row changed, which is what makes redemption
 *       single-use across concurrent requests.</li>
 *   <li>{@link #deleteByAccountIdAndAccountRole} invalidates every earlier code
 *       for the account when a new one is requested.</li>
 * </ul>
 *
 * <p>Both modifications carry {@code clearAutomatically}, so the following read
 * sees the incremented counter instead of a stale copy from the persistence
 * context (the entity is never kept across the update).</p>
 */
public interface PasswordResetOtpRepository extends JpaRepository<PasswordResetOtpEntity, Long> {

    /** The most recently issued code that is still live for this account. */
    Optional<PasswordResetOtpEntity> findFirstByAccountIdAndAccountRoleAndConsumedAtIsNullAndExpiresAtAfterOrderByIdDesc(
            Long accountId, String accountRole, LocalDateTime now);

    /** Spends one verification attempt. Returns 0 when no live row matched. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PasswordResetOtpEntity o SET o.attempts = o.attempts + 1 "
            + "WHERE o.id = :id AND o.consumedAt IS NULL AND o.expiresAt > :now")
    int countAttempt(@Param("id") Long id, @Param("now") LocalDateTime now);

    /**
     * Marks the code used. Returns 1 for the caller that won the race and 0 for
     * every other caller, so a code is redeemed at most once.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PasswordResetOtpEntity o SET o.consumedAt = :now "
            + "WHERE o.id = :id AND o.consumedAt IS NULL AND o.expiresAt > :now")
    int consume(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** Invalidates every code for the account (a newer request supersedes them). */
    void deleteByAccountIdAndAccountRole(Long accountId, String accountRole);
}
