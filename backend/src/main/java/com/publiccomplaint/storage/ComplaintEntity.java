package com.publiccomplaint.storage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of the {@code complaints} table created by
 * {@code database/schema_setup.sql}: one row per complaint aggregate
 * (description + optional AI analysis + optional priority, SDD section 26).
 *
 * <p>Columns mirror the classic model 1:1 — the analysis and priority fields
 * are nullable because a complaint exists unanalyzed (status OPEN) until the
 * workflow attaches both at once ({@code Complaint.applyAnalysis}).</p>
 */
@Entity
@Table(name = "complaints")
public class ComplaintEntity {

    @Id
    @Column(name = "id", length = 8, nullable = false, updatable = false)
    private String id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "location", nullable = false, length = 200)
    private String location = "";

    @Column(name = "status", nullable = false, length = 24)
    private String status = "OPEN";

    /* ---- Officer assignment (set via PATCH by admins) ---- */
    /** staff_portal.staff_users.id of the officer handling the complaint. */
    @Column(name = "assigned_officer_id")
    private Long assignedOfficerId;

    /** Denormalized display name of that officer (cross-schema, no FK). */
    @Column(name = "assigned_officer_name", length = 100)
    private String assignedOfficerName;

    @Column(name = "assigned_at")
    private LocalDateTime assignedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "analyzed_at")
    private LocalDateTime analyzedAt;

    // ---- AIAnalysisResult (all null until analyzed) ----

    @Column(name = "category", length = 20)
    private String category;

    @Column(name = "problem_type", length = 100)
    private String problemType;

    @Column(name = "analysis_location", length = 200)
    private String analysisLocation;

    @Column(name = "severity")
    private Integer severity;

    @Column(name = "urgency", length = 12)
    private String urgency;

    @Column(name = "safety_risk", length = 8)
    private String safetyRisk;

    @Column(name = "affected_people")
    private Integer affectedPeople;

    @Column(name = "department", length = 40)
    private String department;

    @Column(name = "summary", length = 500)
    private String summary;

    @Column(name = "suggested_action", length = 500)
    private String suggestedAction;

    /**
     * Deterministic safety marker ({@code STRUCTURAL_COLLAPSE} /
     * {@code ELECTRICAL_HAZARD}); null when the AI's own classification stands.
     * Kept in its own column so the safety floor is auditable and distinct from
     * the AI's category/severity values.
     */
    @Column(name = "safety_override", length = 32)
    private String safetyOverride;

    /**
     * Why a human must review this report (AI failure, uncertain severe report).
     * Separate from {@code summary}: the complaint heading and the citizen's
     * description are never replaced by a review message.
     */
    @Column(name = "review_reason", length = 300)
    private String reviewReason;

    // ---- PriorityResult (all null until analyzed) ----

    @Column(name = "priority_score")
    private Integer priorityScore;

    @Column(name = "priority_level", length = 8)
    private String priorityLevel;

    /**
     * Independent citizen reports whose issue priority this row displays. Written
     * by the grouping service from the persisted membership of the issue, never
     * incremented, and consumed by the priority formula's report-count component.
     */
    @Column(name = "related_count", nullable = false)
    private int relatedCount = 0;

    /* ---- Shared issue membership (database/migrations/2026-10-13_issue_grouping.sql) ---- */
    /** The issue group this report belongs to; null only for pre-migration rows. */
    @Column(name = "issue_group_id", length = 12)
    private String issueGroupId;

    /** How this report joined its group (LEADER, SUBMITTED, AUTO, MANUAL, ...). */
    @Column(name = "group_link_state", length = 16)
    private String groupLinkState;

    /** Similarity score that justified an automatic link (null for a leader). */
    @Column(name = "group_link_score")
    private Integer groupLinkScore;

    /* ---- Staff resolution note (set via PATCH by officers/admins) ---- */
    @Column(name = "resolution_text", length = 1000)
    private String resolutionText;

    @Column(name = "resolution_by", length = 120)
    private String resolutionBy;

    @Column(name = "resolution_at")
    private LocalDateTime resolutionAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getAssignedOfficerId() { return assignedOfficerId; }
    public void setAssignedOfficerId(Long assignedOfficerId) { this.assignedOfficerId = assignedOfficerId; }
    public String getAssignedOfficerName() { return assignedOfficerName; }
    public void setAssignedOfficerName(String assignedOfficerName) { this.assignedOfficerName = assignedOfficerName; }
    public LocalDateTime getAssignedAt() { return assignedAt; }
    public void setAssignedAt(LocalDateTime assignedAt) { this.assignedAt = assignedAt; }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public LocalDateTime getAnalyzedAt() {
        return analyzedAt;
    }

    public void setAnalyzedAt(LocalDateTime analyzedAt) {
        this.analyzedAt = analyzedAt;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getProblemType() {
        return problemType;
    }

    public void setProblemType(String problemType) {
        this.problemType = problemType;
    }

    public String getAnalysisLocation() {
        return analysisLocation;
    }

    public void setAnalysisLocation(String analysisLocation) {
        this.analysisLocation = analysisLocation;
    }

    public Integer getSeverity() {
        return severity;
    }

    public void setSeverity(Integer severity) {
        this.severity = severity;
    }

    public String getUrgency() {
        return urgency;
    }

    public void setUrgency(String urgency) {
        this.urgency = urgency;
    }

    public String getSafetyRisk() {
        return safetyRisk;
    }

    public void setSafetyRisk(String safetyRisk) {
        this.safetyRisk = safetyRisk;
    }

    public Integer getAffectedPeople() {
        return affectedPeople;
    }

    public void setAffectedPeople(Integer affectedPeople) {
        this.affectedPeople = affectedPeople;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getSuggestedAction() {
        return suggestedAction;
    }

    public void setSuggestedAction(String suggestedAction) {
        this.suggestedAction = suggestedAction;
    }

    public String getSafetyOverride() {
        return safetyOverride;
    }

    public void setSafetyOverride(String safetyOverride) {
        this.safetyOverride = safetyOverride;
    }

    public String getReviewReason() {
        return reviewReason;
    }

    public void setReviewReason(String reviewReason) {
        this.reviewReason = reviewReason;
    }

    public Integer getPriorityScore() {
        return priorityScore;
    }

    public void setPriorityScore(Integer priorityScore) {
        this.priorityScore = priorityScore;
    }

    public String getPriorityLevel() {
        return priorityLevel;
    }

    public String getResolutionText() { return resolutionText; }
    public void setResolutionText(String v) { resolutionText = v; }
    public String getResolutionBy() { return resolutionBy; }
    public void setResolutionBy(String v) { resolutionBy = v; }
    public LocalDateTime getResolutionAt() { return resolutionAt; }
    public void setResolutionAt(LocalDateTime v) { resolutionAt = v; }

    public void setPriorityLevel(String priorityLevel) {
        this.priorityLevel = priorityLevel;
    }

    public int getRelatedCount() {
        return relatedCount;
    }

    public void setRelatedCount(int relatedCount) {
        this.relatedCount = relatedCount;
    }

    public String getIssueGroupId() {
        return issueGroupId;
    }

    public void setIssueGroupId(String issueGroupId) {
        this.issueGroupId = issueGroupId;
    }

    public String getGroupLinkState() {
        return groupLinkState;
    }

    public void setGroupLinkState(String groupLinkState) {
        this.groupLinkState = groupLinkState;
    }

    public Integer getGroupLinkScore() {
        return groupLinkScore;
    }

    public void setGroupLinkScore(Integer groupLinkScore) {
        this.groupLinkScore = groupLinkScore;
    }
}
