package com.publiccomplaint.issue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code app_data.issue_groups}
 * ({@code database/migrations/2026-10-13_issue_grouping.sql}): one row per
 * public issue that citizens report.
 *
 * <p>The group owns the <b>shared</b> state of an issue - the authoritative
 * workflow status, the department it is routed to, the officer it is assigned to
 * and the group-level priority. The individual reports stay ordinary
 * {@code complaints} rows: they keep their own text, their own AI analysis and
 * their own original severity, which is what makes the report count and every
 * AI decision traceable after grouping.</p>
 *
 * <p>The report count is deliberately <b>not</b> a column: it is derived with
 * {@code COUNT(*)} over the linked complaints, so it cannot drift and a repeated
 * request cannot increment it twice.</p>
 */
@Entity
@Table(name = "issue_groups")
public class IssueGroupEntity {

    @Id
    @Column(name = "id", length = 12, nullable = false, updatable = false)
    private String id;

    /** Authoritative shared status; every member complaint mirrors this value. */
    @Column(name = "status", length = 24, nullable = false)
    private String status = "OPEN";

    @Column(name = "category", length = 20)
    private String category;

    @Column(name = "department", length = 40)
    private String department;

    /** Worst AI severity among the linked reports (group-level, never per-report). */
    @Column(name = "severity")
    private Integer severity;

    /** Group-level priority: the deterministic formula applied to the report count. */
    @Column(name = "priority_score")
    private Integer priorityScore;

    @Column(name = "priority_level", length = 8)
    private String priorityLevel;

    /** The report whose normalized text created the group (explainability). */
    @Column(name = "representative_complaint_id", length = 8)
    private String representativeComplaintId;

    @Column(name = "assigned_officer_id")
    private Long assignedOfficerId;

    @Column(name = "assigned_officer_name", length = 100)
    private String assignedOfficerName;

    @Column(name = "assigned_at")
    private LocalDateTime assignedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }

    public Integer getSeverity() { return severity; }
    public void setSeverity(Integer severity) { this.severity = severity; }

    public Integer getPriorityScore() { return priorityScore; }
    public void setPriorityScore(Integer priorityScore) { this.priorityScore = priorityScore; }

    public String getPriorityLevel() { return priorityLevel; }
    public void setPriorityLevel(String priorityLevel) { this.priorityLevel = priorityLevel; }

    public String getRepresentativeComplaintId() { return representativeComplaintId; }
    public void setRepresentativeComplaintId(String v) { this.representativeComplaintId = v; }

    public Long getAssignedOfficerId() { return assignedOfficerId; }
    public void setAssignedOfficerId(Long v) { this.assignedOfficerId = v; }

    public String getAssignedOfficerName() { return assignedOfficerName; }
    public void setAssignedOfficerName(String v) { this.assignedOfficerName = v; }

    public LocalDateTime getAssignedAt() { return assignedAt; }
    public void setAssignedAt(LocalDateTime v) { this.assignedAt = v; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
