package com.publiccomplaint.service;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIResponseParser;
import com.publiccomplaint.ai.MockAIProvider;
import com.publiccomplaint.service.SimilarityDetector.SimilarMatch;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.priority.PriorityStrategy;
import com.publiccomplaint.priority.RuleBasedPriority;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Minimal verification harness for the SimilarityDetector (Module 11,
 * docs/03_SDD.md sections 23-24, docs/06_TDD.md TC-046..TC-048).
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class SimilarityDetectorSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        SimilarityDetector detector = new SimilarityDetector();

        // -------------------------------------------------------------
        // Identical complaints -> maximum similarity, potentially related
        // -------------------------------------------------------------
        Complaint identicalA = complaint("CMP-001", "Large pothole near college gate", "College Gate");
        Complaint identicalB = complaint("CMP-002", "Large pothole near college gate", "College Gate");
        int identicalScore = detector.textSimilarity(identicalA.getDescription(), identicalB.getDescription());
        check("identical text scores 100", identicalScore == 100);
        SimilarMatch identicalMatch = detector.compare(identicalA, identicalB).orElseThrow();
        check("identical pair potentially related", identicalMatch.isPotentiallyRelated());

        // -------------------------------------------------------------
        // TC-046: similar wording, different phrasing
        // -------------------------------------------------------------
        Complaint potholeA = complaint("CMP-003", "Large pothole near college gate.", "College Gate");
        Complaint potholeB = complaint("CMP-004", "Deep pothole outside the college entrance.", "College entrance");
        SimilarMatch tc046 = detector.compare(potholeA, potholeB).orElseThrow();
        check("TC-046 detected as potentially related", tc046.isPotentiallyRelated());
        System.out.println("    TC-046 scores: " + tc046);

        // -------------------------------------------------------------
        // TC-048: wording variation (leaking vs leakage, beside vs near)
        // -------------------------------------------------------------
        Complaint waterA = complaint("CMP-005", "Water pipe leaking beside hostel.", "Hostel Block B");
        Complaint waterB = complaint("CMP-006", "There is a water leakage near the hostel building.", "Hostel");
        SimilarMatch tc048 = detector.compare(waterA, waterB).orElseThrow();
        check("TC-048 potential relationship detected", tc048.isPotentiallyRelated());
        System.out.println("    TC-048 scores: " + tc048);

        // -------------------------------------------------------------
        // TC-047: clearly different complaints -> low/no similarity
        // -------------------------------------------------------------
        Complaint garbage = complaint("CMP-007", "Garbage is accumulating near hostel.", "Hostel");
        Complaint streetlight = complaint("CMP-008", "Streetlight is broken near library.", "Library");
        SimilarMatch tc047 = detector.compare(garbage, streetlight).orElseThrow();
        check("TC-047 not related", !tc047.isPotentiallyRelated());
        check("TC-047 combined below threshold", tc047.getCombinedScore() < SimilarityDetector.RELATED_THRESHOLD);

        // -------------------------------------------------------------
        // Unrelated complaints sharing only category/location stay unrelated
        // (the MIN_TEXT_SIMILARITY guard)
        // -------------------------------------------------------------
        Complaint roadFar = complaint("CMP-009", "Pothole on the highway is enormous and dangerous",
                "Highway 42");
        Complaint trafficFar = complaint("CMP-010", "Traffic signal malfunction at junction",
                "Highway 42");
        roadFar.applyAnalysis(analysis(Category.ROAD, "Highway 42"),
                new RuleBasedPriority().calculatePriority(
                        analysis(Category.ROAD, "Highway 42")));
        trafficFar.applyAnalysis(analysis(Category.TRAFFIC, "Highway 42"),
                new RuleBasedPriority().calculatePriority(
                        analysis(Category.TRAFFIC, "Highway 42")));
        SimilarMatch guarded = detector.compare(roadFar, trafficFar).orElseThrow();
        check("shared location but different text stays unrelated", !guarded.isPotentiallyRelated());

        // same category AND location but zero text overlap must ALSO stay
        // unrelated: the MIN_TEXT_SIMILARITY guard in action
        Complaint roadOther = complaint("CMP-012", "Completely different road issue entirely here",
                "Highway 42");
        roadOther.applyAnalysis(analysis(Category.ROAD, "Highway 42"),
                new RuleBasedPriority().calculatePriority(analysis(Category.ROAD, "Highway 42")));
        SimilarMatch guardedSameCategory = detector.compare(roadFar, roadOther).orElseThrow();
        check("same category+location, different text -> not related (text guard)",
                !guardedSameCategory.isPotentiallyRelated());
        System.out.println("    guarded pair scores: " + guarded + " / " + guardedSameCategory);

        // -------------------------------------------------------------
        // Empty complaint collection
        // -------------------------------------------------------------
        check("empty candidates -> no matches",
                detector.findRelatedComplaints(identicalA, List.of()).isEmpty());
        check("empty candidates -> recurrence 0",
                detector.countRelatedComplaints(identicalA, List.of()) == 0);

        // -------------------------------------------------------------
        // findRelatedComplaints: self-exclusion, sorting, recurrence
        // -------------------------------------------------------------
        List<Complaint> existing = List.of(identicalA, identicalB, potholeA, potholeB, garbage, streetlight);
        Complaint target = complaint("CMP-011", "Large pothole near college gate", "College Gate");
        List<SimilarMatch> related = detector.findRelatedComplaints(target, existing);
        check("related list not empty", !related.isEmpty());
        boolean containsSelf = related.stream().anyMatch(m -> m.getComplaint().getId().equals("CMP-011"));
        check("self is never included", !containsSelf);
        boolean sorted = true;
        for (int i = 1; i < related.size(); i++) {
            if (related.get(i - 1).getCombinedScore() < related.get(i).getCombinedScore()) {
                sorted = false;
            }
        }
        check("sorted by combined similarity descending", sorted);
        int recurrence = detector.countRelatedComplaints(target, existing);
        check("recurrence count equals related list size", recurrence == related.size());
        check("recurrence capped logic not violated (0-3 usable by engine)",
                recurrence >= 0 && related.size() <= existing.size());
        System.out.println("    recurrence for CMP-011: " + recurrence);

        // -------------------------------------------------------------
        // Determinism: repeated calls give identical results
        // -------------------------------------------------------------
        List<SimilarMatch> relatedAgain = detector.findRelatedComplaints(target, existing);
        boolean sameResults = related.size() == relatedAgain.size();
        for (int i = 0; i < Math.min(related.size(), relatedAgain.size()); i++) {
            if (!related.get(i).toString().equals(relatedAgain.get(i).toString())) {
                sameResults = false;
            }
        }
        check("deterministic across repeated calls", sameResults);

        // -------------------------------------------------------------
        // Null rejection
        // -------------------------------------------------------------
        expectIllegal("null target rejected", () -> detector.findRelatedComplaints(null, existing));
        expectIllegal("null candidates rejected", () -> detector.findRelatedComplaints(target, null));
        check("compare with null returns empty", detector.compare(target, null).isEmpty());

        // -------------------------------------------------------------
        // Integration: recurrence feeds the priority engine
        // (10% relations factor; deterministic end to end)
        // =============================================================
        PriorityStrategy strategy = new RuleBasedPriority();
        AIAnalysisResult targetAnalysis = analysis(Category.ROAD, "College Gate");
        PriorityResult withoutRelations = strategy.calculatePriority(targetAnalysis);
        PriorityResult withRelations = strategy.calculatePriority(targetAnalysis, Math.min(recurrence, RuleBasedPriority.REPORTS_FULL_CAP));
        check("relations factor raises or equals score",
                withRelations.getScore() >= withoutRelations.getScore());
        System.out.println("    priority without/with recurrence: "
                + withoutRelations.getScore() + " -> " + withRelations.getScore());

        // end-to-end: analyzer -> similarity -> priority, all deterministic
        AIAnalyzer analyzer = new AIAnalyzer(new MockAIProvider(), new AIResponseParser());
        AIAnalysisResult potholeAnalysis = analyzer.analyze(
                "There is a huge pothole near the college gate and two bikes almost crashed yesterday.");
        PriorityResult chain = strategy.calculatePriority(
                potholeAnalysis, detector.countRelatedComplaints(target, existing));
        check("analyzer -> similarity -> priority chain works", chain.getScore() > 0);
        check("chain deterministic on repeat", chain.getScore() == strategy.calculatePriority(
                potholeAnalysis, detector.countRelatedComplaints(target, existing)).getScore());

        System.out.println();
        System.out.println("SimilarityDetector smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Complaint complaint(String id, String description, String location) {
        return new Complaint(id, description, location);
    }

    private static AIAnalysisResult analysis(Category category, String department) {
        return new AIAnalysisResult(category, "Problem", "Some Location",
                5, Urgency.MEDIUM, SafetyRisk.LOW, 10,
                department, "summary", "action");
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
