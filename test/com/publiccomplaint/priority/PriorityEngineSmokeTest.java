package com.publiccomplaint.priority;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.PriorityLevel;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;

/**
 * Minimal verification harness for the Module 4 priority engine
 * (docs/06_TDD.md TC-027..TC-036, section 13, section 14).
 *
 * <p>All expected scores are derived from the documented formula in
 * {@link RuleBasedPriority}: round(sum(weight * component) / 100) with
 * components severity=severity*10, safety LOW/MEDIUM/HIGH=0/50/100,
 * urgency LOW/MEDIUM/HIGH/CRITICAL=0/33/67/100,
 * people=min(n/500*100,100), and the citizen-report component
 * reports=min(100, round(100*log2(n)/log2(25))) — a bounded log curve where
 * n is the number of citizen reports of the same issue INCLUDING this one
 * (1 report = 0, 2 = 22, 3 = 34, 10 = 72, 25+ = 100).</p>
 *
 * <p>Note: the illustrative "score 78" in docs/05_AI_INTEGRATION.md section 32
 * assumes an unstated normalization; SDD section 18 explicitly leaves the exact
 * mechanism to implementation, so expectations here follow the documented
 * RuleBasedPriority formula instead.</p>
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class PriorityEngineSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        RuleBasedPriority engine = new RuleBasedPriority();

        // minimum valid analysis: severity 1, everything lowest
        AIAnalysisResult minAnalysis = analysis(1, SafetyRisk.LOW, Urgency.LOW, 0);
        // maximum valid analysis: severity 10, everything highest
        AIAnalysisResult maxAnalysis = analysis(10, SafetyRisk.HIGH, Urgency.CRITICAL, 500);
        // mid/high analysis used for relation and explainability checks
        AIAnalysisResult example = analysis(8, SafetyRisk.HIGH, Urgency.HIGH, 50);

        // -------------------------------------------------------------
        // TC-027 Low priority: minimum inputs -> (10,0,0,0,0) -> 3
        // -------------------------------------------------------------
        PriorityResult minResult = engine.calculatePriority(minAnalysis);
        check("min severity 1 -> severityNorm 10", minResult.getFactors().orElseThrow().getSeverityContribution() == 10);
        check("min input score is 3 (30% of 10)", minResult.getScore() == 3);
        check("min input level LOW", minResult.getLevel() == PriorityLevel.LOW);

        // -------------------------------------------------------------
        // TC-030 Critical priority: maximum inputs
        // Without relations the maximum reachable score is 90
        // (weights 30+25+20+15); 100 requires detected relations.
        // -------------------------------------------------------------
        PriorityResult maxResult = engine.calculatePriority(maxAnalysis);
        check("max input (no relations) score is 90", maxResult.getScore() == 90);
        check("max input level CRITICAL", maxResult.getLevel() == PriorityLevel.CRITICAL);
        check("max severityNorm is 100", maxResult.getFactors().orElseThrow().getSeverityContribution() == 100);
        check("max + 25 reports reaches 100",
                engine.calculatePriority(maxAnalysis, 25).getScore() == 100);

        // -------------------------------------------------------------
        // Formula worked example: (80,100,67,10,0) -> 6390/100 = 63.9 -> 64
        // -------------------------------------------------------------
        PriorityResult exampleResult = engine.calculatePriority(example);
        check("example scores 64 per documented formula", exampleResult.getScore() == 64);
        check("example is MEDIUM", exampleResult.getLevel() == PriorityLevel.MEDIUM);

        // factor-contribution identity: weighted sum of components == score
        checkFactorIdentity(engine, "min", minAnalysis, 0);
        checkFactorIdentity(engine, "max", maxAnalysis, 0);
        checkFactorIdentity(engine, "example", example, 0);
        checkFactorIdentity(engine, "example+1rel", example, 1);
        checkFactorIdentity(engine, "example+2rel", example, 2);
        checkFactorIdentity(engine, "example+5rel", example, 5);

        // -------------------------------------------------------------
        // Classification constants match the documented thresholds
        // -------------------------------------------------------------
        check("thresholds: MEDIUM_MIN=40, HIGH_MIN=70, CRITICAL_MIN=90",
                PriorityResult.MEDIUM_MIN == 40 && PriorityResult.HIGH_MIN == 70 && PriorityResult.CRITICAL_MIN == 90);
        check("weights sum to 100",
                RuleBasedPriority.WEIGHT_SEVERITY + RuleBasedPriority.WEIGHT_SAFETY_RISK
                        + RuleBasedPriority.WEIGHT_URGENCY + RuleBasedPriority.WEIGHT_AFFECTED_PEOPLE
                        + RuleBasedPriority.WEIGHT_RELATIONS == 100);

        // -------------------------------------------------------------
        // TC-031..TC-036 boundary scores (39/40/69/70/89/90)
        // -------------------------------------------------------------
        check("score 39 -> LOW", new PriorityResult(39).getLevel() == PriorityLevel.LOW);
        check("score 40 -> MEDIUM", new PriorityResult(40).getLevel() == PriorityLevel.MEDIUM);
        check("score 69 -> MEDIUM", new PriorityResult(69).getLevel() == PriorityLevel.MEDIUM);
        check("score 70 -> HIGH", new PriorityResult(70).getLevel() == PriorityLevel.HIGH);
        check("score 89 -> HIGH", new PriorityResult(89).getLevel() == PriorityLevel.HIGH);
        check("score 90 -> CRITICAL", new PriorityResult(90).getLevel() == PriorityLevel.CRITICAL);

        // -------------------------------------------------------------
        // Every factor contributes: each raised from minimum changes score
        // -------------------------------------------------------------
        int base = engine.calculatePriority(minAnalysis).getScore();
        check("severity alone raises score (2 -> 6)",
                engine.calculatePriority(analysis(2, SafetyRisk.LOW, Urgency.LOW, 0)).getScore() == base + 3);
        check("safety alone raises score (MEDIUM -> 16)",
                engine.calculatePriority(analysis(1, SafetyRisk.MEDIUM, Urgency.LOW, 0)).getScore() == base + 13);
        check("urgency alone raises score (CRITICAL -> 23)",
                engine.calculatePriority(analysis(1, SafetyRisk.LOW, Urgency.CRITICAL, 0)).getScore() == base + 20);
        check("affected people alone raises score (250 -> 11)",
                engine.calculatePriority(analysis(1, SafetyRisk.LOW, Urgency.LOW, 250)).getScore() == base + 8);

        // -------------------------------------------------------------
        // Citizen-report count: Java-derived, bounded log curve, never invented
        // example components (80,100,67,10) = 639; reports add 10*norm
        // norm: 2 -> 22, 3 -> 34, 10 -> 72, 25+ -> 100
        // -------------------------------------------------------------
        PriorityResult r0 = engine.calculatePriority(example, 0);
        PriorityResult r1 = engine.calculatePriority(example, 1);
        PriorityResult r2 = engine.calculatePriority(example, 2);
        PriorityResult r3 = engine.calculatePriority(example, 3);
        PriorityResult r10 = engine.calculatePriority(example, 10);
        PriorityResult r25 = engine.calculatePriority(example, 25);
        check("0 reports adds nothing", r0.getScore() == engine.calculatePriority(example).getScore());
        check("1 report (the complaint itself) adds nothing", r1.getScore() == 64);
        check("2 reports -> 66 (norm 22)", r2.getScore() == 66);
        check("3 reports -> 67 (norm 34)", r3.getScore() == 67);
        check("10 reports -> 71 (norm 72)", r10.getScore() == 71);
        check("25 reports -> 74 (norm capped 100)", r25.getScore() == 74);
        check("capped reports component is 100", r25.getFactors().orElseThrow().getRelationsContribution() == 100);
        check("enough reports raise example to HIGH", r25.getLevel() == PriorityLevel.HIGH);
        check("monotonic: more reports never lower the score",
                r2.getScore() >= r1.getScore() && r3.getScore() >= r2.getScore()
                        && r10.getScore() >= r3.getScore() && r25.getScore() >= r10.getScore());

        // minimum analysis + many reports stays LOW
        PriorityResult minWithReports = engine.calculatePriority(minAnalysis, 7);
        check("min analysis + 7 reports -> 9 (LOW)", minWithReports.getScore() == 9
                && minWithReports.getLevel() == PriorityLevel.LOW);

        // -------------------------------------------------------------
        // Affected-people cap: huge values must not break the score
        // -------------------------------------------------------------
        AIAnalysisResult huge = analysis(10, SafetyRisk.HIGH, Urgency.CRITICAL, Integer.MAX_VALUE);
        PriorityResult hugeResult = engine.calculatePriority(huge);
        check("Integer.MAX_VALUE affected people stays in 0-100", hugeResult.getScore() >= 0 && hugeResult.getScore() <= 100);
        check("huge affected people capped to 100", hugeResult.getFactors().orElseThrow().getAffectedPeopleContribution() == 100);
        check("huge value yields 90 (max without relations)", hugeResult.getScore() == 90);

        AIAnalysisResult justUnderCap = analysis(10, SafetyRisk.HIGH, Urgency.CRITICAL, 499);
        check("499 people scales to 99", engine.calculatePriority(justUnderCap).getFactors().orElseThrow().getAffectedPeopleContribution() == 99);
        AIAnalysisResult overCap = analysis(1, SafetyRisk.LOW, Urgency.LOW, 1000000);
        check("1,000,000 people same as 500", engine.calculatePriority(overCap).getScore()
                == engine.calculatePriority(analysis(1, SafetyRisk.LOW, Urgency.LOW, 500)).getScore());

        // 0 people = unknown -> contributes nothing
        check("0 people contributes 0",
                engine.calculatePriority(analysis(1, SafetyRisk.LOW, Urgency.LOW, 0)).getFactors().orElseThrow().getAffectedPeopleContribution() == 0);

        // -------------------------------------------------------------
        // Determinism
        // -------------------------------------------------------------
        PriorityResult a1 = engine.calculatePriority(example, 2);
        PriorityResult a2 = engine.calculatePriority(example, 2);
        check("deterministic: identical score", a1.getScore() == a2.getScore());
        check("deterministic: identical level", a1.getLevel() == a2.getLevel());
        check("deterministic: identical factors", a1.getFactors().toString().equals(a2.getFactors().toString()));

        // engine is stateless: interleaved calls do not affect each other
        engine.calculatePriority(maxAnalysis, 3);
        check("stateless: result unchanged after other calls",
                engine.calculatePriority(example, 2).getScore() == a1.getScore());

        // -------------------------------------------------------------
        // Output invariants (section 13): score always 0-100
        // -------------------------------------------------------------
        boolean allInRange = true;
        for (int sev = 1; sev <= 10; sev++) {
            for (SafetyRisk s : SafetyRisk.values()) {
                for (Urgency u : Urgency.values()) {
                    for (int p : new int[]{0, 1, 5, 50, 499, 500, 1000, 99999}) {
                        for (int rel : new int[]{0, 1, 2, 3, 9}) {
                            PriorityResult r = engine.calculatePriority(analysis(sev, s, u, p), rel);
                            if (r.getScore() < 0 || r.getScore() > 100) {
                                allInRange = false;
                            }
                        }
                    }
                }
            }
        }
        check("exhaustive sweep: all 3600+ combinations stay in 0-100", allInRange);

        // -------------------------------------------------------------
        // Invalid inputs are rejected (never produce bogus scores)
        // Invalid model values are constructed lazily inside the lambda:
        // AIAnalysisResult itself enforces its domain.
        // -------------------------------------------------------------
        expectRejected("severity 11 rejected by model",
                () -> engine.calculatePriority(analysis(11, SafetyRisk.LOW, Urgency.LOW, 0)));
        expectRejected("severity 0 rejected by model",
                () -> engine.calculatePriority(analysis(0, SafetyRisk.LOW, Urgency.LOW, 0)));
        expectRejected("negative affected people rejected by model",
                () -> engine.calculatePriority(analysis(1, SafetyRisk.LOW, Urgency.LOW, -5)));
        expectRejected("null analysis rejected", () -> engine.calculatePriority(null));
        expectRejected("negative relatedComplaints rejected", () -> engine.calculatePriority(example, -1));
        expectRejected("out-of-range score rejected by PriorityResult", () -> new PriorityResult(101));
        expectRejected("negative score rejected by PriorityResult", () -> new PriorityResult(-1));
        expectRejected("out-of-range factor rejected", () -> new PriorityResult.Factors(101, 0, 0, 0, 0));

        // -------------------------------------------------------------
        // Interface contract: works through PriorityStrategy reference
        // -------------------------------------------------------------
        PriorityStrategy asInterface = new RuleBasedPriority();
        check("interface overload works", asInterface.calculatePriority(example).getScore() == 64);
        check("interface reports overload works", asInterface.calculatePriority(example, 25).getScore() == 74);

        // -------------------------------------------------------------
        // Explainability (section 14): breakdown present and populated
        // -------------------------------------------------------------
        PriorityResult.Factors f = exampleResult.getFactors().orElseThrow();
        check("explainability: severity 80", f.getSeverityContribution() == 80);
        check("explainability: safety 100", f.getSafetyRiskContribution() == 100);
        check("explainability: urgency 67", f.getUrgencyContribution() == 67);
        check("explainability: people 10", f.getAffectedPeopleContribution() == 10);
        check("explainability: relations 0", f.getRelationsContribution() == 0);
        check("factors toString is populated", f.toString().contains("severity=80"));

        System.out.println();
        System.out.println("Priority engine smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Builds a valid analysis result; category/dept fields are irrelevant to priority. */
    private static AIAnalysisResult analysis(int severity, SafetyRisk risk, Urgency urgency, int affectedPeople) {
        return new AIAnalysisResult(Category.ROAD, "Pothole", "College Gate",
                severity, urgency, risk, affectedPeople,
                "ROAD_DEPARTMENT", "summary", "action");
    }

    private static void checkFactorIdentity(PriorityStrategy engine, String label,
                                            AIAnalysisResult analysis, int relations) {
        PriorityResult r = engine.calculatePriority(analysis, relations);
        PriorityResult.Factors f = r.getFactors().orElseThrow();
        int weighted = Math.round(
                (RuleBasedPriority.WEIGHT_SEVERITY * f.getSeverityContribution()
                        + RuleBasedPriority.WEIGHT_SAFETY_RISK * f.getSafetyRiskContribution()
                        + RuleBasedPriority.WEIGHT_URGENCY * f.getUrgencyContribution()
                        + RuleBasedPriority.WEIGHT_AFFECTED_PEOPLE * f.getAffectedPeopleContribution()
                        + RuleBasedPriority.WEIGHT_RELATIONS * f.getRelationsContribution()) / 100.0f);
        check("factor identity (" + label + "): weighted components == score", weighted == r.getScore());
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void expectRejected(String label, ThrowingRunnable action) {
        try {
            action.run();
            check(label + " (expected exception, got none)", false);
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
