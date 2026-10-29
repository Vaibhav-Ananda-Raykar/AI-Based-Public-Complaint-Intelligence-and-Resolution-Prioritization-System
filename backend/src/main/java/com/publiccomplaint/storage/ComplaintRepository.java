package com.publiccomplaint.storage;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data repository over the {@code complaints} table
 * ({@code database/schema_setup.sql}). Search runs as SQL against actual stored
 * data; dashboard aggregates are SQL group-bys — no in-memory copy of the
 * collection is kept anywhere.
 */
@Repository
public interface ComplaintRepository extends JpaRepository<ComplaintEntity, String> {

    /**
     * Combined search/filter in one SQL query: every parameter is optional
     * (null or blank = no filter). Text search runs over the complaint id,
     * description and location — the pages promise "search by ID" and every
     * portal lets the user paste a CMP-nnnn id; category/status/department/
     * priority run as exact matches.
     *
     * <p>Returns one page, not the whole register: a filter such as
     * "all ROAD complaints" grows without limit over time, so the caller always
     * passes a {@link Pageable} and receives the rows plus the total count of
     * matches (which Spring Data derives from this query).</p>
     */
    @Query("""
            SELECT e FROM ComplaintEntity e
            WHERE (:text IS NULL OR :text = ''
                   OR LOWER(e.id) LIKE LOWER(CONCAT('%', :text, '%'))
                   OR LOWER(e.description) LIKE LOWER(CONCAT('%', :text, '%'))
                   OR LOWER(e.location) LIKE LOWER(CONCAT('%', :text, '%')))
              AND (:status IS NULL OR :status = '' OR LOWER(e.status) = LOWER(:status))
              AND (:category IS NULL OR :category = '' OR LOWER(e.category) = LOWER(:category))
              AND (:department IS NULL OR :department = '' OR LOWER(e.department) = LOWER(:department))
              AND (:priority IS NULL OR :priority = '' OR LOWER(e.priorityLevel) = LOWER(:priority))
            """)
    Page<ComplaintEntity> search(@Param("text") String text,
                                 @Param("status") String status,
                                 @Param("category") String category,
                                 @Param("department") String department,
                                 @Param("priority") String priority,
                                 Pageable pageable);

    @Query("SELECT e FROM ComplaintEntity e WHERE e.userId = :userId " +
           "AND (:text IS NULL OR :text = '' OR LOWER(e.id) LIKE LOWER(CONCAT('%', :text, '%')) " +
           "OR LOWER(e.description) LIKE LOWER(CONCAT('%', :text, '%')) OR LOWER(e.location) LIKE LOWER(CONCAT('%', :text, '%'))) " +
           "AND (:status IS NULL OR :status = '' OR LOWER(e.status) = LOWER(:status)) " +
           "AND (:category IS NULL OR :category = '' OR LOWER(e.category) = LOWER(:category)) " +
           "AND (:department IS NULL OR :department = '' OR LOWER(e.department) = LOWER(:department)) " +
           "AND (:priority IS NULL OR :priority = '' OR LOWER(e.priorityLevel) = LOWER(:priority))")
    Page<ComplaintEntity> searchByUser(@Param("userId") Long userId, @Param("text") String text, @Param("status") String status, @Param("category") String category, @Param("department") String department, @Param("priority") String priority, Pageable pageable);

    /**
     * Most recently updated complaints routed to one department. Used by the
     * staff notification feed, which must stay bounded (a page of rows, not the
     * whole register) on a laptop-sized deployment.
     */
    @Query("SELECT e FROM ComplaintEntity e WHERE UPPER(e.department) = UPPER(:department) "
            + "ORDER BY e.updatedAt DESC")
    List<ComplaintEntity> recentByDepartment(@Param("department") String department, Pageable pageable);

    /** Most recently updated complaints system-wide, bounded by the page size. */
    @Query("SELECT e FROM ComplaintEntity e ORDER BY e.updatedAt DESC")
    List<ComplaintEntity> recentAll(Pageable pageable);

    /**
     * Every report of one shared issue, oldest first. The grouping service uses
     * this for the report count and for the "most serious report" that drives the
     * issue's priority; a group is a small set by construction, so no paging is
     * applied.
     */
    List<ComplaintEntity> findByIssueGroupIdOrderByCreatedAtAscIdAsc(String issueGroupId);

