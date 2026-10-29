package com.publiccomplaint.issue;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Uncertain matches awaiting a decision: {@code app_data.issue_match_candidates}. */
@Repository
public interface IssueMatchCandidateRepository
        extends JpaRepository<IssueMatchCandidateEntity, Long> {

    List<IssueMatchCandidateEntity> findByStateOrderByCreatedAtDesc(String state, Pageable pageable);

    List<IssueMatchCandidateEntity> findByCandidateGroupIdOrderByCreatedAtDesc(String groupId);

    Optional<IssueMatchCandidateEntity> findByComplaintIdAndCandidateGroupId(String complaintId,
                                                                             String candidateGroupId);

    long countByState(String state);
}
