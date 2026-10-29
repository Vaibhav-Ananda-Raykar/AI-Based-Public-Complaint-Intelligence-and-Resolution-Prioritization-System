package com.publiccomplaint.auth;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Database access for citizen_portal.citizen_users. */
public interface CitizenUserRepository extends JpaRepository<CitizenUserEntity, Long> {

    /**
     * Id → full name for a set of citizen accounts, used to label a complaint
     * list with the filing citizen. Selects the two display columns only, so a
     * read for display never loads credential material.
     */
    @Query("SELECT u.id, u.fullName FROM CitizenUserEntity u WHERE u.id IN :ids")
    List<Object[]> findIdAndNameByIdIn(@Param("ids") Collection<Long> ids);

    Optional<CitizenUserEntity> findByEmailIgnoreCase(String email);

    Optional<CitizenUserEntity> findByMobile(String mobile);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByMobile(String mobile);
}
