package com.publiccomplaint.ai;

import java.util.Locale;

/**
 * TEST/DEMO PROVIDER - NOT REAL AI (docs/05_AI_INTEGRATION.md section 26).
 *
 * <p>{@link MockAIProvider} returns predefined, realistic sample JSON so the
 * application can run without internet, API key, or quota. Its output is
 * <b>test data only</b>: it must never be presented as genuine AI analysis,
 * and it does not actually understand arbitrary complaints.</p>
 *
 * <p>Behavior is fully deterministic:
 *
 * <ul>
 *   <li>The input text is checked against a small set of documented scenarios
 *       (pothole, water shortage, exposed electricity, streetlight, garbage,
 *       fallen tree). The FIRST matching scenario wins, so the output depends
 *       only on the input, never on call order or time.</li>
 *   <li>No scenario matches: a fixed, clearly generic OTHER-category response
 *       is returned so downstream layers always receive parseable, valid
 *       JSON.</li>
 * </ul>
 *
 * <p>All values use the project's allowed enum domains (docs/05_AI_INTEGRATION.md
 * sections 6-9) so the response parser and priority engine can be tested
 * end to end. It performs no network calls and no I/O.</p>
 */
public class MockAIProvider implements AIProvider {

    @Override
    public String analyzeComplaint(String complaintText) throws AIException {
        if (complaintText == null || complaintText.trim().isEmpty()) {
            throw new AIException("MockAIProvider: complaint text must not be null or blank");
        }
        String text = complaintText.toLowerCase(Locale.ROOT);

        /* Safety first: a live conductor combined with a hazard cue (shock,
           water, fire, a fallen line, casualties) is an electrical emergency and
           must never be matched as a water-supply complaint just because the
           text also contains the word "water" ("the wire fell into the pond"). */
        if (matchesElectricalHazardScenario(text)) {
            return electricityJson();
        }
        if (matchesPotholeScenario(text)) {
            return potholeJson();
        }
        if (matchesWaterScenario(text)) {
            return waterJson();
        }
        if (matchesElectricityScenario(text)) {
            return electricityJson();
        }
        if (matchesStreetlightScenario(text)) {
            return streetlightJson();
        }
        if (matchesGarbageScenario(text)) {
            return garbageJson();
        }
        if (matchesTreeScenario(text)) {
            return treeJson();
        }
        return genericJson();
    }

    // ------------------------------------------------------------------
    // Scenario matching (simple keyword checks; deterministic order)
    // ------------------------------------------------------------------

    private static boolean matchesPotholeScenario(String text) {
        // "road" alone is too generic (e.g. "street light... road is dark"),
        // so it only signals a pothole when combined with "hole".
        return text.contains("pothole") || text.contains("pot hole")
                || text.contains("crashed")
                || (text.contains("road") && text.contains("hole"));
    }

    private static boolean matchesWaterScenario(String text) {
        return text.contains("water") || text.contains("tap") || text.contains("supply");
    }

    private static boolean matchesElectricityScenario(String text) {
        return text.contains("electric") || text.contains("power line")
                || text.contains("exposed wire") || text.contains("shock");
    }

    /**
     * Electrical hazard: an electrical conductor plus a danger cue. Evaluated
     * BEFORE the generic water/pothole scenarios, because "active electrical wire
     * fell into the pond water" is an electrical-safety emergency, not a
     * water-shortage report. The hints are deliberately narrow (an actual
     * conductor token), so a complaint that merely mentions a water supply keeps
     * its water classification.
     */
    private static boolean matchesElectricalHazardScenario(String text) {
        boolean conductor = text.contains("electric") || text.contains("power line")
                || text.contains("live wire") || text.contains("exposed wire")
                || text.contains("electric cable") || text.contains("overhead cable")
                || text.contains("high tension") || text.contains("high-tension");
        if (!conductor) {
            return false;
        }
        return text.contains("shock") || text.contains("electrocut")
                || text.contains("current") || text.contains("live")
                || text.contains("fallen") || text.contains("fell")
                || text.contains("exposed") || text.contains("spark")
                || text.contains("fire") || text.contains("water")
                || text.contains("pond") || text.contains("drown")
                || text.contains("died") || text.contains("dead")
                || text.contains("casualt");
    }

    private static boolean matchesStreetlightScenario(String text) {
        return text.contains("streetlight") || text.contains("street light")
                || text.contains("lamp") || text.contains("dark");
    }

    private static boolean matchesGarbageScenario(String text) {
        return text.contains("garbage") || text.contains("waste") || text.contains("trash");
    }

    private static boolean matchesTreeScenario(String text) {
        return text.contains("tree") || text.contains("branch");
    }

    // ------------------------------------------------------------------
    // Predefined responses (test data, not real analysis)
    // ------------------------------------------------------------------

