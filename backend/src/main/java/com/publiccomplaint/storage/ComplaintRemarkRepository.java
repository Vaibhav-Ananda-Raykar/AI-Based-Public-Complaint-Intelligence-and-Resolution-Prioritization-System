package com.publiccomplaint.storage;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Database access for department remarks on one complaint. */
public interface ComplaintRemarkRepository extends JpaRepository<ComplaintRemarkEntity, Long> {

    /** Remarks for one complaint, oldest first. */
    List<ComplaintRemarkEntity> findByComplaintIdOrderByCreatedAtAscIdAsc(String complaintId);
}
