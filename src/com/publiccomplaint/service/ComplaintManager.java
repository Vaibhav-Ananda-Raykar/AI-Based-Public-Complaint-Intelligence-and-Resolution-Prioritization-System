package com.publiccomplaint.service;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.priority.PriorityStrategy;
import com.publiccomplaint.storage.ComplaintStore;
import com.publiccomplaint.storage.StorageException;
import java.util.List;

/**
 * Main application service: coordinates the core complaint workflow
 * (docs/03_SDD.md section 20) without containing any implementation details.
 *
 * <pre>
 * User complaint
 *     ↓
 * ComplaintValidator          (rejects invalid input)
 *     ↓
 * Generate unique id (CMP-nnnn)
 *     ↓
 * AIAnalyzer                  (AI call + strict response validation)
 *     ↓
 * DepartmentAssigner          (deterministic recommendation, overrides AI text)
 *     ↓
 * SimilarityDetector          (Java-derived recurrence, component-based)
 *     ↓
 * PriorityStrategy            (deterministic weighted score, relations input)
 *     ↓
 * Complaint.applyAnalysis     (analysis + priority, status ANALYZED)
 *     ↓
 * ComplaintStore.upsert     (persist — JSON file or MySQL database)
 *     ↓
 * Return completed complaint
 * </pre>
 *
 * <p>Recurrence is computed from COMPONENTS (text, location, category) instead
 * of a half-built {@link Complaint}: the model cannot carry an analysis
 * without a priority, so the comparison runs against the analysis result and
 * raw text before {@code applyAnalysis} (see
 * {@link SimilarityDetector#countRelatedComponents}).</p>
 *
 * <p>Dependencies are injected through the constructor. The manager contains
 * no Swing code, raw HTTP, JSON parsing, provider implementation, or
 * duplicated priority formula - it coordinates modules.</p>
 *
 * <p>Error handling: {@link ValidationException} (input), {@link AIException}
 * (provider/parser) and {@link StorageException} (file errors) propagate
 * meaningfully to the caller; nothing is swallowed silently.</p>
 *
 * <p>Not thread-safe; the GUI module will confine calls to one worker.</p>
 */
public class ComplaintManager {

    private final ComplaintValidator validator;
    private final AIAnalyzer analyzer;
    private final DepartmentAssigner departmentAssigner;
    private final SimilarityDetector similarityDetector;
    private final PriorityStrategy priorityStrategy;
    private final ComplaintStore store;

    /**
     * Creates the coordinator. All collaborators are injected; nulls rejected.
     * The store is the storage abstraction (JSON file store or MySQL store),
     * so the workflow is identical for both persistence backends.
     */
    public ComplaintManager(ComplaintValidator validator, AIAnalyzer analyzer,
                            DepartmentAssigner departmentAssigner,
                            SimilarityDetector similarityDetector,
                            PriorityStrategy priorityStrategy,
                            ComplaintStore store) {
        if (validator == null || analyzer == null || departmentAssigner == null
                || similarityDetector == null || priorityStrategy == null
                || store == null) {
            throw new IllegalArgumentException("no dependency may be null");
        }
        this.validator = validator;
        this.analyzer = analyzer;
        this.departmentAssigner = departmentAssigner;
        this.similarityDetector = similarityDetector;
        this.priorityStrategy = priorityStrategy;
        this.store = store;
    }

    /**
     * Runs the full workflow for one complaint text and location.
     *
     * @param complaintText raw user input
     * @param location      user-provided location (may be null/blank)
     * @return the completed, analyzed and persisted complaint
     * @throws ValidationException invalid complaint text (user-facing message)
     * @throws AIException         AI provider or response-validation failure
     * @throws StorageException    persistence failure
     */
    public Complaint processComplaint(String complaintText, String location)
            throws ValidationException, AIException, StorageException {
        // 1. Validation (meaning-preserving trim; user-facing errors otherwise)
        String validatedText = validator.validateAndNormalize(complaintText);

        // 2. Unique id, derived from the stored collection so numbering
        //    continues across application restarts.
        List<Complaint> existing = store.loadAll();
        String newId = nextComplaintId(existing);
        Complaint complaint = new Complaint(newId, validatedText, location);

        // 3-4. AI analysis + strict response validation (inside AIAnalyzer).
        AIAnalysisResult analysis = analyzer.analyze(validatedText);

        // 5. Department assignment: the deterministic recommendation replaces
        //    the AI hint; the immutable analysis is rebuilt with the final value
        //    so the stored complaint is always self-consistent.
        analysis = withDepartment(analysis, departmentAssigner.resolveDepartment(analysis));

        // 6-7. Similarity detection + recurrence (Java-derived, no AI).
        int recurrence = similarityDetector.countRelatedComponents(
                validatedText, complaint.getLocation(), analysis.getCategory(), existing);

        // 8. Priority calculation (deterministic formula in the priority module).
        //    The engine's parameter is the number of citizen reports of the SAME
        //    issue INCLUDING this complaint (1 = reported once), while recurrence
        //    counts only the other potentially related complaints — so +1.
        PriorityResult priority = priorityStrategy.calculatePriority(analysis, recurrence + 1);

        // 9-10. Attach results and persist.
        complaint.applyAnalysis(analysis, priority);
        store.upsert(complaint);

        // 11. Return the completed complaint.
        return complaint;
    }

    /**
     * Loads all complaints; the GUI reads complaint data through this service.
     */
    public List<Complaint> getComplaints() throws StorageException {
        return store.loadAll();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Rebuilds the immutable analysis with the resolved department. */
    private static AIAnalysisResult withDepartment(AIAnalysisResult analysis, String department) {
        return new AIAnalysisResult(analysis.getCategory(), analysis.getProblemType(),
                analysis.getLocation(), analysis.getSeverity(), analysis.getUrgency(),
                analysis.getSafetyRisk(), analysis.getAffectedPeople(),
                department, analysis.getSummary(), analysis.getSuggestedAction(),
                analysis.getSafetyOverride());
    }

    /**
     * Next id in the CMP-nnnn series: one higher than the highest existing
     * numeric suffix (four digits, zero-padded). Non-numeric or foreign id
     * formats do not participate in the counter.
     */
    private static String nextComplaintId(List<Complaint> existing) {
        int max = 0;
        for (Complaint complaint : existing) {
            String id = complaint.getId();
            if (id != null && id.startsWith("CMP-")) {
                try {
                    max = Math.max(max, Integer.parseInt(id.substring(4)));
                } catch (NumberFormatException ignored) {
                    // non-numeric suffixes do not participate in the counter
                }
            }
        }
        return String.format("CMP-%04d", max + 1);
    }
}
