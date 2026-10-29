package com.publiccomplaint.priority;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.PriorityResult;

/**
 * Strategy interface for priority calculation (docs/03_SDD.md section 16.1,
 * docs/04_OOP_DESIGN.md section 14).
 *
 * <p>The final priority is ALWAYS computed in Java from a validated
 * {@link AIAnalysisResult} - never by the AI (docs/05_AI_INTEGRATION.md
 * section 35, rule 28).</p>
 *
 * <p>Recurrence ("relations") is deliberately not part of the AI output. It is
 * supplied later by Java (docs/03_SDD.md sections 23-24) - today by
 * {@code IssueGroupingService}, which counts the persisted citizen reports of
 * the complaint's shared issue group - so both overloads exist: implementations
 * must support callers that have no recurrence data yet, while remaining open to
 * Java-derived report counts.</p>
 */
public interface PriorityStrategy {

    /**
     * Calculates the priority from an AI analysis alone.
     * Recurrence/relations contribution is absent (treated as not detected).
     *
     * @param analysis validated AI analysis of a complaint
     * @return priority result with score in 0-100, matching level, and a
     *         factor breakdown
     */
    PriorityResult calculatePriority(AIAnalysisResult analysis);

    /**
     * Calculates the priority including the Java-derived recurrence signal.
     *
     * @param analysis       validated AI analysis of a complaint
     * @param citizenReports number of citizen reports linked to the same shared
     *                       issue, including this complaint (1 = reported once),
     *                       as counted by Java similarity/grouping. The
     *                       contribution must be bounded and non-decreasing in
     *                       this value.
     * @return priority result with score in 0-100, matching level, and a
     *         factor breakdown
     */
    PriorityResult calculatePriority(AIAnalysisResult analysis, int citizenReports);
}
