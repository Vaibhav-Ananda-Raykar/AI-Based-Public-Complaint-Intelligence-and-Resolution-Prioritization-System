package com.publiccomplaint.ai;

/**
 * Minimal verification harness for the Module 6 MockAIProvider.
 *
 * <p>Verifies the documented chain (module spec / docs/05_AI_INTEGRATION.md
 * section 26): AIProvider reference -> MockAIProvider implementation -> JSON
 * result. Also checks determinism, the 10 required JSON fields, and that every
 * value stays inside the project's allowed enum domains.</p>
 *
 * <p>JSON is checked with simple string extraction; no JSON library is added
 * merely for tests (docs/07_PROJECT_RULES.md rule 40).</p>
 *
 * <p>Plain-Java main class, no test framework.</p>
 */
public class MockAIProviderSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    private static final String[] ALLOWED_CATEGORIES = {
            "ROAD", "WATER", "ELECTRICITY", "WASTE", "DRAINAGE",
            "STREETLIGHT", "TRAFFIC", "PUBLIC_SAFETY", "PARK", "OTHER"
    };
    private static final String[] ALLOWED_URGENCY = {"LOW", "MEDIUM", "HIGH", "CRITICAL"};
    private static final String[] ALLOWED_SAFETY = {"LOW", "MEDIUM", "HIGH"};

    private static final String[] REQUIRED_FIELDS = {
            "category", "problem_type", "location", "severity", "urgency",
            "safety_risk", "affected_people", "department", "summary", "suggested_action"
    };

    public static void main(String[] args) throws Exception {
        // Program against the abstraction, not the concrete class
        AIProvider provider = new MockAIProvider();

        // -------------------------------------------------------------
        // The complaint example from the module specification
        // -------------------------------------------------------------
        String specComplaint =
                "There is a huge pothole near the college gate and two bikes almost crashed yesterday.";
        String potholeJson = provider.analyzeComplaint(specComplaint);

        for (String field : REQUIRED_FIELDS) {
            check("pothole response contains '" + field + "'", jsonValue(potholeJson, field) != null);
        }
        check("category ROAD", "ROAD".equals(jsonValue(potholeJson, "category")));
        check("problem_type POTHOLE", "POTHOLE".equals(jsonValue(potholeJson, "problem_type")));
        check("location extracted", "College Main Gate".equals(jsonValue(potholeJson, "location")));
        check("severity 8", "8".equals(jsonValue(potholeJson, "severity")));
        check("urgency HIGH", "HIGH".equals(jsonValue(potholeJson, "urgency")));
        check("safety_risk HIGH", "HIGH".equals(jsonValue(potholeJson, "safety_risk")));
        check("affected_people 50", "50".equals(jsonValue(potholeJson, "affected_people")));
        check("department ROAD_DEPARTMENT", "ROAD_DEPARTMENT".equals(jsonValue(potholeJson, "department")));
        check("summary present and non-empty", !jsonValue(potholeJson, "summary").isBlank());
        check("suggested_action present and non-empty", !jsonValue(potholeJson, "suggested_action").isBlank());

        // -------------------------------------------------------------
        // Determinism: same input -> identical output; call order irrelevant
        // -------------------------------------------------------------
        check("deterministic: same input twice",
                potholeJson.equals(provider.analyzeComplaint(specComplaint)));
        String afterOthers = provider.analyzeComplaint(specComplaint);
        provider.analyzeComplaint("Water tap is broken in the hostel");
        provider.analyzeComplaint("Garbage on the street corner");
        check("deterministic: unaffected by other calls",
                afterOthers.equals(provider.analyzeComplaint(specComplaint)));

        // -------------------------------------------------------------
        // Every predefined scenario: full field set + allowed enum domains
        // -------------------------------------------------------------
        String[][] scenarios = {
                {"the road has a deep pothole near the gate", "ROAD", "ROAD_DEPARTMENT"},
                {"no water supply in hostel block b", "WATER", "WATER_DEPARTMENT"},
                {"exposed wire on the electric pole is dangerous", "ELECTRICITY", "ELECTRICITY_DEPARTMENT"},
                {"the street light is not working, road is dark", "STREETLIGHT", "ELECTRICAL_DEPARTMENT"},
                {"garbage not collected on market street", "WASTE", "WASTE_DEPARTMENT"},
                {"a fallen tree blocks the college park path", "PARK", "PARK_DEPARTMENT"},
                {"something unusual happened near the canteen", "OTHER", "GENERAL_ADMINISTRATION"}
        };
        for (String[] scenario : scenarios) {
            String json = provider.analyzeComplaint(scenario[0]);
            checkScenario(scenario[0], json, scenario[1], scenario[2]);
        }

        // Streetlight maps to ELECTRICAL_DEPARTMENT (docs/05 section 12), not STREETLIGHT_DEPARTMENT
        String streetlightJson = provider.analyzeComplaint("street lamp broken near the park");
        check("streetlight -> ELECTRICAL_DEPARTMENT",
                "ELECTRICAL_DEPARTMENT".equals(jsonValue(streetlightJson, "department")));

        // -------------------------------------------------------------
        // Enum domains: parse all scenario outputs and validate
        // -------------------------------------------------------------
        for (String[] scenario : scenarios) {
            String json = provider.analyzeComplaint(scenario[0]);
            String label = jsonValue(json, "category");
            checkEnumDomain(label + " category", jsonValue(json, "category"), ALLOWED_CATEGORIES);
            checkEnumDomain(label + " urgency", jsonValue(json, "urgency"), ALLOWED_URGENCY);
            checkEnumDomain(label + " safety_risk", jsonValue(json, "safety_risk"), ALLOWED_SAFETY);
            int severity = Integer.parseInt(jsonValue(json, "severity"));
            check(label + " severity 1-10", severity >= 1 && severity <= 10);
            int people = Integer.parseInt(jsonValue(json, "affected_people"));
            check(label + " affected_people >= 0", people >= 0);
        }

        // -------------------------------------------------------------
        // Invalid input: null/blank rejected with AIException
        // -------------------------------------------------------------
        expectRejected("null complaint rejected", () -> provider.analyzeComplaint(null));
        expectRejected("blank complaint rejected", () -> provider.analyzeComplaint("   "));

        // -------------------------------------------------------------
        // No network: mock never throws AIException for valid input
        // (proves usable offline / without API key)
        // -------------------------------------------------------------
        boolean allValid = true;
        for (String[] scenario : scenarios) {
            if (provider.analyzeComplaint(scenario[0]) == null) {
                allValid = false;
            }
        }
        check("all scenarios return offline without API key", allValid);

        System.out.println();
        System.out.println("MockAIProvider smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void checkScenario(String input, String json, String expectedCategory, String expectedDepartment) {
        check("'" + input + "' -> category " + expectedCategory,
                expectedCategory.equals(jsonValue(json, "category")));
        check("'" + input + "' -> department " + expectedDepartment,
                expectedDepartment.equals(jsonValue(json, "department")));
    }

    private static void checkEnumDomain(String label, String value, String[] domain) {
        boolean found = false;
        for (String allowed : domain) {
            if (allowed.equals(value)) {
                found = true;
            }
        }
        check(label + " in allowed domain", found);
    }

    /** Extracts a top-level string or numeric value for {@code key}; null if absent. */
    private static String jsonValue(String json, String key) {
        String needle = "\"" + key + "\"";
        int k = json.indexOf(needle);
        if (k < 0) {
            return null;
        }
        int colon = json.indexOf(':', k + needle.length());
        if (colon < 0) {
            return null;
        }
        int start = colon + 1;
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) {
            start++;
        }
        if (start < json.length() && json.charAt(start) == '"') {
            int end = json.indexOf('"', start + 1);
            return end < 0 ? null : json.substring(start + 1, end);
        }
        int end = start;
        while (end < json.length() && "-0123456789".indexOf(json.charAt(end)) >= 0) {
            end++;
        }
        return end > start ? json.substring(start, end) : null;
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void expectRejected(String label, ThrowingRunnable action) {
        try {
            action.run();
            check(label + " (expected AIException, got none)", false);
        } catch (AIException expected) {
            check(label, true);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    private static void check(String label, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }
}
