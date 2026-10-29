package com.publiccomplaint.issue;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Fingerprint claims: {@code app_data.issue_group_fingerprints}. */
@Repository
public interface IssueGroupFingerprintRepository
        extends JpaRepository<IssueGroupFingerprintEntity, String> {

    Optional<IssueGroupFingerprintEntity> findByFingerprint(String fingerprint);

    List<IssueGroupFingerprintEntity> findByGroupId(String groupId);

    long countByGroupId(String groupId);
}
