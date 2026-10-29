package com.publiccomplaint.safety;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyOverride;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic safety triage of a citizen's own complaint text.
 *
 * <p><b>Why this exists.</b> The classification is produced by an AI provider
 * and validated by {@code AIResponseParser} (schema) and
 * {@code AIAnalysisGuard} (electrical consistency). Neither can guarantee that
 * a real, imminent hazard is not understated: a provider may answer with its
 * generic "unknown issue" fallback (category OTHER, urgency LOW, safety LOW),
 * omit a field, return malformed JSON, or time out. For an ordinary complaint
 * that is merely a poor classification; for a bridge about to collapse it is a
 * life-safety defect. This class is the deterministic floor that runs
 * <em>before</em> priority scoring and is independent of the AI.</p>
 *
 * <p><b>Rules (documented, deliberately narrow).</b> A match needs both a
 * <i>subject</i> and evidence of actual danger:</p>
 *
 * <ul>
 *   <li><b>Structural collapse — CONFIRMED.</b> A structure word (bridge,
 *       flyover, building, wall, pillar, column, beam, slab, roof, balcony,
 *       tower, dam, culvert, staircase) together with (a) collapse/failure
 *       language ("near to collapse", "collapsed", "structural failure",
 *       "gave way", "caved in", "about to fall"), (b) a severe damage
 *       qualifier plus a danger context ("huge crack" + "traffic"), or
 *       (c) clearly unsafe movement ("leaning dangerously over the
 *       footpath").</li>
 *   <li><b>Electrical hazard — CONFIRMED.</b> An actual conductor token
 *       (electric/al/ity, power line, live wire, exposed wire, electric or
 *       overhead cable, high tension) together with a danger cue (shock,
 *       electrocution, fallen/fell, exposed, spark, fire, water/pond, death,
 *       hanging/dangling, snapped, broken, active current, current leak).
 *       A bare "live" or "current" is not a danger cue: "I live in Ward 4"
 *       and "the current bill is wrong" are ordinary billing text.</li>
 *   <li><b>UNCERTAIN.</b> A structure with damage language (crack, damaged,
 *       weakened, corroded, broken, sinking, leaning) but no confirmed
 *       collapse evidence. These are not auto-classified: the complaint is
 *       routed to a human with an explicit reason, so an unverified severe
 *       report is neither dismissed as Low nor escalated without evidence.</li>
 *   <li><b>NONE.</b> Everything else — including routine bridge maintenance
 *       ("needs painting and scheduled maintenance") and negated danger
 *       ("there is no risk of collapse"). A bridge or wire mentioned without
 *       reported danger is not promoted.</li>
 * </ul>
 *
 * <p>The citizen's description is only read, never modified. A confirmed
 * assessment saturates the classification at severity 10, CRITICAL urgency and
 * HIGH safety risk and carries a {@link SafetyOverride} marker so the priority
 * engine can enforce the documented CRITICAL floor (>= 90) and operators can
 * distinguish the deterministic floor from the AI's own judgement.</p>
 *
 * <p>Stateless, deterministic, no I/O or AI calls.</p>
 */
public final class SafetyTriage {

    /** How strongly the citizen's text reports a hazard. */
    public enum Level {
        NONE,
        UNCERTAIN,
        CONFIRMED
    }

    /** Which deterministic rule produced the assessment. */
    public enum Kind {
        NONE,
        STRUCTURAL,
        ELECTRICAL
    }

    /**
     * One triage outcome.
     *
     * @param subject the structure/conductor named by the text (lower case), or
     *                null when no rule matched
     * @param reason  short operator-facing explanation, stored as the review reason
     */
    public record Assessment(Level level, Kind kind, String subject, String reason,
                             String summary, String action) {

        public boolean isConfirmed() {
            return level == Level.CONFIRMED;
        }

        public boolean isUncertain() {
            return level == Level.UNCERTAIN;
        }

        public SafetyOverride override() {
            return switch (kind) {
                case STRUCTURAL -> SafetyOverride.STRUCTURAL_COLLAPSE;
                case ELECTRICAL -> SafetyOverride.ELECTRICAL_HAZARD;
                case NONE -> SafetyOverride.NONE;
            };
        }

        static Assessment none() {
            return new Assessment(Level.NONE, Kind.NONE, null, "", "", "");
        }
    }

    // ------------------------------------------------------------------
    // Structural rules
    // ------------------------------------------------------------------

    private static final Pattern STRUCTURE = Pattern.compile(
            "\\b(bridge|footbridge|flyover|overpass|building|apartment|house|wall"
                    + "|retaining wall|compound wall|pillar|column|beam|slab|roof"
                    + "|balcony|ceiling|tower|chimney|dam|culvert|staircase|stairway)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Present/imminent collapse or structural-failure language. */
    private static final Pattern COLLAPSE = Pattern.compile(
            "\\b(near(?:ly)? to collapse|close to collapse|about to collapse"
                    + "|on the verge of (?:a )?collapse|verge of collapse|ready to collapse"
                    + "|may (?:collapse|fall)|might (?:collapse|fall)|could (?:collapse|fall)"
                    + "|can (?:collapse|fall)|collapse[ds]?|collapsing|structural failure"
                    + "|failed structurally|give(?:s)? way|gave way|giving way|cave[ds]? in"
                    + "|caving in|fall(?:ing)? down|about to fall|ready to fall)\\b",
            Pattern.CASE_INSENSITIVE);

    /** "huge crack", "deep damage", ... — severity of the reported defect. */
    private static final Pattern SEVERE_DAMAGE = Pattern.compile(
            "\\b(huge|large|deep|wide|major|severe|serious|critical|dangerous|massive|big)"
                    + "\\s+(crack|cracks|cracking|damage|damaged|hole|gap|split|fracture)\\b",
            Pattern.CASE_INSENSITIVE);

    /** People, traffic or property that the damage threatens. */
    private static final Pattern DANGER_CONTEXT = Pattern.compile(
            "\\b(traffic|vehicle|vehicles|bus|cars?|people|pedestrian|pedestrians|public"
                    + "|children|school|market|road|footpath|residents?|commuters?|risk"
                    + "|danger|dangerous|life|injur(?:y|ed|ies)?|die[sd]?|death|casualt(?:y|ies))\\b",
            Pattern.CASE_INSENSITIVE);

    /** Clearly unsafe movement, not a generic "old bridge" mention. */
    private static final Pattern UNSTABLE_MOVEMENT = Pattern.compile(
            "\\b(leaning|tilting|sinking|bulging|buckling|sagging|shifting)\\b"
                    + ".{0,30}\\b(dangerously|badly|heavily|over|towards|toward|into|onto"
                    + "|road|footpath|walkway|people)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Negated collapse language must not confirm a hazard. */
    private static final Pattern NEGATED_COLLAPSE = Pattern.compile(
            "\\b(no|not|never|without)\\s+(?:any\\s+)?(?:risk\\s+of\\s+|danger\\s+of\\s+"
                    + "|chance\\s+of\\s+)?(?:collapse|collapsing|falling)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Routine upkeep describes work to do, not a present danger. */
    private static final Pattern ROUTINE = Pattern.compile(
            "\\b(routine|scheduled|planned|annual|periodic)\\s+"
                    + "(maintenance|inspection|repair|painting|cleaning|work)\\b"
                    + "|\\b(needs?|requires?)\\s+(painting|repainting|cleaning"
                    + "|routine maintenance|maintenance|upkeep)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Any damage language that makes a structure worth a human look. */
    private static final Pattern DAMAGE = Pattern.compile(
            "\\b(crack|cracks|cracked|cracking|damage|damaged|weaken(?:ed|ing)?"
                    + "|corrod(?:ed|ing)?|rust(?:ed|ing)?|broken|deteriorat(?:ed|ing)?"
                    + "|erod(?:ed|ing)?|sinking|leaning|tilting|unsafe|not safe"
                    + "|needs? repair|requires? repair)\\b",
            Pattern.CASE_INSENSITIVE);

    // ------------------------------------------------------------------
    // Electrical rules (shared with AIAnalysisGuard)
    // ------------------------------------------------------------------

    /**
     * An actual electrical conductor. Deliberately narrow: "electric"/"power
     * line"/"live wire" rather than a bare "wire", so unrelated text (a barbed
     * wire fence in the rain) is not promoted into an electrical emergency.
     */
    private static final Pattern CONDUCTOR = Pattern.compile(
            "\\b(electric(al|ity)?|power[- ]line|live[- ]wire|exposed[- ]wire"
                    + "|electric[- ]cable|overhead[- ]cable|high[- ]tension|power[- ]cable)\\b",
            Pattern.CASE_INSENSITIVE);

    /**
     * A danger cue that turns a conductor into an emergency. Deliberately about
     * the situation, not about electricity in general: a bare "live" or "current"
     * would flag routine texts ("I live in Ward 4", "the current bill is wrong")
     * as emergencies, so those words only count inside an explicit phrase.
     */
    private static final Pattern ELECTRICAL_DANGER = Pattern.compile(
            "\\b(shock\\w*|electrocut\\w*|fallen|fell|falling|exposed|energi[sz]ed"
                    + "|spark\\w*|fire|water|pond|drown\\w*|died|dead|casualt\\w*"
                    + "|hanging|dangling|snapped|broken|live[- ](wire|cable|current)"
                    + "|active current|current[- ]leak)\\b",
            Pattern.CASE_INSENSITIVE);

    private SafetyTriage() {
    }

    /**
     * Evaluates the citizen's text. Never throws: null/blank input, missing
     * context and unexpected input all produce {@link Level#NONE}.
     */
    public static Assessment assess(String complaintText) {
        if (complaintText == null || complaintText.isBlank()) {
            return Assessment.none();
        }
        String text = complaintText.toLowerCase(Locale.ROOT);

        Matcher structure = STRUCTURE.matcher(text);
        if (structure.find()) {
            String subject = structure.group(1).toLowerCase(Locale.ROOT);
            boolean negated = NEGATED_COLLAPSE.matcher(text).find();
            boolean collapse = !negated && COLLAPSE.matcher(text).find();
            boolean severeDamage = !negated && SEVERE_DAMAGE.matcher(text).find()
                    && DANGER_CONTEXT.matcher(text).find();
            boolean unstable = UNSTABLE_MOVEMENT.matcher(text).find();

            if (collapse || severeDamage || unstable) {
                return structural(Level.CONFIRMED, subject,
                        collapse
                                ? "Text reports a " + subject + " at risk of collapse or structural failure."
                                : severeDamage
                                        ? "Text reports severe " + subject + " damage in a place used by people or traffic."
                                        : "Text reports a " + subject + " moving or leaning into a public area.");
            }
            if (DAMAGE.matcher(text).find() && !ROUTINE.matcher(text).find()) {
                return structural(Level.UNCERTAIN, subject,
                        "Text reports " + subject + " damage but no confirmed collapse evidence; "
                                + "a human must assess the danger before the priority is set.");
            }
            /* A structure mentioned for routine work, or without damage, is not
               a structural hazard - but the text may still describe a live
               conductor near it, so continue to the electrical rule. */
        }

        boolean conductor = CONDUCTOR.matcher(text).find();
        boolean electricalDanger = ELECTRICAL_DANGER.matcher(text).find();
        if (conductor && electricalDanger) {
            return new Assessment(Level.CONFIRMED, Kind.ELECTRICAL, "electrical conductor",
                    "Text reports a live/exposed electrical conductor in a hazardous situation.",
                    "Reported live or exposed electrical conductor in a hazardous situation; "
                            + "shock or fire risk to the public.",
                    "Isolate the electrical supply, secure the area, and dispatch the "
                            + "electrical department immediately.");
        }
        return Assessment.none();
    }

    /** True when the text describes a conductor in a dangerous situation. */
    public static boolean describesElectricalHazard(String complaintText) {
        if (complaintText == null || complaintText.isBlank()) {
            return false;
        }
        String text = complaintText.toLowerCase(Locale.ROOT);
        return CONDUCTOR.matcher(text).find() && ELECTRICAL_DANGER.matcher(text).find();
    }

    /**
     * Applies a confirmed assessment to an AI analysis.
     *
     * <p>Only confirmed assessments change the result. The AI's location and
     * affected-people estimate are preserved (the worker grounds the location
     * against the citizen's text afterwards); category, problem type, severity,
     * urgency, safety risk, summary and action become deterministic, and the
     * marker records the override. The citizen's description is not touched.</p>
     */
    public static AIAnalysisResult apply(AIAnalysisResult analysis, Assessment assessment) {
        if (analysis == null) {
            throw new IllegalArgumentException("analysis must not be null");
        }
        if (assessment == null || !assessment.isConfirmed()) {
            return analysis;
        }
        return new AIAnalysisResult(
                category(assessment),
                problemType(assessment),
                analysis.getLocation(),
                AIAnalysisResult.MAX_SEVERITY,
                Urgency.CRITICAL,
                SafetyRisk.HIGH,
                analysis.getAffectedPeople(),
                department(assessment),
                assessment.summary(),
                assessment.action(),
                assessment.override());
    }

    /**
     * Builds the deterministic emergency analysis used when the AI provider
     * failed (timeout, invalid JSON, contradictory response) but the text
     * matches a confirmed rule. The AI contributes nothing; the classification
     * is the documented safety rule, and the caller records that fact.
     */
    public static AIAnalysisResult emergencyAnalysis(Assessment assessment, String submittedLocation) {
        if (assessment == null || !assessment.isConfirmed()) {
            throw new IllegalArgumentException("a confirmed assessment is required");
        }
        String location = submittedLocation == null || submittedLocation.isBlank()
                ? "Not specified" : submittedLocation.trim();
        return new AIAnalysisResult(
                category(assessment),
                problemType(assessment),
                location,
                AIAnalysisResult.MAX_SEVERITY,
                Urgency.CRITICAL,
                SafetyRisk.HIGH,
                0,
                department(assessment),
                assessment.summary(),
                assessment.action(),
                assessment.override());
    }

    private static Assessment structural(Level level, String subject, String reason) {
        return new Assessment(level, Kind.STRUCTURAL, subject, reason,
                "Reported " + subject + " damage indicating a possible imminent structural "
                        + "collapse; public safety is at risk.",
                "Close and secure the " + subject + ", keep people away, and dispatch a "
                        + "structural engineer for immediate inspection.");
    }

    private static Category category(Assessment assessment) {
        return assessment.kind() == Kind.STRUCTURAL
                ? Category.PUBLIC_SAFETY : Category.ELECTRICITY;
    }

    private static String problemType(Assessment assessment) {
        return assessment.kind() == Kind.STRUCTURAL
                ? "STRUCTURAL_COLLAPSE_RISK" : "ELECTRICAL_HAZARD";
    }

    private static String department(Assessment assessment) {
        return assessment.kind() == Kind.STRUCTURAL
                ? "PUBLIC_SAFETY_DEPARTMENT" : "ELECTRICAL_DEPARTMENT";
    }
}
