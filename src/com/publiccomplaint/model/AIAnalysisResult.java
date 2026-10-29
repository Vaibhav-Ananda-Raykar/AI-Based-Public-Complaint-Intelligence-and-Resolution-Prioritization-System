package com.publiccomplaint.model;

import java.util.Optional;

/**
 * Structured result of the AI analysis of a complaint
 * (docs/02_SRS.md FR-009, docs/04_OOP_DESIGN.md section 17).
 *
 * <p>Represents validated AI data only. It must never contact an AI service,
 * calculate priority, or perform I/O.</p>
 */
public class AIAnalysisResult {

    public static final int MIN_SEVERITY = 1;
    public static final int MAX_SEVERITY = 10;

    private final Category category;
    private final String problemType;
    private final String location;
    private final int severity;
    private final Urgency urgency;
    private final SafetyRisk safetyRisk;
    private final int affectedPeople;
    private final String department;
    private final String summary;
    private final String suggestedAction;
    private final SafetyOverride safetyOverride;

    /**
     * @param severity        1-10 inclusive
     * @param affectedPeople  estimated number of people affected; 0 means "unknown/not stated"
     * @throws IllegalArgumentException if any value is outside its documented domain
     */
    public AIAnalysisResult(Category category, String problemType, String location,
                            int severity, Urgency urgency, SafetyRisk safetyRisk,
                            int affectedPeople, String department,
                            String summary, String suggestedAction) {
        this(category, problemType, location, severity, urgency, safetyRisk,
                affectedPeople, department, summary, suggestedAction, SafetyOverride.NONE);
    }

    /**
     * Full constructor including the deterministic safety marker.
     *
     * <p>{@link SafetyOverride} is NOT AI output: it records that a documented
     * safety rule in {@code SafetyTriage} confirmed an imminent hazard and the
     * classification fields describe that rule rather than the provider's own
     * answer. {@code NONE} keeps the ordinary AI classification.</p>
     */
    public AIAnalysisResult(Category category, String problemType, String location,
                            int severity, Urgency urgency, SafetyRisk safetyRisk,
                            int affectedPeople, String department,
                            String summary, String suggestedAction,
                            SafetyOverride safetyOverride) {
        this.category = requireCategory(category);
        this.problemType = requireText(problemType, "problemType");
        this.location = requireText(location, "location");
        this.severity = requireSeverity(severity);
        this.urgency = requireEnum(urgency, "urgency");
        this.safetyRisk = requireEnum(safetyRisk, "safetyRisk");
        this.affectedPeople = requireNonNegative(affectedPeople);
        this.department = requireText(department, "department");
        this.summary = requireText(summary, "summary");
        this.suggestedAction = requireText(suggestedAction, "suggestedAction");
        this.safetyOverride = safetyOverride == null ? SafetyOverride.NONE : safetyOverride;
    }

    private static Category requireCategory(Category category) {
        if (category == null) {
            throw new IllegalArgumentException("category must not be null");
        }
        return category;
    }

    private static int requireSeverity(int severity) {
        if (severity < MIN_SEVERITY || severity > MAX_SEVERITY) {
            throw new IllegalArgumentException(
                    "severity must be between " + MIN_SEVERITY + " and " + MAX_SEVERITY + ", got " + severity);
        }
        return severity;
    }

    private static int requireNonNegative(int affectedPeople) {
        if (affectedPeople < 0) {
            throw new IllegalArgumentException("affectedPeople must not be negative, got " + affectedPeople);
        }
        return affectedPeople;
    }

    private static <T extends Enum<T>> T requireEnum(T value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + " must not be null");
        }
        return value;
    }

    private static String requireText(String value, String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }

    public Category getCategory() {
        return category;
    }

    public String getProblemType() {
        return problemType;
    }

    public String getLocation() {
        return location;
    }

    public int getSeverity() {
        return severity;
    }

    public Urgency getUrgency() {
        return urgency;
    }

    public SafetyRisk getSafetyRisk() {
        return safetyRisk;
    }

    /**
     * @return estimated number of affected people; 0 means "unknown/not stated"
     */
    public int getAffectedPeople() {
        return affectedPeople;
    }

    public String getDepartment() {
        return department;
    }

    public String getSummary() {
        return summary;
    }

    public String getSuggestedAction() {
        return suggestedAction;
    }

    /**
     * @return the deterministic safety marker; {@link SafetyOverride#NONE} for
     *         an ordinary AI classification
     */
    public SafetyOverride getSafetyOverride() {
        return safetyOverride;
    }

    @Override
    public String toString() {
        return "AIAnalysisResult{category=" + category
                + ", problemType='" + problemType + '\''
                + ", location='" + location + '\''
                + ", severity=" + severity
                + ", urgency=" + urgency
                + ", safetyRisk=" + safetyRisk
                + ", affectedPeople=" + affectedPeople
                + ", department='" + department + '\''
                + ", summary='" + summary + '\''
                + ", suggestedAction='" + suggestedAction + '\''
                + ", safetyOverride=" + safetyOverride + '}';
    }
}
