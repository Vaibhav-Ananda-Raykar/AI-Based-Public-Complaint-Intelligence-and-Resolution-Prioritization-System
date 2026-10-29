package com.publiccomplaint.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.service.DepartmentAssigner;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for the CMP-0902 defect: a report about a live electrical
 * wire in pond water was classified as "Water shortage affecting the hostel
 * block." by the keyword mock, and nothing checked that the response was about
 * the complaint.
 *
 * <p>Covers scenario A (electrical hazard), scenario B (water shortage) and
 * scenario F (contradictory AI output) of the repair brief.</p>
 */
class AIAnalysisGuardTests {

    /** The exact citizen text from CMP-0902 (kept verbatim as the fixture). */
    private static final String ELECTRICAL_HAZARD_TEXT =
            "Near the alum area in pond there is one electrical wire of active current spell "
                    + "down in water and there fishes in the pond died because of shock of current";

    private static final String WATER_SHORTAGE_TEXT =
            "No water supply in the hostel block for three days; the tank is empty.";

    private final AIAnalyzer analyzer = new AIAnalyzer(new MockAIProvider(), new AIResponseParser());
    private final DepartmentAssigner departments = new DepartmentAssigner();

    /** The canned water response that was wrongly stored for CMP-0902. */
    private static AIAnalysisResult hostelWaterAnalysis() {
        return new AIAnalysisResult(Category.WATER, "WATER_SHORTAGE", "Hostel Block B",
                7, Urgency.HIGH, SafetyRisk.MEDIUM, 200, "WATER_DEPARTMENT",
                "Water shortage affecting the hostel block.",
                "Restore supply and inspect the pipeline.");
    }

    // ------------------------------------------------------------- scenario A

    @Test
    void electricalHazardIsClassifiedAsElectricityAndRoutedToTheElectricalDepartment() throws Exception {
        AIAnalysisResult result = analyzer.analyze(ELECTRICAL_HAZARD_TEXT);

        assertThat(result.getCategory()).isEqualTo(Category.ELECTRICITY);
        assertThat(result.getSummary()).doesNotContainIgnoringCase("water shortage");
        assertThat(result.getSuggestedAction()).isNotBlank();
        /* The deterministic router maps ELECTRICITY to the electrical department. */
        assertThat(departments.resolveDepartment(result)).isEqualTo("ELECTRICAL_DEPARTMENT");
        /* A live conductor in water is at least HIGH urgency and HIGH safety risk. */
        assertThat(result.getUrgency()).isIn(Urgency.HIGH, Urgency.CRITICAL);
        assertThat(result.getSafetyRisk()).isEqualTo(SafetyRisk.HIGH);
    }

    @Test
    void hazardDetectionIgnoresPlainWaterComplaints() {
        assertThat(AIAnalysisGuard.describesElectricalHazard(WATER_SHORTAGE_TEXT)).isFalse();
        assertThat(AIAnalysisGuard.describesElectricalHazard(
                "The water pipeline is leaking near the market.")).isFalse();
        assertThat(AIAnalysisGuard.describesElectricalHazard(ELECTRICAL_HAZARD_TEXT)).isTrue();
        assertThat(AIAnalysisGuard.describesElectricalHazard(
                "A live wire fell on the footpath and people are getting shocks.")).isTrue();
        assertThat(AIAnalysisGuard.describesElectricalHazard("")).isFalse();
        assertThat(AIAnalysisGuard.describesElectricalHazard(null)).isFalse();
    }

    // ------------------------------------------------------------- scenario B

    @Test
    void waterShortageStaysAWaterComplaint() throws Exception {
        AIAnalysisResult result = analyzer.analyze(WATER_SHORTAGE_TEXT);

        assertThat(result.getCategory()).isEqualTo(Category.WATER);
        assertThat(departments.resolveDepartment(result)).isEqualTo("WATER_DEPARTMENT");
        assertThat(result.getCategory()).isNotEqualTo(Category.ELECTRICITY);
    }

