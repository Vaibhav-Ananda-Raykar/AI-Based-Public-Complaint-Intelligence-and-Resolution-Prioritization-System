package com.publiccomplaint.ai;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.priority.PriorityStrategy;
import com.publiccomplaint.priority.RuleBasedPriority;

/**
 * Minimal verification harness for the AIAnalyzer (Module 8, docs/03_SDD.md
 * section 14).
 *
 * <p>Verifies the documented chain with the MockAIProvider:
 * complaint -> provider -> JSON -> parser -> AIAnalysisResult, plus the
 * constructor-injection contract and error propagation.</p>
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class AIAnalyzerSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        AIResponseParser parser = new AIResponseParser();

        // -------------------------------------------------------------
        // End-to-end chain with MockAIProvider (module requirement)
        // -------------------------------------------------------------
        AIAnalyzer analyzer = new AIAnalyzer(new MockAIProvider(), parser);

        AIAnalysisResult pothole = analyzer.analyze(
                "There is a huge pothole near the college gate and two bikes almost crashed yesterday.");
        check("chain result: category ROAD", pothole.getCategory() == Category.ROAD);
        check("chain result: problem_type POTHOLE", "POTHOLE".equals(pothole.getProblemType()));
        check("chain result: location", "College Main Gate".equals(pothole.getLocation()));
        check("chain result: severity 8", pothole.getSeverity() == 8);
        check("chain result: urgency HIGH", pothole.getUrgency() == Urgency.HIGH);
        check("chain result: safety_risk HIGH", pothole.getSafetyRisk() == SafetyRisk.HIGH);
        check("chain result: affected_people 50", pothole.getAffectedPeople() == 50);
        check("chain result: department ROAD_DEPARTMENT", "ROAD_DEPARTMENT".equals(pothole.getDepartment()));
        check("chain result: summary non-empty", !pothole.getSummary().isEmpty());
        check("chain result: suggested_action non-empty", !pothole.getSuggestedAction().isEmpty());

        // deterministic: identical complaint -> identical result fields
        AIAnalysisResult potholeAgain = analyzer.analyze(
                "There is a huge pothole near the college gate and two bikes almost crashed yesterday.");
        check("deterministic analysis", potholeAgain.toString().equals(pothole.toString()));

        // other scenarios through the same chain
        AIAnalysisResult water = analyzer.analyze("No water supply in hostel block B for three days.");
        check("water scenario through chain", water.getCategory() == Category.WATER);
        AIAnalysisResult unknown = analyzer.analyze("Something strange happened near the canteen.");
        check("unknown complaint falls back to OTHER", unknown.getCategory() == Category.OTHER);

        // -------------------------------------------------------------
        // Injection contract: analyzer works with ANY provider
        // (no provider is hard-coded inside AIAnalyzer)
        // -------------------------------------------------------------
        AIProvider canned = complaintText -> "{\n"
                + "  \"category\": \"DRAINAGE\",\n"
                + "  \"problem_type\": \"BLOCKED_DRAIN\",\n"
                + "  \"location\": \"North Street\",\n"
                + "  \"severity\": 6,\n"
                + "  \"urgency\": \"MEDIUM\",\n"
                + "  \"safety_risk\": \"MEDIUM\",\n"
                + "  \"affected_people\": 40,\n"
                + "  \"department\": \"DRAINAGE_DEPARTMENT\",\n"
                + "  \"summary\": \"Blocked drain flooding the street.\",\n"
                + "  \"suggested_action\": \"Clear the drain blockage.\"\n"
                + "}";
        AIAnalysisResult drainage = new AIAnalyzer(canned, parser).analyze("Water is flooding North Street.");
        check("custom provider works through analyzer", drainage.getCategory() == Category.DRAINAGE);
        check("custom provider result severity 6", drainage.getSeverity() == 6);

        // -------------------------------------------------------------
        // Error propagation: parser rejections surface as AIException
        // -------------------------------------------------------------
        AIProvider malformed = complaintText -> "{ not valid json";
        AIAnalyzer malformedAnalyzer = new AIAnalyzer(malformed, parser);
        expectRejected("malformed provider response propagates",
                () -> malformedAnalyzer.analyze("any complaint"));

        AIProvider missingField = complaintText -> "{\"category\": \"ROAD\"}";
        expectRejected("missing-field response propagates",
                () -> new AIAnalyzer(missingField, parser).analyze("any complaint"));

        AIProvider emptyResponse = complaintText -> "   ";
        expectRejected("empty provider response propagates",
                () -> new AIAnalyzer(emptyResponse, parser).analyze("any complaint"));

        // provider failure surfaces unchanged (message and cause)
        AIProvider failing = complaintText -> {
            throw new AIException("AI service unavailable", new RuntimeException("connection reset"));
        };
        boolean propagated = false;
        try {
            new AIAnalyzer(failing, parser).analyze("any complaint");
        } catch (AIException e) {
            propagated = "AI service unavailable".equals(e.getMessage())
                    && e.getCause() instanceof RuntimeException;
        }
        check("provider AIException propagates with cause", propagated);

        // invalid complaint text is rejected before the provider is called
        boolean[] providerCalled = {false};
        AIProvider spy = complaintText -> {
            providerCalled[0] = true;
            return "{}";
        };
        AIAnalyzer spyAnalyzer = new AIAnalyzer(spy, parser);
        expectRejected("null complaint rejected before provider call",
                () -> spyAnalyzer.analyze(null));
        expectRejected("blank complaint rejected before provider call",
                () -> spyAnalyzer.analyze("   "));
        check("provider never contacted for invalid input", !providerCalled[0]);

        // -------------------------------------------------------------
        // Construction guards: null dependencies rejected
        // -------------------------------------------------------------
        expectIllegal("null provider rejected", () -> new AIAnalyzer(null, parser));
        expectIllegal("null parser rejected", () -> new AIAnalyzer(new MockAIProvider(), null));

        // -------------------------------------------------------------
        // Composition: analyzer output feeds the priority engine cleanly
        // (priority is calculated OUTSIDE the analyzer, as required)
        // -------------------------------------------------------------
        PriorityStrategy strategy = new RuleBasedPriority();
        PriorityResult priority = strategy.calculatePriority(pothole);
        check("analyzer output usable by priority engine", priority.getScore() > 0 && priority.getLevel() != null);
        check("pothole priority lands in HIGH band (score 64)", priority.getScore() == 64);

        System.out.println();
        System.out.println("AIAnalyzer smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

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

    private static void expectIllegal(String label, ThrowingRunnable action) {
        try {
            action.run();
            check(label + " (expected IllegalArgumentException, got none)", false);
        } catch (IllegalArgumentException expected) {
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
