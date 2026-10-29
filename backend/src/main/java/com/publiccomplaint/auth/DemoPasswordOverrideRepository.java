package com.publiccomplaint.auth;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Storage for user-chosen passwords on the documented demo accounts. Read by
 * {@link DemoAccountInitializer} at startup (self-heal restores the user's
 * password instead of the seed literal) and written by the password-reset
 * flow (see {@code AuthService#resetPassword}).
 */
public interface DemoPasswordOverrideRepository extends JpaRepository<DemoPasswordOverrideEntity, Long> {

    Optional<DemoPasswordOverrideEntity> findByAccountEmailIgnoreCase(String email);
}