    // ------------------------------------------------------------- scenario F

    @Test
    void waterShortageAnalysisForAnElectricalHazardIsRejected() {
        assertThatThrownBy(() -> AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, hostelWaterAnalysis()))
                .isInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("electrical hazard")
                .hasMessageContaining("WATER");
    }

    @Test
    void waterShortageSummaryIsRejectedEvenWhenTheCategorySaysElectricity() {
        AIAnalysisResult mixed = new AIAnalysisResult(Category.ELECTRICITY, "WATER_SHORTAGE",
                "Hostel Block B", 9, Urgency.CRITICAL, SafetyRisk.HIGH, 10,
                "ELECTRICAL_DEPARTMENT", "Water shortage affecting the hostel block.",
                "Restore supply.");

        assertThatThrownBy(() -> AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, mixed))
                .isInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("water shortage");
    }

    @Test
    void understatedUrgencyOrSafetyForAHazardIsRejected() {
        AIAnalysisResult understated = new AIAnalysisResult(Category.ELECTRICITY, "EXPOSED_WIRING",
                "Pond", 9, Urgency.LOW, SafetyRisk.HIGH, 10, "ELECTRICAL_DEPARTMENT",
                "Exposed electrical wiring posing a shock hazard.", "Inspect the line.");

        assertThatThrownBy(() -> AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, understated))
                .isInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("understates");

        AIAnalysisResult lowSafety = new AIAnalysisResult(Category.ELECTRICITY, "EXPOSED_WIRING",
                "Pond", 9, Urgency.CRITICAL, SafetyRisk.LOW, 10, "ELECTRICAL_DEPARTMENT",
                "Exposed electrical wiring posing a shock hazard.", "Inspect the line.");

        assertThatThrownBy(() -> AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, lowSafety))
                .isInstanceOf(AIConsistencyException.class);
    }

    @Test
    void streetlightAnalysisForAHazardIsRejected() {
        /* A full but unrelated streetlight response passes the schema check and
           carries the electrical department; the guard must still refuse it. */
        AIAnalysisResult streetlight = new AIAnalysisResult(Category.STREETLIGHT,
                "BROKEN_LIGHT", "Park Road", 5, Urgency.MEDIUM, SafetyRisk.MEDIUM, 30,
                "ELECTRICAL_DEPARTMENT",
                "Streetlight not working, leaving the road dark at night.",
                "Repair the streetlight fixture.");

        assertThatThrownBy(() -> AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, streetlight))
                .isInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("electrical hazard")
                .hasMessageContaining("STREETLIGHT");
    }

    @Test
    void mediumUrgencyOrSafetyUnderstatesAHazard() {
        AIAnalysisResult medium = new AIAnalysisResult(Category.ELECTRICITY, "EXPOSED_WIRING",
                "Pond", 7, Urgency.MEDIUM, SafetyRisk.HIGH, 10, "ELECTRICAL_DEPARTMENT",
                "Exposed electrical wiring posing a shock hazard.", "Inspect the line.");

        assertThatThrownBy(() -> AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, medium))
                .isInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("understates");

        AIAnalysisResult mediumSafety = new AIAnalysisResult(Category.ELECTRICITY,
                "EXPOSED_WIRING", "Pond", 7, Urgency.CRITICAL, SafetyRisk.MEDIUM, 10,
                "ELECTRICAL_DEPARTMENT",
                "Exposed electrical wiring posing a shock hazard.", "Inspect the line.");

        assertThatThrownBy(() -> AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, mediumSafety))
                .isInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("understates");
    }

    @Test
    void routineElectricityWordingIsNotMistakenForAHazard() {
        /* "live" and "current" are ordinary words in a billing complaint; only an
           explicit danger phrase may promote electricity to an emergency. */
        assertThat(AIAnalysisGuard.describesElectricalHazard(
                "I live in Ward 4 and the current electricity bill for my house is wrong."))
                .isFalse();
        assertThat(AIAnalysisGuard.describesElectricalHazard(
                "The electricity supply has been cut for two days; the current bill was paid."))
                .isFalse();
    }

    @Test
    void consistentElectricalAnalysisIsAcceptedUnchanged() throws Exception {
        AIAnalysisResult result = analyzer.analyze(ELECTRICAL_HAZARD_TEXT);

        assertThat(AIAnalysisGuard.validate(ELECTRICAL_HAZARD_TEXT, result)).isSameAs(result);
    }

    @Test
    void nonHazardComplaintsAreNotConstrainedByTheElectricalRule() throws Exception {
        AIAnalysisResult water = hostelWaterAnalysis();

        assertThat(AIAnalysisGuard.validate(WATER_SHORTAGE_TEXT, water)).isSameAs(water);
    }

    // ------------------------------------------------------------- wiring

    @Test
    void analyzerRejectsAProviderThatReturnsTheWaterShortageResponseForAHazard() throws Exception {
        /* The exact response the mock produced for CMP-0902, served for a hazard
           text: the parser accepts it (valid JSON), the guard must not. */
        String waterJson = new MockAIProvider().analyzeComplaint("no water supply in the hostel");
        AIProvider contradictory = text -> waterJson;
        AIAnalyzer guarded = new AIAnalyzer(contradictory, new AIResponseParser());

        assertThatThrownBy(() -> guarded.analyze(ELECTRICAL_HAZARD_TEXT))
                .isInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("electrical hazard");
    }

    @Test
    void analyzerStillPropagatesProviderFailures() {
        AIProvider failing = text -> {
            throw new AIException("AI service is temporarily unavailable.");
        };
        AIAnalyzer guarded = new AIAnalyzer(failing, new AIResponseParser());

        assertThatThrownBy(() -> guarded.analyze(ELECTRICAL_HAZARD_TEXT))
                .isInstanceOf(AIException.class)
                .isNotInstanceOf(AIConsistencyException.class)
                .hasMessageContaining("unavailable");
    }

    // ------------------------------------------------------------- location

    @Test
    void cannedAiLocationIsReplacedByTheSubmittedLocationWhenTheTextDoesNotMentionIt() throws Exception {
        AIAnalysisResult result = analyzer.analyze(ELECTRICAL_HAZARD_TEXT);
        assertThat(result.getLocation()).isEqualTo("Main Road Junction");

        AIAnalysisResult grounded = AIAnalysisGuard.withTrustedLocation(
                ELECTRICAL_HAZARD_TEXT, result, "slum area, main road");

        assertThat(grounded.getLocation()).isEqualTo("slum area, main road");
        /* Only the location changes; the rest of the validated analysis is intact. */
        assertThat(grounded.getCategory()).isEqualTo(Category.ELECTRICITY);
        assertThat(grounded.getSummary()).isEqualTo(result.getSummary());
    }

    @Test
    void aiLocationMentionedInTheTextIsKept() throws Exception {
        AIAnalysisResult result = analyzer.analyze(
                "A large pothole has formed near the College Main Gate and bikes are crashing.");

        AIAnalysisResult kept = AIAnalysisGuard.withTrustedLocation(
                "A large pothole has formed near the College Main Gate and bikes are crashing.",
                result, "Ward 4");

        assertThat(kept.getLocation()).isEqualTo("College Main Gate");
    }

    @Test
    void noLocationAnywhereBecomesNotSpecifiedInsteadOfAnInventedPlace() throws Exception {
        AIAnalysisResult result = analyzer.analyze(ELECTRICAL_HAZARD_TEXT);

        AIAnalysisResult grounded = AIAnalysisGuard.withTrustedLocation(
                ELECTRICAL_HAZARD_TEXT, result, "   ");

        assertThat(grounded.getLocation()).isEqualTo("Not specified");
    }
}
