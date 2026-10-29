package com.publiccomplaint.service;

/**
 * Validates complaint input before any processing
 * (docs/03_SDD.md section 21, docs/02_SRS.md FR-004).
 *
 * <p>Length limits follow the documented recommendation of 10-2000 characters
 * (docs/05_AI_INTEGRATION.md section 38): short enough to keep requests small,
 * long enough for a meaningful complaint. No other content rules are imposed —
 * judging complaint content is the AI's job, not the validator's.</p>
 *
 * <p>This class performs input validation only. It never calls AI, calculates
 * priority, touches storage, or updates the GUI, so it can be tested in
 * isolation (docs/07_PROJECT_RULES.md rule 52).</p>
 */
public class ComplaintValidator {

    /** Minimum meaningful complaint length (docs/05_AI_INTEGRATION.md section 38). */
    public static final int MIN_COMPLAINT_LENGTH = 10;

    /** Maximum complaint length (docs/05_AI_INTEGRATION.md section 38). */
    public static final int MAX_COMPLAINT_LENGTH = 2000;

    /**
     * Validates the complaint text, throwing a user-actionable message on failure.
     *
     * @param complaintText raw text as entered by the user; may be null or blank
     * @throws ValidationException if the input is null, blank, too short, or too long
     */
    public void validate(String complaintText) throws ValidationException {
        if (complaintText == null || complaintText.trim().isEmpty()) {
            throw new ValidationException("Please enter a complaint description.");
        }
        String trimmed = complaintText.trim();
        if (trimmed.length() < MIN_COMPLAINT_LENGTH) {
            throw new ValidationException("Please describe the complaint in more detail (at least "
                    + MIN_COMPLAINT_LENGTH + " characters).");
        }
        if (trimmed.length() > MAX_COMPLAINT_LENGTH) {
            throw new ValidationException("Complaint description is too long. Please limit it to "
                    + MAX_COMPLAINT_LENGTH + " characters.");
        }
    }

    /**
     * Validates the complaint text and returns the normalized text.
     *
     * <p>Normalization is limited to trimming outer whitespace, so the meaning of
     * valid input is never changed (internal spacing and wording are preserved).</p>
     *
     * @return the validated complaint text without outer whitespace
     * @throws ValidationException if the input fails validation
     */
    public String validateAndNormalize(String complaintText) throws ValidationException {
        validate(complaintText);
        return complaintText.trim();
    }
}
