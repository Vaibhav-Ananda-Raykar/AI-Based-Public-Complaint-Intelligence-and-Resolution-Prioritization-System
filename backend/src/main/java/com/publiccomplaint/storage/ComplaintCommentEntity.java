package com.publiccomplaint.storage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of the {@code complaint_comments} table: one citizen comment
 * on one complaint. Author is the signed-in user (nullable for rows whose
 * user was deleted); {@code complaint_id} references complaints(id).
 */
@Entity
@Table(name = "complaint_comments")
public class ComplaintCommentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "complaint_id", nullable = false)
    private String complaintId;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public String getComplaintId() { return complaintId; }
    public void setComplaintId(String v) { complaintId = v; }
    public Long getUserId() { return userId; }
    public void setUserId(Long v) { userId = v; }
    public String getBody() { return body; }
    public void setBody(String v) { body = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { createdAt = v; }
}
