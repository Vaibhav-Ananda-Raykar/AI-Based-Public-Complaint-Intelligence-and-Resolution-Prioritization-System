package com.publiccomplaint.issue;

import com.publiccomplaint.auth.AccountService;
import com.publiccomplaint.dto.IssueDtos.IssueCandidateDto;
import com.publiccomplaint.dto.IssueDtos.IssueDetailDto;
import com.publiccomplaint.dto.IssueDtos.IssueDto;
import com.publiccomplaint.dto.IssueDtos.IssueEventDto;
import com.publiccomplaint.dto.IssueDtos.IssueReportDto;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.StorageException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Read side of the shared-issue API: the issue list, one issue's detail (its
 * reports, its audit trail and its open review questions) and the review queue.
 *
 * <p>Everything is read from the database in a bounded number of queries - the
 * report count is aggregated in SQL, so a page of 500 issues costs one query
 * instead of 500 - and every payload is role-scoped before it is returned: an
 * officer only ever sees the issues routed to their own department, and the
 * filing citizen's display name is resolved only for administrators.</p>
 */
@Service
public class IssueQueryService {

    /** Largest page a caller may ask for. */
    private static final int MAX_PAGE_SIZE = 500;
    private static final int DEFAULT_PAGE_SIZE = 100;
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final String ISSUE_COLUMNS =
            "SELECT g.id, g.status, g.category, g.department, g.severity, g.priority_score, "
                    + "g.priority_level, g.assigned_officer_id, g.assigned_officer_name, "
                    + "g.assigned_at, g.created_at, g.updated_at, "
                    + "COUNT(c.id) AS report_count, "
                    + "COUNT(DISTINCT c.user_id) AS reporter_count, "
                    + "COALESCE(SUM(CASE WHEN c.group_link_state IN ('AUTO', 'SUBMITTED') "
                    + "         THEN 1 ELSE 0 END), 0) AS unconfirmed_reports, "
                    + "MAX(c.group_link_score) AS match_score, "
                    + "(SELECT COUNT(*) FROM app_data.issue_match_candidates mc "
                    + "  WHERE mc.candidate_group_id = g.id AND mc.state = 'PENDING') AS pending_matches "
                    + "FROM app_data.issue_groups g "
                    + "LEFT JOIN app_data.complaints c ON c.issue_group_id = g.id ";

    private static final String ISSUE_GROUP_BY =
            " GROUP BY g.id, g.status, g.category, g.department, g.severity, g.priority_score, "
                    + "g.priority_level, g.assigned_officer_id, g.assigned_officer_name, "
                    + "g.assigned_at, g.created_at, g.updated_at ";

    private final JdbcTemplate jdbc;
    private final IssueGroupEventRepository events;
    private final IssueMatchCandidateRepository candidates;
    private final AccountService accounts;

    public IssueQueryService(JdbcTemplate jdbc,
                             IssueGroupEventRepository events,
                             IssueMatchCandidateRepository candidates,
                             AccountService accounts) {
        this.jdbc = jdbc;
        this.events = events;
        this.candidates = candidates;
        this.accounts = accounts;
    }

    /** One bounded page of issues plus how many matched in total. */
    public record IssuePage(List<IssueDto> issues, long total, int limit, int offset) {
    }

