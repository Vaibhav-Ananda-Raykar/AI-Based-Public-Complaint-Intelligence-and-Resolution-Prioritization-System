package com.publiccomplaint.issue;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Issue groups: {@code app_data.issue_groups}. */
@Repository
public interface IssueGroupRepository extends JpaRepository<IssueGroupEntity, String> {

    /**
     * Locks one issue for the duration of a transaction. Shared status changes,
     * merges, splits and priority recalculations go through here, so two officers
     * pressing "update" at the same moment are serialised instead of interleaving
     * into an inconsistent group status.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM IssueGroupEntity g WHERE g.id = :id")
    Optional<IssueGroupEntity> findByIdForUpdate(@Param("id") String id);

    /** Issues routed to one department, newest first (officer scope). */
    @Query("SELECT g FROM IssueGroupEntity g WHERE UPPER(g.department) = UPPER(:department) "
            + "ORDER BY g.updatedAt DESC")
    List<IssueGroupEntity> recentByDepartment(@Param("department") String department,
                                              Pageable pageable);
}
