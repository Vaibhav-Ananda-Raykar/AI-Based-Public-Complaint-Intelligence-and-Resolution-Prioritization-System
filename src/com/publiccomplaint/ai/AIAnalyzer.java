package com.publiccomplaint.ai;

import com.publiccomplaint.model.AIAnalysisResult;

/**
 * Coordinates AI analysis (docs/03_SDD.md section 14, docs/04_OOP_DESIGN.md
 * section 22):
 *
 * <pre>
 * Complaint text
 *     ↓
 * AIProvider          (communication, injected - never hard-coded)
 *     ↓
 * JSON
 *     ↓
 * AIResponseParser    (validation of untrusted AI data, injected)
 *     ↓
 * AIAnalysisResult
 * </pre>
 *
 * <p>Dependencies are supplied through the constructor ({@code new AIAnalyzer(
 * provider, parser)}), so the analyzer works with any {@link AIProvider}
 * implementation - {@link MockAIProvider} today, the online provider later,
 * without code changes. This preserves interface-based polymorphism.</p>
 *
 * <p>AIAnalyzer does NOT calculate final priority, save complaint data, touch
 * Swing components, or assign workflows - it only coordinates and propagates
 * the meaningful {@link AIException}s produced by the provider or parser
 * (rule: every caught failure gets a meaningful response; nothing is
 * silently swallowed).</p>
 */
public class AIAnalyzer {

    private final AIProvider provider;
    private final AIResponseParser parser;

    /**
     * @param provider the AI communication layer (mock, online, ...)
     * @param parser   the response validation layer
     * @throws IllegalArgumentException if either dependency is null
     */
    public AIAnalyzer(AIProvider provider, AIResponseParser parser) {
        if (provider == null) {
            throw new IllegalArgumentException("provider must not be null");
        }
        if (parser == null) {
            throw new IllegalArgumentException("parser must not be null");
        }
        this.provider = provider;
        this.parser = parser;
    }

    /**
     * Sends the complaint text through the provider and returns the validated
     * analysis result.
     *
     * @param complaintText the complaint text to analyze
     * @return a fully validated {@link AIAnalysisResult}
     * @throws AIException if the provider fails (network, configuration) or
     *                     the response is missing/invalid - propagated, never
     *                     swallowed or replaced with defaults
     */
    public AIAnalysisResult analyze(String complaintText) throws AIException {
        if (complaintText == null || complaintText.trim().isEmpty()) {
            throw new AIException("Complaint text must not be empty before AI analysis.");
        }
        String rawResponse = provider.analyzeComplaint(complaintText);
        AIAnalysisResult parsed = parser.parse(rawResponse);
        /* Schema validation happens in the parser; this is the semantic check:
           a well-formed response must also be about THIS complaint. A response
           that misclassifies an obvious electrical hazard is rejected here, before
           any caller can store it (AIConsistencyException). */
        return AIAnalysisGuard.validate(complaintText, parsed);
    }
}
