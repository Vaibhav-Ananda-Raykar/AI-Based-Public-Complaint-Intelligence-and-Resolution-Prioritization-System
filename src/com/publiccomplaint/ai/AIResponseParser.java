package com.publiccomplaint.ai;

import com.eclipsesource.json.Json;
import com.eclipsesource.json.JsonObject;
import com.eclipsesource.json.JsonValue;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import java.util.Optional;

/**
 * Converts the raw AI response (JSON text) into a validated
 * {@link AIAnalysisResult} (docs/03_SDD.md section 15, docs/04_OOP_DESIGN.md
 * section 18).
 *
 * <p>SECURITY: AI output is UNTRUSTED EXTERNAL DATA. This parser only reads
 * values from it; nothing in the response is executed, evaluated, or allowed
 * to influence application logic before validation. Every field is checked
 * against the project's documented domain, and invalid responses are rejected
 * with {@link AIException} - invalid AI values are never silently replaced
 * with invented defaults (docs/03_SDD.md section 15: "must not silently accept
 * invalid AI data").</p>
 *
 * <p>Rejected responses include: malformed JSON, non-object JSON, missing
 * fields, non-string/non-numeric types, category outside the allowed list,
 * severity outside 1-10 or non-integer, invalid urgency/safety-risk values,
 * negative affected people, and empty text fields.</p>
 *
 * <p>Deliberate decisions:
 * <ul>
 *   <li>{@link AIException} is reused instead of creating AIResponseException
 *       - the exception hierarchy stays small (docs/03_SDD.md section 36).</li>
 *   <li>Unknown extra JSON fields are ignored (real providers may add fields),
 *       but a missing or invalid required field is always fatal.</li>
 *   <li>The response must be pure JSON; markdown fences or conversational
 *       text are rejected, matching the AI contract (docs/05_AI_INTEGRATION.md
 *       section 5).</li>
 * </ul></p>
 *
 * <p>Stateless and side-effect free: no network, no I/O, no GUI, no priority
 * calculation.</p>
 */
public class AIResponseParser {

    /** Parses and validates a raw AI response into an {@link AIAnalysisResult}. */
    public AIAnalysisResult parse(String rawResponse) throws AIException {
        if (rawResponse == null || rawResponse.trim().isEmpty()) {
            throw new AIException("AI response is empty.");
        }

        JsonObject root;
        try {
            JsonValue parsed = Json.parse(rawResponse);
            if (!parsed.isObject()) {
                throw new AIException("AI response is not a JSON object.");
            }
            root = parsed.asObject();
        } catch (com.eclipsesource.json.ParseException e) {
            throw new AIException("AI response is not valid JSON.", e);
        }

        Category category = requireCategory(root);
        String problemType = requireText(root, "problem_type");
        String location = requireText(root, "location");
        int severity = requireIntInRange(root, "severity",
                AIAnalysisResult.MIN_SEVERITY, AIAnalysisResult.MAX_SEVERITY);
        Urgency urgency = requireUrgency(root);
        SafetyRisk safetyRisk = requireSafetyRisk(root);
        int affectedPeople = requireIntInRange(root, "affected_people", 0, Integer.MAX_VALUE);
        String department = requireText(root, "department");
        String summary = requireText(root, "summary");
        String suggestedAction = requireText(root, "suggested_action");

        return new AIAnalysisResult(category, problemType, location, severity,
                urgency, safetyRisk, affectedPeople, department, summary, suggestedAction);
    }

    // ------------------------------------------------------------------
    // Field validation helpers (all failures throw AIException)
    // ------------------------------------------------------------------

    private static Category requireCategory(JsonObject root) throws AIException {
        String raw = requireText(root, "category");
        Optional<Category> parsed = Category.fromString(raw);
        if (parsed.isEmpty()) {
            throw new AIException("AI response has an invalid category: " + raw);
        }
        return parsed.get();
    }

    private static Urgency requireUrgency(JsonObject root) throws AIException {
        String raw = requireText(root, "urgency");
        Optional<Urgency> parsed = Urgency.fromString(raw);
        if (parsed.isEmpty()) {
            throw new AIException("AI response has an invalid urgency: " + raw);
        }
        return parsed.get();
    }

    private static SafetyRisk requireSafetyRisk(JsonObject root) throws AIException {
        String raw = requireText(root, "safety_risk");
        Optional<SafetyRisk> parsed = SafetyRisk.fromString(raw);
        if (parsed.isEmpty()) {
            throw new AIException("AI response has an invalid safety risk: " + raw);
        }
        return parsed.get();
    }

    /**
     * Requires a non-empty string field. Whitespace-only values are rejected;
     * the trimmed value is returned.
     */
    private static String requireText(JsonObject root, String field) throws AIException {
        JsonValue value = root.get(field);
        if (value == null) {
            throw new AIException("AI response is missing required field '" + field + "'.");
        }
        if (!value.isString()) {
            throw new AIException("AI response field '" + field + "' must be a string.");
        }
        String text = value.asString().trim();
        if (text.isEmpty()) {
            throw new AIException("AI response field '" + field + "' must not be empty.");
        }
        return text;
    }

    /**
     * Requires an integer field within [min, max]. Non-numeric types, decimal
     * numbers ("8.5"), and out-of-range values are all rejected; nothing is
     * clamped, rounded, or defaulted.
     */
    private static int requireIntInRange(JsonObject root, String field, int min, int max)
            throws AIException {
        JsonValue value = root.get(field);
        if (value == null) {
            throw new AIException("AI response is missing required field '" + field + "'.");
        }
        if (!value.isNumber()) {
            throw new AIException("AI response field '" + field + "' must be a number.");
        }
        int number;
        try {
            number = Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            throw new AIException("AI response field '" + field
                    + "' must be a whole number, got: " + value);
        }
        if (number < min || number > max) {
            throw new AIException("AI response field '" + field
                    + "' must be between " + min + " and " + max + ", got: " + number);
        }
        return number;
    }
}
