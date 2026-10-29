package com.publiccomplaint.issue;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Audit trail of grouping decisions: {@code app_data.issue_group_events}. */
@Repository
public interface IssueGroupEventRepository extends JpaRepository<IssueGroupEventEntity, Long> {

    /** Full history of one issue, oldest first. */
    List<IssueGroupEventEntity> findByGroupIdOrderByCreatedAtAscIdAsc(String groupId);
}
