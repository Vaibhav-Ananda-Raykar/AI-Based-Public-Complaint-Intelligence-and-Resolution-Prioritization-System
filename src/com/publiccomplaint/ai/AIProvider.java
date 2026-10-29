package com.publiccomplaint.ai;

/**
 * Abstraction over the external AI service (docs/05_AI_INTEGRATION.md section 20,
 * docs/03_SDD.md section 12.1, docs/04_OOP_DESIGN.md sections 11-12).
 *
 * <p>The application depends on this interface, never on a specific AI company
 * or SDK, so implementations can be swapped (online, mock, future local)
 * without redesigning the rest of the system.</p>
 *
 * <p>Implementations return the RAW AI response text (typically JSON). They are
 * responsible only for communication: building the request, sending it, and
 * returning the model output. Parsing/validation into an
 * {@link com.publiccomplaint.model.AIAnalysisResult} belongs to a later layer,
 * as does priority calculation, storage, and any GUI work.</p>
 *
 * <p>No network request exists yet (Module 5 scope): the online provider will
 * be added later using the built-in {@code java.net.http.HttpClient}.</p>
 */
public interface AIProvider {

    /**
     * Sends a complaint text to the AI service and returns the raw response.
     *
     * @param complaintText the validated complaint text to analyze
     * @return the raw AI response (typically JSON text)
     * @throws AIException if the provider fails (configuration, network, API,
     *                     or timeout errors); never silently swallowed
     */
    String analyzeComplaint(String complaintText) throws AIException;
}
