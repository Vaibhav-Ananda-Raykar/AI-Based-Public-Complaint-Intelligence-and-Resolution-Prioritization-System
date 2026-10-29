package com.publiccomplaint.storage;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Database access for citizen comments on one complaint. */
public interface ComplaintCommentRepository extends JpaRepository<ComplaintCommentEntity, Long> {

    /** Comments for one complaint, oldest first. */
    List<ComplaintCommentEntity> findByComplaintIdOrderByCreatedAtAscIdAsc(String complaintId);
}
