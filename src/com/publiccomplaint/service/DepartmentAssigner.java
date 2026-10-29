package com.publiccomplaint.service;

import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;

/**
 * Deterministic department assignment (docs/03_SDD.md section 22).
 *
 * <p>Java computes the suggested department by mapping the complaint category,
 * so the value never depends on AI wording. If the AI already returned a
 * department, Java normalizes it against this mapping: the deterministic value
 * is used whenever one exists (rule: the application is self-consistent, AI
 * text is treated as an untrusted hint). Only categories with no deterministic
 * mapping fall back to the AI's value.</p>
 *
 * <p>Mapping notes (docs conflict resolution, more-specific rules preferred,
 * labels consistent across the application per docs/03_SDD.md section 22):</p>
 *
 * <ul>
 *   <li>ELECTRICITY and STREETLIGHT both map to ELECTRICAL_DEPARTMENT, exactly
 *       as docs/02_SRS.md FR-016 and docs/05_AI_INTEGRATION.md section 12
 *       require.</li>
 *   <li>WASTE maps to WASTE_DEPARTMENT (docs/05 section 12; the SRS example
 *       "WASTE_MANAGEMENT" and the module example "SANITATION_DEPARTMENT" are
 *       alternative label spellings of the same recommendation).</li>
 *   <li>PARK maps to PARK_DEPARTMENT (docs/05 section 12; SDD's "Parks
 *       Department" is the same recommendation in display wording).</li>
 *   <li>OTHER maps to GENERAL_ADMINISTRATION (SDD's "General/Public Services").
 *       The mock provider's earlier "MUNICIPAL_OFFICE" placeholder was aligned
 *       to this label.</li>
 *   <li>TRAFFIC → TRAFFIC_DEPARTMENT, PUBLIC_SAFETY → PUBLIC_SAFETY_DEPARTMENT
 *       (SDD section 22).</li>
 * </ul>
 *
 * <p>This is an application-internal RECOMMENDATION only. It does not represent
 * an actual government assignment or real jurisdiction (docs/02_SRS.md FR-016,
 * docs/05_AI_INTEGRATION.md section 12, rule 31).</p>
 *
 * <p>Stateless and deterministic: no AI calls, I/O, or GUI code.</p>
 */
public class DepartmentAssigner {

    /**
     * @return the deterministic suggested department for the category
     * @throws IllegalArgumentException if the category is null
     */
    public String assignDepartment(Category category) {
        if (category == null) {
            throw new IllegalArgumentException("category must not be null");
        }
        switch (category) {
            case ROAD: return "ROAD_DEPARTMENT";
            case WATER: return "WATER_DEPARTMENT";
            case ELECTRICITY: return "ELECTRICAL_DEPARTMENT";
            case STREETLIGHT: return "ELECTRICAL_DEPARTMENT";
            case WASTE: return "WASTE_DEPARTMENT";
            case DRAINAGE: return "DRAINAGE_DEPARTMENT";
            case TRAFFIC: return "TRAFFIC_DEPARTMENT";
            case PUBLIC_SAFETY: return "PUBLIC_SAFETY_DEPARTMENT";
            case PARK: return "PARK_DEPARTMENT";
            case OTHER: return "GENERAL_ADMINISTRATION";
            default: throw new IllegalArgumentException("unknown category: " + category);
        }
    }

    /**
     * Validates or overrides an AI-provided department using the deterministic
     * category mapping (docs/03_SDD.md section 22: "If the AI already provides
     * a department, Java may validate or normalize it").
     *
     * <p>The deterministic mapping wins whenever the category has one, so the
     * department is always consistent with the category (the AI's value is an
     * untrusted hint). Only OTHER falls back to the AI text when it is present
     * and non-blank; otherwise a generic recommendation is used.</p>
     *
     * @param analysis the AI analysis containing the category (and possibly a
     *                 department suggestion)
     * @return the recommended department for display and storage
     */
    public String resolveDepartment(AIAnalysisResult analysis) {
        if (analysis == null) {
            throw new IllegalArgumentException("analysis must not be null");
        }
        Category category = analysis.getCategory();
        if (category == null) {
            throw new IllegalArgumentException("analysis category must not be null");
        }

        if (category == Category.OTHER) {
            String aiDepartment = analysis.getDepartment();
            if (aiDepartment != null && !aiDepartment.isBlank()) {
                return aiDepartment.trim();
            }
            return "GENERAL_ADMINISTRATION";
        }
        return assignDepartment(category);
    }
}
