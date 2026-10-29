package com.publiccomplaint.service;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIResponseParser;
import com.publiccomplaint.ai.MockAIProvider;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;

/**
 * Minimal verification harness for the DepartmentAssigner (Module 10,
 * docs/03_SDD.md section 22).
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class DepartmentAssignerSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        DepartmentAssigner assigner = new DepartmentAssigner();

        // -------------------------------------------------------------
        // Every supported category maps deterministically
        // (labels consistent with docs/02_SRS.md FR-016 and
        // docs/05_AI_INTEGRATION.md section 12)
        // -------------------------------------------------------------
        check("ROAD -> ROAD_DEPARTMENT",
                "ROAD_DEPARTMENT".equals(assigner.assignDepartment(Category.ROAD)));
        check("WATER -> WATER_DEPARTMENT",
                "WATER_DEPARTMENT".equals(assigner.assignDepartment(Category.WATER)));
        check("ELECTRICITY -> ELECTRICAL_DEPARTMENT",
                "ELECTRICAL_DEPARTMENT".equals(assigner.assignDepartment(Category.ELECTRICITY)));
        check("STREETLIGHT -> ELECTRICAL_DEPARTMENT",
                "ELECTRICAL_DEPARTMENT".equals(assigner.assignDepartment(Category.STREETLIGHT)));
        check("WASTE -> WASTE_DEPARTMENT",
                "WASTE_DEPARTMENT".equals(assigner.assignDepartment(Category.WASTE)));
        check("DRAINAGE -> DRAINAGE_DEPARTMENT",
                "DRAINAGE_DEPARTMENT".equals(assigner.assignDepartment(Category.DRAINAGE)));
        check("TRAFFIC -> TRAFFIC_DEPARTMENT",
                "TRAFFIC_DEPARTMENT".equals(assigner.assignDepartment(Category.TRAFFIC)));
        check("PUBLIC_SAFETY -> PUBLIC_SAFETY_DEPARTMENT",
                "PUBLIC_SAFETY_DEPARTMENT".equals(assigner.assignDepartment(Category.PUBLIC_SAFETY)));
        check("PARK -> PARK_DEPARTMENT",
                "PARK_DEPARTMENT".equals(assigner.assignDepartment(Category.PARK)));
        check("OTHER -> GENERAL_ADMINISTRATION",
                "GENERAL_ADMINISTRATION".equals(assigner.assignDepartment(Category.OTHER)));

        // ELECTRICITY and STREETLIGHT share one department (docs rule)
        check("STREETLIGHT and ELECTRICITY share ELECTRICAL_DEPARTMENT",
                assigner.assignDepartment(Category.STREETLIGHT)
                        .equals(assigner.assignDepartment(Category.ELECTRICITY)));

        // -------------------------------------------------------------
        // Determinism: repeated calls are identical
        // -------------------------------------------------------------
        boolean deterministic = true;
        for (Category category : Category.values()) {
            String first = assigner.assignDepartment(category);
            String second = assigner.assignDepartment(category);
            if (!first.equals(second)) {
                deterministic = false;
            }
        }
        check("deterministic across all categories", deterministic);

        // -------------------------------------------------------------
        // resolveDepartment: deterministic mapping overrides AI text
        // -------------------------------------------------------------
        check("AI 'POLICE' on ROAD overridden",
                "ROAD_DEPARTMENT".equals(assigner.resolveDepartment(
                        analysis(Category.ROAD, "POLICE"))));
        check("AI 'ELECTRICITY_DEPARTMENT' on STREETLIGHT normalized to ELECTRICAL_DEPARTMENT",
                "ELECTRICAL_DEPARTMENT".equals(assigner.resolveDepartment(
                        analysis(Category.STREETLIGHT, "ELECTRICITY_DEPARTMENT"))));
        // The model layer guarantees a non-blank department on every
        // AIAnalysisResult, so resolveDepartment never sees blank/null AI text
        // in production; verify that guarantee (the fallback branch is defensive).
        expectIllegal("model rejects blank AI department (fallback is defensive-only)",
                () -> analysis(Category.WATER, "   "));
        expectIllegal("model rejects null AI department (fallback is defensive-only)",
                () -> analysis(Category.DRAINAGE, null));

        // OTHER: no deterministic department beyond the generic one, so the
        // AI's (always non-blank per the model) value is kept
        check("OTHER keeps non-blank AI department",
                "CAMPUS_ADMINISTRATION".equals(assigner.resolveDepartment(
                        analysis(Category.OTHER, "CAMPUS_ADMINISTRATION"))));

        // -------------------------------------------------------------
        // Null rejection
        // -------------------------------------------------------------
        expectIllegal("assignDepartment(null) rejected", () -> assigner.assignDepartment(null));
        expectIllegal("resolveDepartment(null) rejected", () -> assigner.resolveDepartment(null));

        // -------------------------------------------------------------
        // Integration: analyzer chain -> DepartmentAssigner normalization
        // -------------------------------------------------------------
        AIAnalyzer analyzer = new AIAnalyzer(new MockAIProvider(), new AIResponseParser());
        AIAnalysisResult pothole = analyzer.analyze(
                "There is a huge pothole near the college gate and two bikes almost crashed yesterday.");
        check("mock pothole department matches deterministic mapping",
                assigner.resolveDepartment(pothole).equals(pothole.getDepartment()));

        AIAnalysisResult streetlight = analyzer.analyze("The street light near the park is broken.");
        check("mock streetlight department normalized by assigner",
                "ELECTRICAL_DEPARTMENT".equals(assigner.resolveDepartment(streetlight)));

        System.out.println();
        System.out.println("DepartmentAssigner smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static AIAnalysisResult analysis(Category category, String aiDepartment) {
        return new AIAnalysisResult(category, "Problem", "Some Location",
                5, Urgency.MEDIUM, SafetyRisk.LOW, 10,
                aiDepartment, "summary", "action");
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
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
