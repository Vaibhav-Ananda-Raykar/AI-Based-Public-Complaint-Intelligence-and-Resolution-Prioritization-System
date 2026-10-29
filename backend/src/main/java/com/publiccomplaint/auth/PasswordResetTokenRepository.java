package com.publiccomplaint.auth;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, Long> {

    Optional<PasswordResetTokenEntity> findByTokenHashAndExpiresAtAfter(String tokenHash, LocalDateTime now);

    void deleteByAccountIdAndAccountRole(Long accountId, String accountRole);
}
