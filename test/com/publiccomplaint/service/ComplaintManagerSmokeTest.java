package com.publiccomplaint.service;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.ai.AIProvider;
import com.publiccomplaint.ai.AIResponseParser;
import com.publiccomplaint.ai.MockAIProvider;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.model.ComplaintStatus;
import com.publiccomplaint.priority.RuleBasedPriority;
import com.publiccomplaint.storage.FileManager;
import com.publiccomplaint.storage.StorageException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * End-to-end verification harness for the ComplaintManager (Module 13).
 *
 * <p>Runs the real workflow with {@link MockAIProvider}:
 * input -> validation -> id -> analysis -> department -> similarity/recurrence
 * -> priority -> persistence -> completed complaint.</p>
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class ComplaintManagerSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        Path tempDir = Files.createTempDirectory("complaint-manager-test");
        try {
            Path file = tempDir.resolve("data").resolve("complaints.json");

            // ---------------------------------------------------------
            // Happy path: full workflow with the mock provider
            // ---------------------------------------------------------
            ComplaintManager manager = manager(new MockAIProvider(), file);
            Complaint first = manager.processComplaint(
                    "There is a huge pothole near the college gate and two bikes almost crashed yesterday.",
                    "College Main Gate");

            check("id CMP-0001 generated", "CMP-0001".equals(first.getId()));
            check("status ANALYZED", first.getStatus() == ComplaintStatus.ANALYZED);
            check("analysis category ROAD",
                    first.getAnalysisResult().orElseThrow().getCategory() == Category.ROAD);
            check("department resolved deterministically",
                    "ROAD_DEPARTMENT".equals(
                            first.getAnalysisResult().orElseThrow().getDepartment()));
            check("priority attached",
                    first.getPriorityResult().orElseThrow().getScore() > 0);
            check("first complaint has no recurrence",
                    first.getPriorityResult().orElseThrow().getFactors().orElseThrow()
                            .getRelationsContribution() == 0);
            check("persisted", manager.getComplaints().size() == 1);

            // ---------------------------------------------------------
            // Similar complaint: Java-derived recurrence feeds priority
            // ---------------------------------------------------------
            Complaint second = manager.processComplaint(
                    "A huge pothole is at the college gate and bicycles almost crashed.",
                    "College Gate");
            check("id CMP-0002 generated", "CMP-0002".equals(second.getId()));
            int relations = second.getPriorityResult().orElseThrow().getFactors()
                    .orElseThrow().getRelationsContribution();
            check("similar complaint gets recurrence (reports component 22)",
                    relations == 22);
            check("recurrence raised the score",
                    second.getPriorityResult().orElseThrow().getScore()
                            > first.getPriorityResult().orElseThrow().getScore());

            // ---------------------------------------------------------
            // Unrelated complaint: no recurrence
            // ---------------------------------------------------------
            Complaint third = manager.processComplaint(
                    "Garbage is accumulating near the market for days.", "Market Street");
            check("unrelated complaint gets no recurrence",
                    third.getPriorityResult().orElseThrow().getFactors().orElseThrow()
                            .getRelationsContribution() == 0);
            check("id CMP-0003 generated", "CMP-0003".equals(third.getId()));

            // ---------------------------------------------------------
            // Department override: AI hint replaced by deterministic mapping
            // ---------------------------------------------------------
            AIProvider badDepartmentHint = text -> "{\n"
                    + "  \"category\": \"STREETLIGHT\",\n"
                    + "  \"problem_type\": \"BROKEN_LIGHT\",\n"
                    + "  \"location\": \"Park Road\",\n"
                    + "  \"severity\": 5,\n"
                    + "  \"urgency\": \"MEDIUM\",\n"
                    + "  \"safety_risk\": \"MEDIUM\",\n"
                    + "  \"affected_people\": 30,\n"
                    + "  \"department\": \"POLICE\",\n"
                    + "  \"summary\": \"Streetlight not working.\",\n"
                    + "  \"suggested_action\": \"Repair it.\"\n"
                    + "}";
            Complaint overridden = manager(badDepartmentHint, file).processComplaint(
                    "The street light near the park is not working.", "Park Road");
            check("AI department hint overridden by deterministic mapping",
                    "ELECTRICAL_DEPARTMENT".equals(
                            overridden.getAnalysisResult().orElseThrow().getDepartment()));

            // ---------------------------------------------------------
            // Restart: id numbering continues from the stored collection
            // ---------------------------------------------------------
            ComplaintManager restarted = manager(new MockAIProvider(), file);
            Complaint afterRestart = restarted.processComplaint(
                    "Water tap broken in the hostel bathroom.", "Hostel Block B");
            check("id numbering continues after restart", "CMP-0005".equals(afterRestart.getId()));
            check("restart sees all stored complaints", restarted.getComplaints().size() == 5);

            // ---------------------------------------------------------
            // Validation error: rejected before the provider, nothing stored
            // ---------------------------------------------------------
            int[] providerCalls = {0};
            AIProvider spy = text -> {
                providerCalls[0]++;
                return new MockAIProvider().analyzeComplaint(text);
            };
            ComplaintManager spyManager = manager(spy, file);
            int callsBefore = providerCalls[0];
            expectValidation("too-short input rejected",
                    () -> spyManager.processComplaint("ab", null));
            expectValidation("whitespace-only input rejected",
                    () -> spyManager.processComplaint("   ", null));
            expectValidation("null input rejected",
                    () -> spyManager.processComplaint(null, null));
            check("provider never called for invalid input",
                    providerCalls[0] == callsBefore);
            check("nothing persisted for invalid input",
                    spyManager.getComplaints().size() == 5);

            // ---------------------------------------------------------
            // AI provider error: propagated, nothing persisted
            // ---------------------------------------------------------
            AIProvider failing = text -> {
                throw new AIException("AI service unavailable");
            };
            ComplaintManager failingManager = manager(failing, file);
            expectAi("AI failure propagates",
                    () -> failingManager.processComplaint("A perfectly valid complaint text.", null));
            check("nothing persisted after AI failure",
                    failingManager.getComplaints().size() == 5);

            // failed attempt does not burn an id: next success takes CMP-0006
            Complaint nextAfterFailure = manager(new MockAIProvider(), file).processComplaint(
                    "Exposed wire on the electric pole near the gate.", "Main Road");
            check("failed attempt did not burn an id", "CMP-0006".equals(nextAfterFailure.getId()));

            // ---------------------------------------------------------
            // Parser error (invalid AI response): propagated as AIException
            // ---------------------------------------------------------
            AIProvider invalidResponse = text -> "{\"category\": \"ROAD\"}";
            ComplaintManager parserManager = manager(invalidResponse, file);
            expectAi("invalid AI response propagates",
                    () -> parserManager.processComplaint("A perfectly valid complaint text.", null));
            check("nothing persisted after parser failure",
                    parserManager.getComplaints().size() == 6);

            // ---------------------------------------------------------
            // Storage error: blocked path propagates StorageException
            // ---------------------------------------------------------
            Path blocked = tempDir.resolve("blocked.json");
            Files.createDirectory(blocked);
            ComplaintManager blockedManager = manager(new MockAIProvider(), blocked);
            expectStorage("storage failure propagates",
                    () -> blockedManager.processComplaint("A perfectly valid complaint text.", null));

            // ---------------------------------------------------------
            // Construction guards
            // ---------------------------------------------------------
            expectIllegal("null dependency rejected",
                    () -> new ComplaintManager(null, null, null, null, null, null));

            System.out.println();
            System.out.println("ComplaintManager smoke test: " + passed + " passed, " + failed + " failed");
            if (failed > 0) {
                System.exit(1);
            }
        } finally {
            try (Stream<Path> paths = Files.walk(tempDir)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static ComplaintManager manager(AIProvider provider, Path file) {
        return new ComplaintManager(new ComplaintValidator(),
                new AIAnalyzer(provider, new AIResponseParser()),
                new DepartmentAssigner(), new SimilarityDetector(),
                new RuleBasedPriority(), new FileManager(file));
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void expectValidation(String label, ThrowingRunnable action) {
        try {
            action.run();
            check(label + " (expected ValidationException, got none)", false);
        } catch (ValidationException expected) {
            check(label, true);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    private static void expectAi(String label, ThrowingRunnable action) {
        try {
            action.run();
            check(label + " (expected AIException, got none)", false);
        } catch (AIException expected) {
            check(label, true);
        } catch (Exception unexpected) {
            check(label + " (wrong exception type: " + unexpected + ")", false);
        }
    }

    private static void expectStorage(String label, ThrowingRunnable action) {
        try {
            action.run();
            check(label + " (expected StorageException, got none)", false);
        } catch (StorageException expected) {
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