    private static String potholeJson() {
        return "{\n"
                + "  \"category\": \"ROAD\",\n"
                + "  \"problem_type\": \"POTHOLE\",\n"
                + "  \"location\": \"College Main Gate\",\n"
                + "  \"severity\": 8,\n"
                + "  \"urgency\": \"HIGH\",\n"
                + "  \"safety_risk\": \"HIGH\",\n"
                + "  \"affected_people\": 50,\n"
                + "  \"department\": \"ROAD_DEPARTMENT\",\n"
                + "  \"summary\": \"Large pothole near the college gate creating a road safety risk.\",\n"
                + "  \"suggested_action\": \"Inspect and repair the pothole.\"\n"
                + "}";
    }

    private static String waterJson() {
        return "{\n"
                + "  \"category\": \"WATER\",\n"
                + "  \"problem_type\": \"WATER_SHORTAGE\",\n"
                + "  \"location\": \"Hostel Block B\",\n"
                + "  \"severity\": 7,\n"
                + "  \"urgency\": \"HIGH\",\n"
                + "  \"safety_risk\": \"MEDIUM\",\n"
                + "  \"affected_people\": 200,\n"
                + "  \"department\": \"WATER_DEPARTMENT\",\n"
                + "  \"summary\": \"Water shortage affecting the hostel block.\",\n"
                + "  \"suggested_action\": \"Restore supply and inspect the pipeline.\"\n"
                + "}";
    }

    private static String electricityJson() {
        return "{\n"
                + "  \"category\": \"ELECTRICITY\",\n"
                + "  \"problem_type\": \"EXPOSED_WIRING\",\n"
                + "  \"location\": \"Main Road Junction\",\n"
                + "  \"severity\": 9,\n"
                + "  \"urgency\": \"CRITICAL\",\n"
                + "  \"safety_risk\": \"HIGH\",\n"
                + "  \"affected_people\": 100,\n"
                + "  \"department\": \"ELECTRICITY_DEPARTMENT\",\n"
                + "  \"summary\": \"Exposed electrical wiring posing a shock hazard.\",\n"
                + "  \"suggested_action\": \"Inspect the exposed electrical line and isolate the hazard immediately.\"\n"
                + "}";
    }

    private static String streetlightJson() {
        return "{\n"
                + "  \"category\": \"STREETLIGHT\",\n"
                + "  \"problem_type\": \"BROKEN_LIGHT\",\n"
                + "  \"location\": \"Park Road\",\n"
                + "  \"severity\": 5,\n"
                + "  \"urgency\": \"MEDIUM\",\n"
                + "  \"safety_risk\": \"MEDIUM\",\n"
                + "  \"affected_people\": 30,\n"
                + "  \"department\": \"ELECTRICAL_DEPARTMENT\",\n"
                + "  \"summary\": \"Streetlight not working, leaving the road dark at night.\",\n"
                + "  \"suggested_action\": \"Repair the streetlight fixture.\"\n"
                + "}";
    }

    private static String garbageJson() {
        return "{\n"
                + "  \"category\": \"WASTE\",\n"
                + "  \"problem_type\": \"UNCOLLECTED_GARBAGE\",\n"
                + "  \"location\": \"Market Street\",\n"
                + "  \"severity\": 6,\n"
                + "  \"urgency\": \"MEDIUM\",\n"
                + "  \"safety_risk\": \"MEDIUM\",\n"
                + "  \"affected_people\": 80,\n"
                + "  \"department\": \"WASTE_DEPARTMENT\",\n"
                + "  \"summary\": \"Garbage not collected for several days.\",\n"
                + "  \"suggested_action\": \"Schedule waste collection for the area.\"\n"
                + "}";
    }

    private static String treeJson() {
        return "{\n"
                + "  \"category\": \"PARK\",\n"
                + "  \"problem_type\": \"FALLEN_TREE\",\n"
                + "  \"location\": \"College Park\",\n"
                + "  \"severity\": 7,\n"
                + "  \"urgency\": \"HIGH\",\n"
                + "  \"safety_risk\": \"HIGH\",\n"
                + "  \"affected_people\": 20,\n"
                + "  \"department\": \"PARK_DEPARTMENT\",\n"
                + "  \"summary\": \"Fallen tree blocking the park pathway.\",\n"
                + "  \"suggested_action\": \"Remove the fallen tree and clear the pathway.\"\n"
                + "}";
    }

    private static String genericJson() {
        return "{\n"
                + "  \"category\": \"OTHER\",\n"
                + "  \"problem_type\": \"GENERAL_ISSUE\",\n"
                + "  \"location\": \"Not specified\",\n"
                + "  \"severity\": 4,\n"
                + "  \"urgency\": \"LOW\",\n"
                + "  \"safety_risk\": \"LOW\",\n"
                + "  \"affected_people\": 0,\n"
                + "  \"department\": \"GENERAL_ADMINISTRATION\",\n"
                + "  \"summary\": \"No specific municipal issue was identified from the complaint text.\",\n"
                + "  \"suggested_action\": \"Route the complaint to the relevant office after review.\"\n"
                + "}";
    }
}
