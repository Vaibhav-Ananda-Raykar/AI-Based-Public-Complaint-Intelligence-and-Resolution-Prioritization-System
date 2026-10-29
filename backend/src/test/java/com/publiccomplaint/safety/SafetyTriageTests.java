package com.publiccomplaint.safety;

import static org.assertj.core.api.Assertions.assertThat;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyOverride;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.priority.RuleBasedPriority;
import org.junit.jupiter.api.Test;

/**
 * Deterministic safety rules behind the CMP-0914 defect: a bridge reported
 * close to collapse was classified by the AI fallback as OTHER / LOW with the
 * generic summary "Complaint recorded; details require manual review."
 *
 * <p>These tests pin the rule boundary: confirmed hazards are promoted to a
 * CRITICAL analysis, routine maintenance and a bare structure mention are not,
 * and uncertain structural damage goes to a human instead of being guessed at.</p>
 */
class SafetyTriageTests {

    private final RuleBasedPriority priority = new RuleBasedPriority();

    /** Scenario 1: the citizen's exact report (the stored description of CMP-0914). */
    private static final String BRIDGE_TEXT =
            "the river road bridge pillar is got huge crack due to its time stamp is over. "
                    + "if it fall during traffic down then it will make huge problem.";

    @Test
    void bridgeNearCollapseIsConfirmedStructural() {
        SafetyTriage.Assessment result = SafetyTriage.assess(
                "The river bridge is near to collapse.");

        assertThat(result.level()).isEqualTo(SafetyTriage.Level.CONFIRMED);
        assertThat(result.kind()).isEqualTo(SafetyTriage.Kind.STRUCTURAL);
        assertThat(result.override()).isEqualTo(SafetyOverride.STRUCTURAL_COLLAPSE);
        assertThat(result.summary()).contains("bridge").doesNotContainIgnoringCase("manual review");
    }

    @Test
    void storedBridgeComplaintTextIsConfirmedStructural() {
        SafetyTriage.Assessment result = SafetyTriage.assess(BRIDGE_TEXT);

        assertThat(result.level()).isEqualTo(SafetyTriage.Level.CONFIRMED);
        assertThat(result.kind()).isEqualTo(SafetyTriage.Kind.STRUCTURAL);
        assertThat(result.subject()).isEqualTo("bridge");
        assertThat(result.override().isConfirmedImminentDanger()).isTrue();
    }

    /** Scenario 2: a live conductor in pond water is an imminent electrical hazard. */
    @Test
    void liveWireFallenIntoPondIsConfirmedElectrical() {
        SafetyTriage.Assessment result = SafetyTriage.assess(
                "A live electrical wire has fallen into the pond and the fish are dying from the shock.");

        assertThat(result.level()).isEqualTo(SafetyTriage.Level.CONFIRMED);
        assertThat(result.kind()).isEqualTo(SafetyTriage.Kind.ELECTRICAL);
        assertThat(result.override()).isEqualTo(SafetyOverride.ELECTRICAL_HAZARD);
    }

    /** A structure word must not stop the electrical rule from running. */
    @Test
    void liveWireNearABuildingIsStillAnElectricalHazard() {
        SafetyTriage.Assessment result = SafetyTriage.assess(
                "A live electric wire fell from the building into the water below.");

        assertThat(result.level()).isEqualTo(SafetyTriage.Level.CONFIRMED);
        assertThat(result.kind()).isEqualTo(SafetyTriage.Kind.ELECTRICAL);
    }

    /** Scenario 3: routine bridge upkeep is not an emergency. */
    @Test
    void routineBridgeMaintenanceIsNotAHazard() {
        assertThat(SafetyTriage.assess(
                "The bridge needs painting and routine maintenance next month.").level())
                .isEqualTo(SafetyTriage.Level.NONE);
        assertThat(SafetyTriage.assess(
                "The old bridge is a local landmark and is scheduled for inspection.").level())
                .isEqualTo(SafetyTriage.Level.NONE);
    }

    /** A bridge mentioned without reported danger must not be promoted. */
    @Test
    void bridgeMentionWithoutDamageIsNotAHazard() {
        assertThat(SafetyTriage.assess(
                "The bridge was built in 1980 and carries the main road across the river.").level())
                .isEqualTo(SafetyTriage.Level.NONE);
    }

    /** A negated collapse statement cannot confirm an emergency on its own. */
    @Test
    void negatedCollapseLanguageIsNotConfirmed() {
        SafetyTriage.Assessment result = SafetyTriage.assess(
                "Engineers confirmed there is no risk of collapse in the damaged wall.");

        assertThat(result.level()).isNotEqualTo(SafetyTriage.Level.CONFIRMED);
    }

