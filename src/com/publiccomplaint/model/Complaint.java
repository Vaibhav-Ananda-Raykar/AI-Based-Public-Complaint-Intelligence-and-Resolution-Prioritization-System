package com.publiccomplaint.model;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Primary domain object: one public complaint
 * (docs/03_SDD.md section 7, docs/04_OOP_DESIGN.md section 6).
 *
 * <p>Category is represented as an {@link Category} value rather than by
 * subclasses, because the categories share identical behavior. Subclasses would
 * be introduced only if a category genuinely needs specialized behavior
 * (docs/04_OOP_DESIGN.md section 9; docs/07_PROJECT_RULES.md rule 19).</p>
 *
 * <p>A complaint starts as {@link ComplaintStatus#OPEN} with no analysis or
 * priority. After a successful AI analysis (later module), the analysis is set
 * together with its priority result and the status becomes ANALYZED, so the
 * object can never represent a contradictory state.</p>
 */
public class Complaint {

    private final String id;
    private final String description;
    private final LocalDateTime createdAt;

    private String location;
    private ComplaintStatus status;
    private AIAnalysisResult analysisResult;
    private PriorityResult priorityResult;

    /**
     * Creates a new, not-yet-analyzed complaint.
     *
     * @param id          unique complaint id, e.g. "CMP-0001" (generated in a later module)
     * @param description the original, user-entered complaint text
     */
    public Complaint(String id, String description) {
        this(id, description, null);
    }

    /**
     * Creates a new, not-yet-analyzed complaint with an explicit location.
     * An unknown location is stored as empty rather than invented
     * (docs/02_SRS.md FR-004).
     *
     * @param location   user-provided location; may be null or blank
     */
    public Complaint(String id, String description, String location) {
        this.id = requireId(id);
        this.description = requireDescription(description);
        this.location = normalizeLocation(location);
        this.createdAt = LocalDateTime.now();
        this.status = ComplaintStatus.OPEN;
    }

    /**
     * Reconstructor used when loading saved complaints (storage module); keeps
     * the recorded creation time and status instead of resetting them.
     */
    public Complaint(String id, String description, String location,
                     LocalDateTime createdAt, ComplaintStatus status) {
        this.id = requireId(id);
        this.description = requireDescription(description);
        this.location = normalizeLocation(location);
        if (createdAt == null) {
            throw new IllegalArgumentException("createdAt must not be null");
        }
        this.createdAt = createdAt;
        this.status = requireStatus(status);
    }

    private static String requireId(String id) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("id must not be null or blank");
        }
        return id.trim();
    }

    private static String requireDescription(String description) {
        if (description == null || description.trim().isEmpty()) {
            throw new IllegalArgumentException("description must not be null or blank");
        }
        return description.trim();
    }

    private static String normalizeLocation(String location) {
        if (location == null || location.trim().isEmpty()) {
            return "";
        }
        return location.trim();
    }

    private static ComplaintStatus requireStatus(ComplaintStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
        return status;
    }

    public String getId() {
        return id;
    }

    public String getDescription() {
        return description;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = normalizeLocation(location);
    }

    public ComplaintStatus getStatus() {
        return status;
    }

    /**
     * @return the AI analysis when the complaint has been analyzed, otherwise empty
     */
    public Optional<AIAnalysisResult> getAnalysisResult() {
        return Optional.ofNullable(analysisResult);
    }

    /**
     * @return the calculated priority when the complaint has been analyzed, otherwise empty
     */
    public Optional<PriorityResult> getPriorityResult() {
        return Optional.ofNullable(priorityResult);
    }

    /**
     * Attaches a completed analysis and its priority, marking the complaint ANALYZED.
     *
     * <p>Called by the service layer after AI parsing and priority calculation
     * succeed. A complaint without a priority result cannot be marked analyzed,
     * so no partially processed state can be saved as if it were complete
     * (docs/07_PROJECT_RULES.md rule 76).</p>
     */
    public void applyAnalysis(AIAnalysisResult analysisResult, PriorityResult priorityResult) {
        if (analysisResult == null || priorityResult == null) {
            throw new IllegalArgumentException(
                    "analysis and priority must both be present to mark a complaint ANALYZED");
        }
        this.analysisResult = analysisResult;
        this.priorityResult = priorityResult;
        this.status = ComplaintStatus.ANALYZED;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Complaint{id=").append(id)
                .append(", status=").append(status)
                .append(", createdAt=").append(createdAt)
                .append(", description='").append(description).append('\'');
        if (!location.isEmpty()) {
            sb.append(", location='").append(location).append('\'');
        }
        getAnalysisResult().ifPresent(a -> sb.append(", analysis=").append(a));
        getPriorityResult().ifPresent(p -> sb.append(", priority=").append(p));
        return sb.append('}').toString();
    }
}
