package com.publiccomplaint.ai;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;

/**
 * Minimal verification harness for the AIResponseParser (docs/06_TDD.md
 * sections TC-010..TC-018, Module 7 spec cases 1-10).
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class AIResponseParserSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        AIResponseParser parser = new AIResponseParser();

        // -------------------------------------------------------------
        // TC-010 / case 1: valid JSON parses into a correct result
        // -------------------------------------------------------------
        AIAnalysisResult valid = parser.parse(baseJson());
        check("category ROAD", valid.getCategory() == Category.ROAD);
        check("problem_type POTHOLE", "POTHOLE".equals(valid.getProblemType()));
        check("location trimmed", "College Gate".equals(valid.getLocation()));
        check("severity 8", valid.getSeverity() == 8);
        check("urgency HIGH", valid.getUrgency() == Urgency.HIGH);
        check("safety_risk HIGH", valid.getSafetyRisk() == SafetyRisk.HIGH);
        check("affected_people 50", valid.getAffectedPeople() == 50);
        check("department ROAD_DEPARTMENT", "ROAD_DEPARTMENT".equals(valid.getDepartment()));
        check("summary preserved", "Large pothole near the college gate.".equals(valid.getSummary()));
        check("suggested_action preserved", "Inspect and repair the pothole.".equals(valid.getSuggestedAction()));

        // boundary severities are accepted (1 and 10)
        check("severity 1 accepted", parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": 1")).getSeverity() == 1);
        check("severity 10 accepted", parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": 10")).getSeverity() == 10);

        // case-insensitive enum interpretation (safe lookup, still validated)
        AIAnalysisResult relaxed = parser.parse(replace(baseJson(), "\"category\": \"ROAD\"", "\"category\": \"road\""));
        check("case-insensitive category", relaxed.getCategory() == Category.ROAD);

        // unknown extra fields are ignored, valid data still accepted
        check("extra unknown fields ignored",
                parser.parse(replace(baseJson(), "\"summary\":",
                        "\"model\": \"test-model\",\n  \"confidence\": 0.9,\n  \"summary\":")) != null);

        // -------------------------------------------------------------
        // Case 2 / TC-017: malformed JSON rejected (no crash)
        // -------------------------------------------------------------
        expectRejected("malformed JSON rejected", () -> parser.parse("{ category: ROAD"));
        expectRejected("truncated JSON rejected", () -> parser.parse("{\"category\": \"ROAD\", "));
        expectRejected("non-object JSON (array) rejected", () -> parser.parse("[1,2,3]"));
        expectRejected("non-object JSON (string) rejected", () -> parser.parse("\"hello\""));
        expectRejected("markdown-fenced JSON rejected",
                () -> parser.parse("```json\n" + baseJson() + "\n```"));
        expectRejected("empty response rejected (TC-018)", () -> parser.parse(""));
        expectRejected("blank response rejected", () -> parser.parse("   \n  "));
        expectRejected("null response rejected", () -> parser.parse(null));

        // -------------------------------------------------------------
        // Case 3 / TC-011: missing required field rejected
        // -------------------------------------------------------------
        expectRejected("missing severity rejected", () -> parser.parse(removeLine(baseJson(), "\"severity\": 8,")));
        expectRejected("missing category rejected", () -> parser.parse(removeLine(baseJson(), "\"category\": \"ROAD\",")));
        expectRejected("missing suggested_action rejected",
                () -> parser.parse(removeLine(baseJson(), "\"suggested_action\": \"Inspect and repair the pothole.\"")));

        // -------------------------------------------------------------
        // Case 4 / TC-014: invalid category rejected (no invented defaults)
        // -------------------------------------------------------------
        expectRejected("category FOOD rejected", () -> parser.parse(replace(baseJson(), "\"category\": \"ROAD\"", "\"category\": \"FOOD\"")));
        expectRejected("empty category rejected", () -> parser.parse(replace(baseJson(), "\"category\": \"ROAD\"", "\"category\": \"\"")));

        // -------------------------------------------------------------
        // Cases 5-6 / TC-012: severity outside 1-10 rejected
        // -------------------------------------------------------------
        expectRejected("severity 0 rejected", () -> parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": 0")));
        expectRejected("severity 11 rejected", () -> parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": 11")));
        expectRejected("severity 15 rejected", () -> parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": 15")));
        expectRejected("severity -3 rejected", () -> parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": -3")));

        // -------------------------------------------------------------
        // TC-013: wrong severity type rejected (no coercion)
        // -------------------------------------------------------------
        expectRejected("severity as string rejected", () -> parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": \"HIGH\"")));
        expectRejected("decimal severity rejected", () -> parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": 8.5")));

        // -------------------------------------------------------------
        // Case 7: negative affected people rejected
        // -------------------------------------------------------------
        expectRejected("affected_people -1 rejected",
                () -> parser.parse(replace(baseJson(), "\"affected_people\": 50", "\"affected_people\": -1")));
        expectRejected("affected_people as string rejected",
                () -> parser.parse(replace(baseJson(), "\"affected_people\": 50", "\"affected_people\": \"50\"")));

        // -------------------------------------------------------------
        // Cases 8-9 / TC-015, TC-016: invalid enum values rejected
        // -------------------------------------------------------------
        expectRejected("urgency VERY_HIGH rejected",
                () -> parser.parse(replace(baseJson(), "\"urgency\": \"HIGH\"", "\"urgency\": \"VERY_HIGH\"")));
        expectRejected("urgency lowercase typo rejected",
                () -> parser.parse(replace(baseJson(), "\"urgency\": \"HIGH\"", "\"urgency\": \"URGENT\"")));
        expectRejected("safety_risk EXTREME rejected",
                () -> parser.parse(replace(baseJson(), "\"safety_risk\": \"HIGH\"", "\"safety_risk\": \"EXTREME\"")));

        // -------------------------------------------------------------
        // Case 10: empty summary / empty suggested action rejected
        // -------------------------------------------------------------
        expectRejected("empty summary rejected",
                () -> parser.parse(replace(baseJson(), "Large pothole near the college gate.", "")));
        expectRejected("whitespace-only summary rejected",
                () -> parser.parse(replace(baseJson(), "Large pothole near the college gate.", "   ")));
        expectRejected("empty suggested_action rejected",
                () -> parser.parse(replace(baseJson(), "Inspect and repair the pothole.", "")));
        expectRejected("non-string location rejected",
                () -> parser.parse(replace(baseJson(), "\"location\": \"College Gate\"", "\"location\": 42")));

        // -------------------------------------------------------------
        // Error messages are meaningful (user-facing, rule 38)
        // -------------------------------------------------------------
        String message = rejectionMessage(() -> parser.parse(replace(baseJson(), "\"severity\": 8", "\"severity\": 99")));
        check("severity message names the field and range", message.contains("severity") && message.contains("1") && message.contains("10"));
        String missingMessage = rejectionMessage(() -> parser.parse(removeLine(baseJson(), "\"severity\": 8,")));
        check("missing-field message names the field", missingMessage.contains("severity"));
        String malformedMessage = rejectionMessage(() -> parser.parse("{ oops"));
        check("malformed message is user-readable", malformedMessage.contains("valid JSON"));

        System.out.println();
        System.out.println("AIResponseParser smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** TC-010 valid sample (docs/05_AI_INTEGRATION.md section 5 shape). */
    private static String baseJson() {
        return "{\n"
                + "  \"category\": \"ROAD\",\n"
                + "  \"problem_type\": \"POTHOLE\",\n"
                + "  \"location\": \"College Gate\",\n"
                + "  \"severity\": 8,\n"
                + "  \"urgency\": \"HIGH\",\n"
                + "  \"safety_risk\": \"HIGH\",\n"
                + "  \"affected_people\": 50,\n"
                + "  \"department\": \"ROAD_DEPARTMENT\",\n"
                + "  \"summary\": \"Large pothole near the college gate.\",\n"
                + "  \"suggested_action\": \"Inspect and repair the pothole.\"\n"
                + "}";
    }

    private static String replace(String json, String target, String replacement) {
        if (!json.contains(target)) {
            throw new IllegalStateException("test template missing: " + target);
        }
        return json.replace(target, replacement);
    }

    /** Removes a full JSON line (identified by a unique content snippet). */
    private static String removeLine(String json, String lineContent) {
        int idx = json.indexOf(lineContent);
        if (idx < 0) {
            throw new IllegalStateException("test template missing: " + lineContent);
        }
        int lineStart = json.lastIndexOf('\n', idx) + 1;
        int lineEnd = json.indexOf('\n', idx);
        return lineEnd < 0 ? json.substring(0, lineStart) : json.substring(0, lineStart) + json.substring(lineEnd + 1);
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void expectRejected(String label, ThrowingRunnable action) {
        expectRejected(label, action, true);
    }

    private static void expectRejected(String label, ThrowingRunnable action, boolean printPass) {
        try {
            action.run();
            check(label + " (expected AIException, got none)", false);
        } catch (AIException expected) {
            check(label, true);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    /** Returns the AIException message produced by an action expected to fail. */
    private static String rejectionMessage(ThrowingRunnable action) {
        try {
            action.run();
            return "<no exception>";
        } catch (AIException e) {
            return e.getMessage();
        } catch (Exception e) {
            return "<wrong exception: " + e + ">";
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
