package com.publiccomplaint.ai;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.safety.SafetyTriage;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Semantic safety net between the AI response and the database.
 *
 * <p>{@link AIResponseParser} proves that a response is well-formed; it cannot
 * prove that the response is <em>about this complaint</em>. A response can be
 * perfectly valid JSON and still describe a different problem — which is how a
 * report of a live electrical wire in pond water ended up stored with the
 * summary "Water shortage affecting the hostel block." (CMP-0902). The schema
 * validator cannot catch that, so this guard does two narrow, deterministic
 * checks before any analysis column is written:</p>
 *
 * <ol>
 *   <li><b>Electrical-hazard consistency.</b> If the citizen's text describes a
 *       live/exposed electrical conductor in a dangerous situation, an analysis
 *       that classifies it as something else (or that understates it with an
 *       urgency/safety risk below HIGH, or reports a water-shortage summary) is
 *       contradictory and is rejected with
 *       {@link AIConsistencyException}. The worker then routes the complaint to
 *       human review instead of storing the unrelated classification. This is a
 *       safety floor, not a second classifier: a response that agrees with the
 *       hazard passes through untouched.</li>
 *   <li><b>Location grounding.</b> An AI location is kept only when the citizen
 *       actually mentioned it. Otherwise the citizen-supplied location is used,
 *       so a canned or hallucinated place ("Hostel Block B") can never be
 *       attached to a complaint about a pond. No location is ever invented: when
 *       neither source has one, the value is "Not specified".</li>
 * </ol>
 *
 * <p>The citizen's description is never modified here (or anywhere else in the
 * analysis path); the guard only inspects it.</p>
 */
public final class AIAnalysisGuard {

    /**
     * Categories an electrical-hazard report may legitimately carry. STREETLIGHT
     * is deliberately absent: a response about a dark lamp for a live conductor in
     * water is the same class of mismatch as the water-shortage response that
     * caused CMP-0902, and it must go to review rather than be stored.
     */
    private static final Set<Category> SAFE_CATEGORIES =
            EnumSet.of(Category.ELECTRICITY, Category.PUBLIC_SAFETY);

    private static final String LOCATION_UNKNOWN = "Not specified";

    private AIAnalysisGuard() {
    }

    /**
     * True when the complaint text describes an electrical conductor in a
     * hazardous situation (shock, water, fire, a fallen line, casualties).
     */
    public static boolean describesElectricalHazard(String complaintText) {
        if (complaintText == null || complaintText.isBlank()) {
            return false;
        }
        /* One implementation of the conductor + danger-cue rule lives in the
           deterministic safety layer; this guard only decides whether a response
           about such a hazard is acceptable. */
        return SafetyTriage.describesElectricalHazard(complaintText);
    }

    /**
     * Rejects an analysis that contradicts an obvious electrical hazard.
     *
     * @return the same analysis when it is consistent (or when the text is not an
     *         electrical hazard), so the caller can chain the check
     * @throws AIConsistencyException when the response would misclassify the
     *                                complaint or understate its danger
     */
    public static AIAnalysisResult validate(String complaintText, AIAnalysisResult analysis)
            throws AIConsistencyException {
        if (analysis == null) {
            throw new AIConsistencyException("AI analysis is missing.");
        }
        if (!describesElectricalHazard(complaintText)) {
            return analysis;
        }
        if (!SAFE_CATEGORIES.contains(analysis.getCategory())) {
            throw new AIConsistencyException(
                    "AI analysis contradicts the complaint: an electrical hazard was described, "
                            + "but the response classified it as " + analysis.getCategory()
                            + " with the summary \"" + analysis.getSummary() + "\".");
        }
        if (mentionsWaterShortage(analysis)) {
            throw new AIConsistencyException(
                    "AI analysis contradicts the complaint: the summary/problem type describes a "
                            + "water shortage for a report about an electrical hazard (\""
                            + analysis.getSummary() + "\").");
        }
        boolean urgentEnough = analysis.getUrgency() == Urgency.HIGH
                || analysis.getUrgency() == Urgency.CRITICAL;
        if (analysis.getSafetyRisk() != SafetyRisk.HIGH || !urgentEnough) {
            throw new AIConsistencyException(
                    "AI analysis understates an electrical hazard: safety_risk="
                            + analysis.getSafetyRisk() + ", urgency=" + analysis.getUrgency()
                            + " cannot describe a live conductor in a dangerous situation.");
        }
        return analysis;
    }

    /**
     * Keeps the AI location only when the citizen's own text contains it;
     * otherwise returns the citizen-supplied location (or "Not specified").
     *
     * <p>Comparison ignores case, punctuation and repeated whitespace, so
     * "College Main Gate" is recognised in "…near the college main gate".</p>
     */
    public static AIAnalysisResult withTrustedLocation(String complaintText,
                                                       AIAnalysisResult analysis,
                                                       String submittedLocation) {
        if (analysis == null) {
            throw new IllegalArgumentException("analysis must not be null");
        }
        String aiLocation = analysis.getLocation();
        if (isGrounded(complaintText, aiLocation)) {
            return analysis;
        }
        String fallback = submittedLocation == null || submittedLocation.isBlank()
                ? LOCATION_UNKNOWN : submittedLocation.trim();
        return new AIAnalysisResult(analysis.getCategory(), analysis.getProblemType(), fallback,
                analysis.getSeverity(), analysis.getUrgency(), analysis.getSafetyRisk(),
                analysis.getAffectedPeople(), analysis.getDepartment(), analysis.getSummary(),
                analysis.getSuggestedAction(), analysis.getSafetyOverride());
    }

    /** True when {@code location} appears in the complaint text (normalized). */
    static boolean isGrounded(String complaintText, String location) {
        if (complaintText == null || location == null) {
            return false;
        }
        String candidate = normalize(location);
        if (candidate.length() < 3 || candidate.equals(normalize(LOCATION_UNKNOWN))
                || candidate.equals("unknown") || candidate.equals("not provided")) {
            return false;
        }
        return normalize(complaintText).contains(candidate);
    }

    private static boolean mentionsWaterShortage(AIAnalysisResult analysis) {
        String problemType = analysis.getProblemType() == null ? "" : analysis.getProblemType();
        String summary = analysis.getSummary() == null ? "" : analysis.getSummary();
        String combined = (problemType + " " + summary).toLowerCase(Locale.ROOT);
        return combined.contains("water_shortage") || combined.contains("water shortage")
                || combined.contains("no water") || combined.contains("water pipeline");
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }
}
