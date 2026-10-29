package com.publiccomplaint.notification;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Storage for per-account notification read receipts (app_data.notification_reads). */
public interface NotificationReadRepository extends JpaRepository<NotificationReadEntity, NotificationReadEntity.Pk> {

    @Query("select r from NotificationReadEntity r where r.id.accountId = :accountId and r.id.accountRole = :accountRole")
    List<NotificationReadEntity> findAllForAccount(@Param("accountId") Long accountId, @Param("accountRole") String accountRole);

    boolean existsById(NotificationReadEntity.Pk id);

    /** Deletes every receipt of one account (used when an account row is gone). */
    @Modifying
    @Query("delete from NotificationReadEntity e where e.id.accountId = :accountId and e.id.accountRole = :accountRole")
    void deleteAllForAccount(@Param("accountId") Long accountId, @Param("accountRole") String accountRole);
}
