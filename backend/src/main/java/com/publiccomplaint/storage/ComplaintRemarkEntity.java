package com.publiccomplaint.storage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of the {@code complaint_remarks} table: one department remark
 * on one complaint, written by officers/admins through PATCH. The author
 * name is denormalized so the timeline can show who wrote each remark.
 *
 * <p>{@code isInternal} separates the two kinds of note the workflow needs: a
 * <b>status remark</b> that is part of the citizen-visible timeline (including the
 * shared status remarks written to every report of one issue) and an
 * <b>internal note</b> that stays with the staff. Internal notes are filtered out
 * of every citizen-facing response by {@code ComplaintApiService}, so a private
 * note can never reach the citizen who filed the complaint.</p>
 */
@Entity
@Table(name = "complaint_remarks")
public class ComplaintRemarkEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "complaint_id", nullable = false)
    private String complaintId;

    @Column(name = "author_name", length = 120)
    private String authorName;

    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body;

    /** True for a staff-only note; such a remark is never returned to a citizen. */
    @Column(name = "is_internal", nullable = false)
    private boolean internal;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public String getComplaintId() { return complaintId; }
    public void setComplaintId(String v) { complaintId = v; }
    public String getAuthorName() { return authorName; }
    public void setAuthorName(String v) { authorName = v; }
    public String getBody() { return body; }
    public void setBody(String v) { body = v; }
    public boolean isInternal() { return internal; }
    public void setInternal(boolean v) { internal = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { createdAt = v; }
}
