package com.publiccomplaint.ai;

/**
 * Minimal verification harness for the Module 5 AI abstraction
 * (module spec: interface compiles, architecture can reference it).
 *
 * <p>No online provider and no network calls exist yet by design; a tiny
 * inline fake stands in for a real {@code MockAIProvider} to prove the
 * polymorphism works end to end.</p>
 *
 * <p>Plain-Java main class, no test framework (docs/07_PROJECT_RULES.md rule 40).</p>
 */
public class AIAbstractionSmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        // -------------------------------------------------------------
        // AIException: message constructor
        // -------------------------------------------------------------
        AIException basic = new AIException("AI service unavailable");
        check("message preserved", "AI service unavailable".equals(basic.getMessage()));
        check("no cause when absent", basic.getCause() == null);
        check("AIException is checked (extends Exception)",
                Exception.class.isAssignableFrom(AIException.class));

        // -------------------------------------------------------------
        // AIException: cause constructor (wraps lower-level errors)
        // -------------------------------------------------------------
        IllegalStateException root = new IllegalStateException("connection reset");
        AIException wrapped = new AIException("AI request failed", root);
        check("wrapped message preserved", "AI request failed".equals(wrapped.getMessage()));
        check("cause preserved", wrapped.getCause() == root);
        check("cause chain intact", wrapped.getCause().getMessage().equals("connection reset"));

        // -------------------------------------------------------------
        // Interface contract: a provider returning raw text
        // (stand-in for the later MockAIProvider)
        // -------------------------------------------------------------
        AIProvider mock = text -> "raw-json-response";
        String raw = mock.analyzeComplaint("Pothole near the college gate");
        check("raw response returned unchanged", "raw-json-response".equals(raw));

        // -------------------------------------------------------------
        // Interface contract: a failing provider propagates AIException
        // -------------------------------------------------------------
        AIProvider failing = complaint -> {
            throw new AIException("timeout after 20 seconds");
        };
        boolean threw = false;
        try {
            failing.analyzeComplaint("Pothole near the college gate");
        } catch (AIException e) {
            threw = "timeout after 20 seconds".equals(e.getMessage());
        }
        check("AIException propagates through the interface", threw);

        // -------------------------------------------------------------
        // Caller is forced to handle the checked exception (compile-time)
        // and can wrap lower-level causes into AIException
        // -------------------------------------------------------------
        AIProvider wrappingProvider = complaint -> {
            try {
                return doLowLevelCall();
            } catch (RuntimeException e) {
                throw new AIException("AI service could not be reached", e);
            }
        };
        boolean wrappedThroughInterface = false;
        try {
            wrappingProvider.analyzeComplaint("any complaint");
        } catch (AIException e) {
            wrappedThroughInterface = e.getCause() instanceof IllegalStateException;
        }
        check("cause wrapping works through the interface", wrappedThroughInterface);

        System.out.println();
        System.out.println("AI abstraction smoke test: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static String doLowLevelCall() {
        throw new IllegalStateException("simulated network failure");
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