    /**
     * Searches shared issues: one row per issue (never one row per report), newest
     * activity first, with the report count aggregated in SQL.
     *
     * @param scopeDepartment officer scope: when set, only that department's issues
     *                        can be returned, whatever the caller asked for
     */
    public IssuePage search(String text, String status, String category, String department,
                            String priority, String scopeDepartment,
                            Integer limit, Integer offset) throws StorageException {
        final int pageSize = limit == null ? DEFAULT_PAGE_SIZE
                : Math.min(Math.max(1, limit), MAX_PAGE_SIZE);
        int skip = offset == null ? 0 : Math.max(0, offset);
        skip = (skip / pageSize) * pageSize;
        try {
            List<Object> args = new ArrayList<>();
            StringBuilder where = buildFilters(text, status, category, department, priority,
                    scopeDepartment, args);
            if (scopeDepartment != null && !matchesScope(department, scopeDepartment)) {
                /* An officer asking for another department's issues gets an empty page,
                   not a silently re-scoped one. */
                return new IssuePage(List.of(), 0L, pageSize, skip);
            }
            Long total = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM app_data.issue_groups g WHERE " + where, Long.class,
                    args.toArray());
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(pageSize);
            pageArgs.add(skip);
            List<IssueDto> rows = jdbc.query(ISSUE_COLUMNS + " WHERE " + where + ISSUE_GROUP_BY
                            + " ORDER BY g.updated_at DESC, g.id DESC LIMIT ? OFFSET ?",
                    (rs, rowNum) -> new IssueDto(
                            rs.getString("id"),
                            rs.getString("status"),
                            rs.getString("category"),
                            rs.getString("department"),
                            toInt(rs, "severity"),
                            toInt(rs, "priority_score"),
                            rs.getString("priority_level"),
                            rs.getLong("pending_matches"),
                            rs.getInt("report_count"),
                            rs.getInt("reporter_count"),
                            rs.getInt("unconfirmed_reports"),
                            toInt(rs, "match_score"),
                            rs.getObject("assigned_officer_id") == null ? null
                                    : rs.getLong("assigned_officer_id"),
                            rs.getString("assigned_officer_name"),
                            iso(rs.getTimestamp("assigned_at")),
                            iso(rs.getTimestamp("created_at")),
                            iso(rs.getTimestamp("updated_at"))),
                    pageArgs.toArray());
            return new IssuePage(rows, total == null ? 0L : total, pageSize, skip);
        } catch (RuntimeException e) {
            throw new StorageException("Unable to search issues in the database.", e);
        }
    }

    /**
     * One issue with its reports, the grouping audit trail and its open review
     * questions.
     *
     * @param includeCitizenNames administrators only: an officer reviews an issue,
     *                            not the private identity of the citizens behind it
     */
    public IssueDetailDto detail(String issueId, boolean includeCitizenNames,
                                 String scopeDepartment) throws StorageException {
        try {
            List<Object> args = new ArrayList<>();
            StringBuilder where = buildFilters(null, null, null, null, null, null, args);
            where.append(" AND g.id = ?");
            args.add(issueId);
            List<IssueDto> found = jdbc.query(ISSUE_COLUMNS + " WHERE " + where + ISSUE_GROUP_BY,
                    (rs, rowNum) -> new IssueDto(
                            rs.getString("id"), rs.getString("status"), rs.getString("category"),
                            rs.getString("department"), toInt(rs, "severity"),
                            toInt(rs, "priority_score"), rs.getString("priority_level"),
                            rs.getLong("pending_matches"), rs.getInt("report_count"),
                            rs.getInt("reporter_count"), rs.getInt("unconfirmed_reports"),
                            toInt(rs, "match_score"),
                            rs.getObject("assigned_officer_id") == null ? null
                                    : rs.getLong("assigned_officer_id"),
                            rs.getString("assigned_officer_name"),
                            iso(rs.getTimestamp("assigned_at")),
                            iso(rs.getTimestamp("created_at")),
                            iso(rs.getTimestamp("updated_at"))),
                    args.toArray());
            if (found.isEmpty()) {
                return null;
            }
            IssueDto issue = found.get(0);
            if (scopeDepartment != null && !scopeDepartment.equals(canonical(issue.department()))) {
                return null;
            }
            return new IssueDetailDto(issue, reports(issueId, includeCitizenNames),
                    history(issueId), pendingMatches(issueId));
        } catch (RuntimeException e) {
            throw new StorageException("Unable to load issue " + issueId + " from the database.", e);
        }
    }

    /** The reports of one issue, oldest first. */
    public List<IssueReportDto> reports(String issueId, boolean includeCitizenNames) {
        List<ComplaintEntity> rows = jdbc.query(
                "SELECT id, status, category, problem_type, severity, urgency, safety_risk, "
                        + "location, priority_score, priority_level, group_link_state, "
                        + "group_link_score, created_at, updated_at, user_id "
                        + "FROM app_data.complaints WHERE issue_group_id = ? "
                        + "ORDER BY created_at ASC, id ASC",
                (rs, rowNum) -> {
                    ComplaintEntity row = new ComplaintEntity();
                    row.setId(rs.getString("id"));
                    row.setStatus(rs.getString("status"));
                    row.setCategory(rs.getString("category"));
                    row.setProblemType(rs.getString("problem_type"));
                    row.setSeverity(toInt(rs, "severity"));
                    row.setUrgency(rs.getString("urgency"));
                    row.setSafetyRisk(rs.getString("safety_risk"));
                    row.setLocation(rs.getString("location"));
                    row.setPriorityScore(toInt(rs, "priority_score"));
                    row.setPriorityLevel(rs.getString("priority_level"));
                    row.setGroupLinkState(rs.getString("group_link_state"));
                    row.setGroupLinkScore(toInt(rs, "group_link_score"));
                    Timestamp created = rs.getTimestamp("created_at");
                    row.setCreatedAt(created == null ? null : created.toLocalDateTime());
                    Timestamp updated = rs.getTimestamp("updated_at");
                    row.setUpdatedAt(updated == null ? null : updated.toLocalDateTime());
                    row.setUserId(rs.getObject("user_id") == null ? null : rs.getLong("user_id"));
                    return row;
                }, issueId);
        Map<Long, String> names = includeCitizenNames
                ? accounts.citizenNames(rows.stream().map(ComplaintEntity::getUserId)
                        .filter(java.util.Objects::nonNull).distinct().toList())
                : Map.of();
        List<IssueReportDto> result = new ArrayList<>();
        for (ComplaintEntity row : rows) {
            result.add(new IssueReportDto(row.getId(), row.getStatus(), row.getCategory(),
                    row.getProblemType(), row.getSeverity(), row.getUrgency(), row.getSafetyRisk(),
                    row.getLocation(), row.getPriorityScore(), row.getPriorityLevel(),
                    row.getGroupLinkState(), row.getGroupLinkScore(),
                    row.getCreatedAt() == null ? null : row.getCreatedAt().format(ISO),
                    row.getUpdatedAt() == null ? null : row.getUpdatedAt().format(ISO),
                    includeCitizenNames ? names.get(row.getUserId()) : null));
        }
        return result;
    }

    /** Full grouping history of one issue, oldest first. */
    public List<IssueEventDto> history(String issueId) {
        List<IssueEventDto> result = new ArrayList<>();
        for (IssueGroupEventEntity event : events.findByGroupIdOrderByCreatedAtAscIdAsc(issueId)) {
            result.add(new IssueEventDto(event.getEventType(), event.getActor(), event.getActorRole(),
                    event.getReason(), event.getDetail(),
                    event.getCreatedAt() == null ? null : event.getCreatedAt().format(ISO)));
        }
        return result;
    }

    /** Open review questions for one issue. */
    public List<IssueCandidateDto> pendingMatches(String issueId) {
        return toCandidateDtos(candidates.findByCandidateGroupIdOrderByCreatedAtDesc(issueId)
                .stream().filter(c -> IssueMatchCandidateEntity.PENDING.equals(c.getState()))
                .toList());
    }

    /** The review queue: uncertain matches waiting for a decision, newest first. */
    public List<IssueCandidateDto> reviewQueue(Integer limit) {
        int size = limit == null ? 100 : Math.min(Math.max(1, limit), MAX_PAGE_SIZE);
        return toCandidateDtos(candidates.findByStateOrderByCreatedAtDesc(
                IssueMatchCandidateEntity.PENDING, PageRequest.of(0, size)));
    }

    private List<IssueCandidateDto> toCandidateDtos(List<IssueMatchCandidateEntity> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<String> ids = rows.stream().map(IssueMatchCandidateEntity::getComplaintId)
                .distinct().toList();
        Map<String, String> summaries = new java.util.HashMap<>();
        /* One query for the whole queue rather than one per question. */
        String placeholders = String.join(",", ids.stream().map(id -> "?").toList());
        jdbc.query("SELECT id, description FROM app_data.complaints WHERE id IN ("
                        + placeholders + ")",
                rs -> { summaries.put(rs.getString("id"), rs.getString("description")); },
                ids.toArray());
        List<IssueCandidateDto> result = new ArrayList<>();
        for (IssueMatchCandidateEntity row : rows) {
            result.add(new IssueCandidateDto(row.getId(), row.getComplaintId(),
                    shorten(summaries.get(row.getComplaintId())), row.getCandidateGroupId(),
                    row.getTextScore(), row.getCombinedScore(), row.getState(),
                    row.getCreatedAt() == null ? null : row.getCreatedAt().format(ISO),
                    row.getDecidedAt() == null ? null : row.getDecidedAt().format(ISO),
                    row.getDecidedBy(), row.getDecisionReason()));
        }
        return result;
    }

    /** Number of open review questions system-wide (administrator dashboard). */
    public long pendingMatchCount() {
        return candidates.countByState(IssueMatchCandidateEntity.PENDING);
    }

    private static StringBuilder buildFilters(String text, String status, String category,
                                              String department, String priority,
                                              String scopeDepartment, List<Object> args) {
        StringBuilder where = new StringBuilder("1 = 1");
        String scope = scopeDepartment == null ? canonical(department) : scopeDepartment;
        if (scope != null) {
            where.append(" AND UPPER(g.department) = UPPER(?)");
            args.add(scope);
        }
        if (present(status)) {
            where.append(" AND UPPER(g.status) = UPPER(?)");
            args.add(status.trim());
        }
        if (present(category)) {
            where.append(" AND UPPER(g.category) = UPPER(?)");
            args.add(category.trim());
        }
        if (present(priority)) {
            where.append(" AND UPPER(g.priority_level) = UPPER(?)");
            args.add(priority.trim());
        }
        if (present(text)) {
            String like = "%" + text.trim().toLowerCase(Locale.ROOT) + "%";
            where.append(" AND (LOWER(g.id) LIKE ? OR EXISTS (SELECT 1 FROM app_data.complaints x "
                    + "WHERE x.issue_group_id = g.id AND (LOWER(x.id) LIKE ? "
                    + "OR LOWER(x.description) LIKE ? OR LOWER(x.location) LIKE ?)))");
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        return where;
    }

    private static boolean matchesScope(String department, String scopeDepartment) {
        String requested = canonical(department);
        return requested == null || requested.equals(scopeDepartment);
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    /** Canonical department token; mirrors the complaint API's normalization. */
    private static String canonical(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String canonical = value.trim().toUpperCase(Locale.ROOT)
                .replaceAll("\\s+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return canonical.contains("_") ? canonical : canonical + "_DEPARTMENT";
    }

    /**
     * Reads a nullable integer column without assuming its JDBC width: MySQL hands
     * back a TINYINT as an Integer but an unsigned INT or an aggregate (like the
     * computed match score) as a Long, and a hard cast would fail at runtime.
     */
    private static Integer toInt(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        Object value = rs.getObject(column);
        return value instanceof Number number ? number.intValue() : null;
    }

    private static String iso(Timestamp value) {
        return value == null ? null : value.toLocalDateTime().format(ISO);
    }

    private static String shorten(String value) {
        if (value == null) {
            return null;
        }
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() <= 120 ? flat : flat.substring(0, 117) + "...";
    }
}
