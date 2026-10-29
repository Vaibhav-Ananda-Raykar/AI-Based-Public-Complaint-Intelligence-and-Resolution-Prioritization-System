package com.publiccomplaint.issue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code app_data.issue_group_events}: the audit trail of every
 * grouping decision - who created, linked, confirmed, rejected, merged, split,
 * re-statused or re-prioritised an issue, when, and why.
 *
 * <p>The project rules require grouping and administrative overrides to be
 * traceable, and the requirement "record the reason and actor in the audit
 * history" is only meaningful if the reason is stored next to the decision
 * instead of being reconstructed later.</p>
 */
@Entity
@Table(name = "issue_group_events")
public class IssueGroupEventEntity {

    /** Group created from its first report. */
    public static final String GROUP_CREATED = "GROUP_CREATED";
    /** A report was linked automatically because the match was strong. */
    public static final String AUTO_LINKED = "AUTO_LINKED";
    /** The similarity evidence was ambiguous; the pair was queued for review. */
    public static final String UNCERTAIN_MATCH = "UNCERTAIN_MATCH";
    /** An administrator confirmed an uncertain match, linking the reports. */
    public static final String CANDIDATE_CONFIRMED = "CANDIDATE_CONFIRMED";
    /** An administrator rejected an uncertain match; the reports stay separate. */
    public static final String CANDIDATE_REJECTED = "CANDIDATE_REJECTED";
    /** An administrator merged two issue groups. */
    public static final String MERGED = "MERGED";
    /** An administrator split reports out of a group. */
    public static final String SPLIT = "SPLIT";
    /** The shared status of the issue changed (propagated to every report). */
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
    /** The group priority was recalculated from its persisted reports. */
    public static final String PRIORITY_RECALCULATED = "PRIORITY_RECALCULATED";
    /** The issue was assigned to (or unassigned from) an officer. */
    public static final String ASSIGNED = "ASSIGNED";
    /** A citizen-visible remark was added to the issue timeline. */
    public static final String STATUS_REMARK = "STATUS_REMARK";
    /**
     * A staff-only note about the issue. It lives in the audit trail, which is
     * served to staff only, so an internal note can never appear in a citizen
     * response - not even inside the shared issue timeline.
     */
    public static final String INTERNAL_NOTE = "INTERNAL_NOTE";
    /** Existing data was grouped by the migration. */
    public static final String MIGRATED = "MIGRATED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "group_id", length = 12, nullable = false)
    private String groupId;

    @Column(name = "complaint_id", length = 8)
    private String complaintId;

    @Column(name = "event_type", length = 32, nullable = false)
    private String eventType;

    /** Display name of the account, or "system" for automatic decisions. */
    @Column(name = "actor", length = 120)
    private String actor;

    @Column(name = "actor_role", length = 24)
    private String actorRole;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "detail", length = 500)
    private String detail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getGroupId() { return groupId; }
    public void setGroupId(String groupId) { this.groupId = groupId; }

    public String getComplaintId() { return complaintId; }
    public void setComplaintId(String complaintId) { this.complaintId = complaintId; }

    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }

    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }

    public String getActorRole() { return actorRole; }
    public void setActorRole(String actorRole) { this.actorRole = actorRole; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
