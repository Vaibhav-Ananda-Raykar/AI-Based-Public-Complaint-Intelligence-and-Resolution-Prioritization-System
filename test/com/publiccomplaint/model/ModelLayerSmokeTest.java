package com.publiccomplaint.model;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Minimal verification harness for the Module 2 model layer
 * (docs/06_TDD.md sections 6-13: object creation, field assignment, enum values,
 * encapsulation, toString).
 *
 * <p>Deliberately a plain-Java main class instead of a test framework: no external
 * dependency is added merely for tests (docs/07_PROJECT_RULES.md rule 40). When a
 * later module introduces proper unit tests, this class can be removed.</p>
 *
 * <p>Run: java -cp bin:bin-test com.publiccomplaint.model.ModelLayerSmokeTest</p>
 */
public final class ModelLayerSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        testCategoryEnumValues();
        testUrgencyEnumValues();
        testSafetyRiskEnumValues();
        testComplaintStatusEnumValues();
        testComplaintCreationAndDefaults();
        testComplaintEncapsulationRejectsInvalid();
        testAnalysisResultCreation();
        testAnalysisResultEncapsulationRejectsInvalid();
        testPriorityResultAndLevelDerivation();
        testComplaintApplyAnalysis();
        testToStringIsReadable();

        System.out.println();
        System.out.println("Model layer smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("PASS  " + name);
        } else {
            failed++;
            System.out.println("FAIL  " + name);
        }
    }

    private static void testCategoryEnumValues() {
        List<Category> expected = List.of(
                Category.ROAD, Category.WATER, Category.ELECTRICITY, Category.WASTE,
                Category.DRAINAGE, Category.STREETLIGHT, Category.TRAFFIC,
                Category.PUBLIC_SAFETY, Category.PARK, Category.OTHER);
        check("Category has the 10 documented values", Category.values().length == 10
                && expected.stream().allMatch(c -> c == Category.valueOf(c.name())));
        check("Category.fromString is case-insensitive", Category.fromString("road").orElse(null) == Category.ROAD);
        check("Category.fromString normalizes spaces", Category.fromString("public safety").orElse(null) == Category.PUBLIC_SAFETY);
        check("Category.fromString rejects unknown", Category.fromString("FOOD").isEmpty());
        check("Category.fromString rejects null", Category.fromString(null).isEmpty());
    }

    private static void testUrgencyEnumValues() {
        check("Urgency has LOW..CRITICAL", Urgency.values().length == 4
                && Urgency.valueOf("CRITICAL") == Urgency.CRITICAL);
        check("Urgency.fromString is case-insensitive", Urgency.fromString("high").orElse(null) == Urgency.HIGH);
        check("Urgency.fromString rejects invalid", Urgency.fromString("VERY_HIGH").isEmpty());
    }

    private static void testSafetyRiskEnumValues() {
        check("SafetyRisk has LOW/MEDIUM/HIGH", SafetyRisk.values().length == 3);
        check("SafetyRisk.fromString is case-insensitive", SafetyRisk.fromString("Medium").orElse(null) == SafetyRisk.MEDIUM);
        check("SafetyRisk.fromString rejects invalid", SafetyRisk.fromString("EXTREME").isEmpty());
    }

    private static void testComplaintStatusEnumValues() {
        check("ComplaintStatus has only OPEN and ANALYZED", ComplaintStatus.values().length == 2);
    }

    private static void testComplaintCreationAndDefaults() {
        Complaint complaint = new Complaint("CMP-0001", "  Large pothole near the college gate.  ");
        check("Complaint id is trimmed", "CMP-0001".equals(complaint.getId()));
        check("Complaint description is trimmed", "Large pothole near the college gate.".equals(complaint.getDescription()));
        check("New complaint status is OPEN", complaint.getStatus() == ComplaintStatus.OPEN);
        check("New complaint has no analysis", complaint.getAnalysisResult().isEmpty());
        check("New complaint has no priority", complaint.getPriorityResult().isEmpty());
        check("New complaint has a creation timestamp", complaint.getCreatedAt() != null);
        check("Blank location is stored as empty, not invented",
                "".equals(new Complaint("CMP-2", "Water leak", "  ").getLocation()));

        LocalDateTime created = LocalDateTime.of(2026, 9, 23, 14, 0);
        Complaint restored = new Complaint("CMP-0003", "Old complaint", "Market",
                created, ComplaintStatus.ANALYZED);
        check("Reconstructor keeps recorded creation time", created.equals(restored.getCreatedAt()));
        check("Reconstructor keeps recorded status", restored.getStatus() == ComplaintStatus.ANALYZED);
    }

    private static void testComplaintEncapsulationRejectsInvalid() {
        check("Complaint rejects null/blank id", rejects(() -> new Complaint("  ", "desc")));
        check("Complaint rejects null/blank description", rejects(() -> new Complaint("CMP-4", null)));
        check("Complaint rejects null status on reconstructor",
                rejects(() -> new Complaint("CMP-5", "desc", null, LocalDateTime.now(), null)));

        Complaint complaint = new Complaint("CMP-0006", "Streetlight out");
        complaint.setLocation("  Near library  ");
        check("setLocation trims value", "Near library".equals(complaint.getLocation()));
        complaint.setLocation(null);
        check("setLocation(null) stores empty", "".equals(complaint.getLocation()));
    }

    private static void testAnalysisResultCreation() {
        AIAnalysisResult result = new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "College Gate", 8,
                Urgency.HIGH, SafetyRisk.HIGH, 50,
                "ROAD_DEPARTMENT", "Large pothole near the college gate.",
                "Inspect and repair the pothole.");
        check("AnalysisResult fields are accessible", result.getSeverity() == 8
                && result.getCategory() == Category.ROAD
                && result.getUrgency() == Urgency.HIGH
                && result.getAffectedPeople() == 50);
        check("AnalysisResult severity bounds constants match docs",
                AIAnalysisResult.MIN_SEVERITY == 1 && AIAnalysisResult.MAX_SEVERITY == 10);
        check("AnalysisResult text fields are trimmed",
                "x".equals(new AIAnalysisResult(Category.WATER, "LEAK", " x ", 3,
                        Urgency.LOW, SafetyRisk.LOW, 0, "WATER_DEPARTMENT", "s", "a")
                        .getLocation()));
        check("AnalysisResult rejects severity 0", rejects(() -> new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "Gate", 0, Urgency.LOW, SafetyRisk.LOW, 0, "D", "s", "a")));
        check("AnalysisResult rejects severity 15 (TC-012)", rejects(() -> new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "Gate", 15, Urgency.LOW, SafetyRisk.LOW, 0, "D", "s", "a")));
        check("AnalysisResult rejects negative affectedPeople", rejects(() -> new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "Gate", 5, Urgency.LOW, SafetyRisk.LOW, -1, "D", "s", "a")));
        check("AnalysisResult rejects null enums", rejects(() -> new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "Gate", 5, null, SafetyRisk.LOW, 0, "D", "s", "a")));
        check("AnalysisResult rejects blank text fields", rejects(() -> new AIAnalysisResult(
                Category.ROAD, "POTHOLE", " ", 5, Urgency.LOW, SafetyRisk.LOW, 0, "D", "s", "a")));
    }

    private static void testAnalysisResultEncapsulationRejectsInvalid() {
        // Documented under TC-009 (encapsulation): invalid state can never enter the object.
        check("AnalysisResult rejects severity 11 at upper bound+1", rejects(() -> new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "Gate", 11, Urgency.LOW, SafetyRisk.LOW, 0, "D", "s", "a")));
        check("AnalysisResult accepts severity 1 and 10", !rejects(() -> new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "Gate", 1, Urgency.LOW, SafetyRisk.LOW, 0, "D", "s", "a"))
                && !rejects(() -> new AIAnalysisResult(
                        Category.ROAD, "POTHOLE", "Gate", 10, Urgency.LOW, SafetyRisk.LOW, 0, "D", "s", "a")));
    }

    private static void testPriorityResultAndLevelDerivation() {
        check("Score 39 is LOW (TC-031)", new PriorityResult(39).getLevel() == PriorityLevel.LOW);
        check("Score 40 is MEDIUM (TC-032)", new PriorityResult(40).getLevel() == PriorityLevel.MEDIUM);
        check("Score 69 is MEDIUM (TC-033)", new PriorityResult(69).getLevel() == PriorityLevel.MEDIUM);
        check("Score 70 is HIGH (TC-034)", new PriorityResult(70).getLevel() == PriorityLevel.HIGH);
        check("Score 89 is HIGH (TC-035)", new PriorityResult(89).getLevel() == PriorityLevel.HIGH);
        check("Score 90 is CRITICAL (TC-036)", new PriorityResult(90).getLevel() == PriorityLevel.CRITICAL);
        check("Score 0 is LOW", new PriorityResult(0).getLevel() == PriorityLevel.LOW);
        check("Score 100 is CRITICAL", new PriorityResult(100).getLevel() == PriorityLevel.CRITICAL);
        check("PriorityResult rejects score 101", rejects(() -> new PriorityResult(101)));
        check("PriorityResult rejects negative score", rejects(() -> new PriorityResult(-1)));
        check("Factors contributions are retained", new PriorityResult(82, new PriorityResult.Factors(
                80, 75, 60, 50, 10)).getFactors()
                .map(f -> f.getSeverityContribution() == 80 && f.getRelationsContribution() == 10)
                .orElse(false));
        check("Factors contributions are validated", rejects(() -> new PriorityResult(50,
                new PriorityResult.Factors(80, 75, 60, 50, 110))));
        check("Score without factors has empty explanation", new PriorityResult(50).getFactors().isEmpty());
    }

    private static void testComplaintApplyAnalysis() {
        Complaint complaint = new Complaint("CMP-0007", "Huge pothole near the college gate.");
        AIAnalysisResult analysis = new AIAnalysisResult(
                Category.ROAD, "POTHOLE", "College Gate", 8,
                Urgency.HIGH, SafetyRisk.HIGH, 50,
                "ROAD_DEPARTMENT", "Large pothole near the college gate.",
                "Inspect and repair the pothole.");
        PriorityResult priority = new PriorityResult(82, new PriorityResult.Factors(
                80, 75, 60, 50, 10));

        complaint.applyAnalysis(analysis, priority);
        check("applyAnalysis sets status ANALYZED", complaint.getStatus() == ComplaintStatus.ANALYZED);
        check("applyAnalysis stores the analysis", complaint.getAnalysisResult().orElse(null) == analysis);
        check("applyAnalysis stores the priority", complaint.getPriorityResult().orElse(null) == priority);
        check("applyAnalysis rejects missing priority", rejects(() -> complaint.applyAnalysis(analysis, null)));
        check("applyAnalysis rejects missing analysis", rejects(() -> complaint.applyAnalysis(null, priority)));
    }

    private static void testToStringIsReadable() {
        Complaint complaint = new Complaint("CMP-0001", "Large pothole near the college gate.", "College Gate");
        String open = complaint.toString();
        check("Complaint toString shows id and status",
                open.contains("CMP-0001") && open.contains("OPEN") && open.contains("pothole"));

        complaint.applyAnalysis(
                new AIAnalysisResult(Category.ROAD, "POTHOLE", "College Gate", 8, Urgency.HIGH,
                        SafetyRisk.HIGH, 50, "ROAD_DEPARTMENT", "Large pothole.", "Repair it."),
                new PriorityResult(82));
        check("Complaint toString includes analysis and priority",
                complaint.toString().contains("ANALYZED") && complaint.toString().contains("PriorityResult"));

        String analysisText = complaint.getAnalysisResult().orElseThrow().toString();
        check("AIAnalysisResult toString shows key fields",
                analysisText.contains("ROAD") && analysisText.contains("POTHOLE") && analysisText.contains("severity=8"));

        String priorityText = complaint.getPriorityResult().orElseThrow().toString();
        check("PriorityResult toString shows score and level",
                priorityText.contains("score=82") && priorityText.contains("HIGH"));
    }

    private static boolean rejects(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        } catch (NullPointerException unexpected) {
            return false;
        }
    }

    private ModelLayerSmokeTest() {
    }
}
