package com.publiccomplaint.issue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code app_data.issue_group_fingerprints}: the claim that one
 * normalized report text belongs to one issue group.
 *
 * <p>The primary key is the fingerprint itself, which is what makes the grouping
 * safe under concurrency: two submissions of the same report cannot open two
 * groups even when they are processed at the same instant, because the second
 * {@code INSERT} fails on the primary key and the caller then links the report to
 * the group that already owns that text (see
 * {@link IssueGroupingService#fingerprint}).</p>
 *
 * <p>A group owns one row per distinct report text, so merging and splitting are
 * possible without ever losing the "this text already belongs somewhere"
 * guarantee.</p>
 */
@Entity
@Table(name = "issue_group_fingerprints")
public class IssueGroupFingerprintEntity {

    /** SHA-256 hex over normalized(description) + "|" + normalized(location). */
    @Id
    @Column(name = "fingerprint", length = 64, nullable = false, updatable = false)
    private String fingerprint;

    @Column(name = "group_id", length = 12, nullable = false)
    private String groupId;

    /** Representative report that claimed this text (audit only). */
    @Column(name = "complaint_id", length = 8)
    private String complaintId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public String getFingerprint() { return fingerprint; }
    public void setFingerprint(String fingerprint) { this.fingerprint = fingerprint; }

    public String getGroupId() { return groupId; }
    public void setGroupId(String groupId) { this.groupId = groupId; }

    public String getComplaintId() { return complaintId; }
    public void setComplaintId(String complaintId) { this.complaintId = complaintId; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
