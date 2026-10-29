package com.publiccomplaint.ai;

/**
 * Raised when a syntactically valid AI response contradicts the complaint text
 * (docs/05_AI_INTEGRATION.md sections 7-13).
 *
 * <p>Distinct from a generic {@link AIException} on purpose: a malformed or
 * missing response may succeed on a retry, but a response that classifies an
 * obvious electrical hazard as a water shortage will not improve by asking the
 * same provider again. The analysis worker therefore flags the complaint for
 * human review immediately instead of retrying, and nothing from the
 * contradicting response is written to the complaint.</p>
 */
public class AIConsistencyException extends AIException {

    public AIConsistencyException(String message) {
        super(message);
    }
}
