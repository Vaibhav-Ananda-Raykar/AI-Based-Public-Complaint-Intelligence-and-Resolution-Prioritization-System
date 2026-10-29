package com.publiccomplaint.issue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code app_data.issue_match_candidates}: an <b>uncertain</b>
 * match between a report and an existing issue.
 *
 * <p>When the similarity evidence is not strong enough to group automatically,
 * nothing is merged: the pair is stored here and an authorized administrator
 * confirms or rejects it ({@code POST /api/issues/candidates/{id}/confirm}
 * or {@code .../reject}). This is the "do not group on weak evidence" rule of
 * docs/07_PROJECT_RULES.md rule 32 made concrete - a pending candidate is
 * visibly a question, never a claimed duplicate, and the report count of the
 * candidate group is untouched while the question is open.</p>
 */
@Entity
@Table(name = "issue_match_candidates")
public class IssueMatchCandidateEntity {

    /** Waiting for an administrator's decision. */
    public static final String PENDING = "PENDING";
    /** An administrator confirmed the match; the report was linked. */
    public static final String CONFIRMED = "CONFIRMED";
    /** An administrator rejected the match; the reports stay separate. */
    public static final String REJECTED = "REJECTED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** The report whose match was uncertain (it keeps its own group meanwhile). */
    @Column(name = "complaint_id", length = 8, nullable = false)
    private String complaintId;

    @Column(name = "candidate_group_id", length = 12, nullable = false)
    private String candidateGroupId;

    /** Text-overlap component of the comparison, 0-100 (explainability). */
    @Column(name = "text_score", nullable = false)
    private int textScore;

    /** Combined similarity score, 0-100. */
    @Column(name = "combined_score", nullable = false)
    private int combinedScore;

    @Column(name = "state", length = 16, nullable = false)
    private String state = PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decided_by", length = 120)
    private String decidedBy;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getComplaintId() { return complaintId; }
    public void setComplaintId(String complaintId) { this.complaintId = complaintId; }

    public String getCandidateGroupId() { return candidateGroupId; }
    public void setCandidateGroupId(String v) { this.candidateGroupId = v; }

    public int getTextScore() { return textScore; }
    public void setTextScore(int textScore) { this.textScore = textScore; }

    public int getCombinedScore() { return combinedScore; }
    public void setCombinedScore(int combinedScore) { this.combinedScore = combinedScore; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(LocalDateTime decidedAt) { this.decidedAt = decidedAt; }

    public String getDecidedBy() { return decidedBy; }
    public void setDecidedBy(String decidedBy) { this.decidedBy = decidedBy; }

    public String getDecisionReason() { return decisionReason; }
    public void setDecisionReason(String decisionReason) { this.decisionReason = decisionReason; }
}