    /** How many reports are linked to one shared issue. */
    long countByIssueGroupId(String issueGroupId);

    /**
     * Report counts for a whole page of complaints in one query. The list pages
     * show "N reports" on every row, and a per-row count would be an N+1 read.
     */
    @Query("SELECT e.issueGroupId, COUNT(e) FROM ComplaintEntity e "
            + "WHERE e.issueGroupId IN :groupIds GROUP BY e.issueGroupId")
    List<Object[]> countByIssueGroupIds(@Param("groupIds") List<String> groupIds);

    /** Complaints per category (SQL group-by over stored rows). */
    @Query("SELECT e.category, COUNT(e) FROM ComplaintEntity e "
            + "WHERE e.category IS NOT NULL GROUP BY e.category")
    List<Object[]> countByCategory();

    /** Complaints per priority level (SQL group-by over stored rows). */
    @Query("SELECT e.priorityLevel, COUNT(e) FROM ComplaintEntity e "
            + "WHERE e.priorityLevel IS NOT NULL GROUP BY e.priorityLevel")
    List<Object[]> countByPriorityLevel();

    /** Complaints per status (SQL group-by over stored rows). */
    @Query("SELECT e.status, COUNT(e) FROM ComplaintEntity e GROUP BY e.status")
    List<Object[]> countByStatus();

    /**
     * Converts one row into the immutable classic {@link com.publiccomplaint.model.Complaint}
     * aggregate, re-attaching analysis + priority when present (the exact inverse
     * of the column mapping in {@code database/schema_setup.sql}).
     */
    default com.publiccomplaint.model.Complaint toDomain(ComplaintEntity e) {
        com.publiccomplaint.model.ComplaintStatus status;
        try {
            status = com.publiccomplaint.model.ComplaintStatus.valueOf(e.getStatus());
        } catch (RuntimeException ex) {
            /* Staff workflow statuses (RESOLVED, UNDER_REVIEW, ...) have no
               classic-domain counterpart; the similarity engine only needs a
               non-null status, so treat them as ANALYZED there. */
            status = com.publiccomplaint.model.ComplaintStatus.ANALYZED;
        }
        com.publiccomplaint.model.Complaint complaint = new com.publiccomplaint.model.Complaint(
                e.getId(), e.getDescription(), e.getLocation(), e.getCreatedAt(),
                status);
        if (hasCompleteAnalysis(e)) {
            complaint.applyAnalysis(
                    new com.publiccomplaint.model.AIAnalysisResult(
                            com.publiccomplaint.model.Category.valueOf(e.getCategory()),
                            e.getProblemType(),
                            e.getAnalysisLocation(),
                            e.getSeverity(),
                            com.publiccomplaint.model.Urgency.valueOf(e.getUrgency()),
                            com.publiccomplaint.model.SafetyRisk.valueOf(e.getSafetyRisk()),
                            e.getAffectedPeople(),
                            e.getDepartment(),
                            e.getSummary(),
                            e.getSuggestedAction(),
                            com.publiccomplaint.model.SafetyOverride.from(e.getSafetyOverride())),
                    new com.publiccomplaint.model.PriorityResult(e.getPriorityScore()));
        }
        return complaint;
    }

    /**
     * True when every analysis/priority column the classic aggregate needs is
     * present. The workflow attaches the analysis and the priority together, so
     * a stored row is either complete or not analyzed at all; a partially
     * filled row (legacy/seed data) is read as unanalyzed instead of failing
     * the whole load — the aggregate cannot be rebuilt from half an analysis.
     */
    private static boolean hasCompleteAnalysis(ComplaintEntity e) {
        return e.getCategory() != null
                && e.getSeverity() != null
                && e.getUrgency() != null
                && e.getSafetyRisk() != null
                && e.getAffectedPeople() != null
                && e.getPriorityScore() != null
                && notBlank(e.getProblemType())
                && notBlank(e.getAnalysisLocation())
                && notBlank(e.getDepartment())
                && notBlank(e.getSummary())
                && notBlank(e.getSuggestedAction());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