    /** Structural damage without imminent-collapse evidence goes to human review. */
    @Test
    void unconfirmedStructuralDamageIsUncertain() {
        SafetyTriage.Assessment result = SafetyTriage.assess(
                "There is a crack in the bridge railing and it needs repair.");

        assertThat(result.level()).isEqualTo(SafetyTriage.Level.UNCERTAIN);
        assertThat(result.kind()).isEqualTo(SafetyTriage.Kind.STRUCTURAL);
        assertThat(result.reason()).contains("human");
    }

    /** Scenario 7: ordinary billing text is not an electrical emergency. */
    @Test
    void ordinaryElectricityBillingTextIsNotAHazard() {
        assertThat(SafetyTriage.assess(
                "I live in Ward 4 and the current electricity bill for my house is wrong.").level())
                .isEqualTo(SafetyTriage.Level.NONE);
    }

    @Test
    void blankTextIsNotAHazard() {
        assertThat(SafetyTriage.assess(null).level()).isEqualTo(SafetyTriage.Level.NONE);
        assertThat(SafetyTriage.assess("   ").level()).isEqualTo(SafetyTriage.Level.NONE);
    }

    /** Scenario 5: an AI response that labels a confirmed hazard LOW is overridden. */
    @Test
    void confirmedHazardOverridesAnUnderstatedAiAnalysis() {
        AIAnalysisResult low = new AIAnalysisResult(Category.OTHER, "GENERAL_ISSUE",
                "Not specified", 2, Urgency.LOW, SafetyRisk.LOW, 0,
                "GENERAL_ADMINISTRATION",
                "Complaint recorded; details require manual review.",
                "Review the complaint.");

        AIAnalysisResult overridden = SafetyTriage.apply(low, SafetyTriage.assess(BRIDGE_TEXT));

        assertThat(overridden.getCategory()).isEqualTo(Category.PUBLIC_SAFETY);
        assertThat(overridden.getProblemType()).isEqualTo("STRUCTURAL_COLLAPSE_RISK");
        assertThat(overridden.getSeverity()).isEqualTo(10);
        assertThat(overridden.getUrgency()).isEqualTo(Urgency.CRITICAL);
        assertThat(overridden.getSafetyRisk()).isEqualTo(SafetyRisk.HIGH);
        assertThat(overridden.getDepartment()).isEqualTo("PUBLIC_SAFETY_DEPARTMENT");
        assertThat(overridden.getSafetyOverride()).isEqualTo(SafetyOverride.STRUCTURAL_COLLAPSE);
        assertThat(overridden.getSummary()).doesNotContainIgnoringCase("manual review");

        PriorityResult scored = priority.calculatePriority(overridden, 1);
        assertThat(scored.getScore()).isGreaterThanOrEqualTo(PriorityResult.CRITICAL_MIN);
        assertThat(scored.getLevel().name()).isEqualTo("CRITICAL");
    }

    /** The same inputs without the marker stay LOW: the floor is the only difference. */
    @Test
    void ordinaryLowAnalysisWithoutTheMarkerIsStillLow() {
        AIAnalysisResult low = new AIAnalysisResult(Category.OTHER, "GENERAL_ISSUE",
                "Not specified", 2, Urgency.LOW, SafetyRisk.LOW, 0,
                "GENERAL_ADMINISTRATION", "No specific issue identified.", "Review.");

        PriorityResult scored = priority.calculatePriority(low, 1);

        assertThat(scored.getScore()).isLessThan(PriorityResult.MEDIUM_MIN);
        assertThat(scored.getLevel().name()).isEqualTo("LOW");
    }

    /** Scenario 6: when the provider fails, the rule still supplies a critical result. */
    @Test
    void emergencyAnalysisFromTheRuleIsCriticalAndKeepsTheSubmittedLocation() {
        SafetyTriage.Assessment assessment = SafetyTriage.assess(BRIDGE_TEXT);
        AIAnalysisResult emergency = SafetyTriage.emergencyAnalysis(assessment, "River Road, Ward 6");

        assertThat(emergency.getCategory()).isEqualTo(Category.PUBLIC_SAFETY);
        assertThat(emergency.getLocation()).isEqualTo("River Road, Ward 6");
        assertThat(emergency.getSeverity()).isEqualTo(10);
        assertThat(emergency.getUrgency()).isEqualTo(Urgency.CRITICAL);
        assertThat(emergency.getSafetyRisk()).isEqualTo(SafetyRisk.HIGH);
        assertThat(emergency.getSafetyOverride()).isEqualTo(SafetyOverride.STRUCTURAL_COLLAPSE);
        assertThat(priority.calculatePriority(emergency, 1).getLevel().name()).isEqualTo("CRITICAL");
    }
}
