package com.publiccomplaint.issue;

import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.OfficerDirectory;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyOverride;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.priority.PriorityStrategy;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.service.SimilarityDetector.SimilarMatch;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintEntityMapper;
import com.publiccomplaint.storage.ComplaintRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Groups the reports that describe the SAME public issue into one shared issue,
 * and owns the group-level state that every report then follows.
 *
 * <h2>Why the reports are grouped instead of replaced</h2>
 * Each citizen keeps their own complaint row - their own text, their own AI
 * analysis and their own original severity - and that row points at an
 * {@code issue_groups} row. The group carries what is genuinely shared: the
 * authoritative workflow status, the department, the assignment and the
 * group-level priority. Nothing is deleted, merged away or hidden, and the report
 * count is always a {@code COUNT(*)} over the linked rows, so it cannot drift.
 *
 * <h2>How a report is matched to an issue</h2>
 * <ol>
 *   <li><b>Identical text (submission time).</b> Two reports with the same
 *       normalized text and location are the same report; the
 *       {@code issue_group_fingerprints} primary key makes that claim atomic, so
 *       simultaneous submissions of the same text cannot open two groups.</li>
 *   <li><b>Strong similarity (analysis time).</b> Once the report has been
 *       analysed, the existing deterministic {@link SimilarityDetector} compares
 *       its category, text and location with the reports of the candidate issues
 *       in a bounded window. A strong match (combined score at or above
 *       {@link #STRONG_THRESHOLD} with a text overlap at or above
 *       {@link #STRONG_MIN_TEXT_SIMILARITY}) links the report to that issue.</li>
 *   <li><b>Uncertain similarity.</b> Anything above the detector's
 *       "potentially related" threshold but below the strong band is NOT merged:
 *       it is queued in {@code issue_match_candidates} for an authorized
 *       administrator to confirm or reject (docs/07_PROJECT_RULES.md rule 32).</li>
 *   <li><b>Nothing similar.</b> The report keeps its own single-report issue.</li>
 * </ol>
 *
 * <h2>Shared status</h2>
 * The group's status is the authority. Every member carries it, except a report
 * that is still waiting for its analysis: that one keeps the
 * {@code PENDING_ANALYSIS} token so the queue stays truthful and so its late
 * analysis is not discarded as "staff work" by {@code AnalysisResultWriter}. Read
 * paths always report the group's status, which is why every citizen tracking one
 * of the reports sees the same status.
 *
 * <h2>Report count and priority</h2>
 * The priority contribution counts <b>independent citizen reports</b> - distinct
 * citizen accounts - so one citizen cannot raise an issue's priority by filing the
 * same report repeatedly. The component itself is the documented bounded log
 * curve in {@code RuleBasedPriority}, and it is recomputed from the persisted
 * membership (never incremented), so repeated requests cannot inflate it.
 */
@Service
public class IssueGroupingService {

    private static final Logger log = LoggerFactory.getLogger(IssueGroupingService.class);

    /** Combined similarity at or above which a report is linked automatically. */
    public static final int STRONG_THRESHOLD = 70;
    /** Text overlap required for an automatic link (shared evidence, not category alone). */
    public static final int STRONG_MIN_TEXT_SIMILARITY = 55;
    /** ISS-nnnn width; the column is VARCHAR(12). */
    private static final int MAX_ISSUE_NUMBER = 9999;
    /** Striped in-process locks that serialise the submissions of one report text. */
    private static final int CLAIM_LOCK_STRIPES = 64;

    /** Link state: the report's text created the group. */
    public static final String LINK_LEADER = "LEADER";
    /** Link state: identical report text submitted while the group already existed. */
    public static final String LINK_SUBMITTED = "SUBMITTED";
    /** Link state: linked automatically by a strong similarity match. */
    public static final String LINK_AUTO = "AUTO";
    /** Link state: an administrator confirmed an uncertain match. */
    public static final String LINK_CONFIRMED = "CONFIRMED";
    /** Link state: an administrator merged/linked the report by hand. */
    public static final String LINK_MANUAL = "MANUAL";
    /** Link state: separated from another issue by an administrator. */
    public static final String LINK_SPLIT = "SPLIT";
    /** Link state: grouped by the data migration. */
    public static final String LINK_MIGRATED = "MIGRATED";

    /** The status a report carries while its analysis is still queued. */
    public static final String PENDING_ANALYSIS = "PENDING_ANALYSIS";

    private final ComplaintRepository complaints;
    private final IssueGroupRepository groups;
    private final IssueGroupFingerprintRepository fingerprints;
    private final IssueGroupEventRepository events;
    private final IssueMatchCandidateRepository candidates;
    private final SimilarityDetector similarityDetector;
    private final PriorityStrategy priorityStrategy;
    private final OfficerDirectory officers;
    private final JdbcTemplate jdbc;
    private final int candidateWindow;
    /** One lock per stripe ({@link #CLAIM_LOCK_STRIPES}); see {@link #claimLockFor}. */
    private final Object[] claimLocks = new Object[CLAIM_LOCK_STRIPES];
    {
        for (int i = 0; i < claimLocks.length; i++) {
            claimLocks[i] = new Object();
        }
    }

    public IssueGroupingService(ComplaintRepository complaints,
                                IssueGroupRepository groups,
                                IssueGroupFingerprintRepository fingerprints,
                                IssueGroupEventRepository events,
                                IssueMatchCandidateRepository candidates,
                                SimilarityDetector similarityDetector,
                                PriorityStrategy priorityStrategy,
                                OfficerDirectory officers,
                                JdbcTemplate jdbc,
                                @Value("${app.similarity.candidate-window:500}") int candidateWindow) {
        this.complaints = complaints;
        this.groups = groups;
        this.fingerprints = fingerprints;
        this.events = events;
        this.candidates = candidates;
        this.similarityDetector = similarityDetector;
        this.priorityStrategy = priorityStrategy;
        this.officers = officers;
        this.jdbc = jdbc;
        this.candidateWindow = Math.max(1, candidateWindow);
    }

    /* ==================================================================
       Fingerprints
       ================================================================== */

    /**
     * The identity of a report's text: SHA-256 over the normalized description and
     * location. Two reports that describe the same thing in the same words produce
     * the same fingerprint, which is the database-enforced "these are one report"
     * claim.
     *
     * <p>Normalization: lowercase, every run of characters that is not a letter or
     * a digit becomes one space, and the result is trimmed. The data migration
     * computes the very same value in SQL, so upgraded and fresh databases agree
     * on which reports are identical.</p>
     */
    public static String fingerprint(String description, String location) {
        String normalized = normalizeForFingerprint(description) + "|" + normalizeForFingerprint(location);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            /* SHA-256 is mandatory in every Java platform; this cannot happen. */
            throw new IllegalStateException("SHA-256 is unavailable in this JVM.", e);
        }
    }

    private static String normalizeForFingerprint(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /* ==================================================================
       Submission: identical reports join the same issue immediately
       ================================================================== */

    /**
     * Links a freshly stored complaint to its issue group, creating the group when
     * the report's text is new. Runs inside the caller's transaction, so the
     * complaint row and its membership commit together.
     *
     * <p>Inexact wording is deliberately left alone here: a paraphrase cannot be
     * judged before the AI has produced the category, so those reports start as
     * their own issue and are matched during analysis.</p>
     *
     * @return the group the complaint now belongs to
     */
    @Transactional
    public String claimForSubmission(ComplaintEntity row, LocalDateTime now) {
        String fp = fingerprint(row.getDescription(), row.getLocation());
        /* Submissions of the SAME text are serialised here. Without this, two
           simultaneous reports of one issue each create an issue and one of them has
           to be withdrawn, and deleting a just-created issue cascades into the
           complaints membership index - which is exactly the lock cycle that made a
           burst of identical submissions deadlock. Serialising the text means the
           second submission simply finds the first one's issue and joins it. */
        synchronized (claimLockFor(fp)) {
            /* A LOCKING read, so a rival submission that is still committing is waited
               out rather than missed: under REPEATABLE READ a plain read would not see
               its not-yet-committed claim row and would open a duplicate issue. */
            String existingGroup = jdbc.query(
                    "SELECT group_id FROM app_data.issue_group_fingerprints "
                            + "WHERE fingerprint = ? FOR UPDATE",
                    (java.sql.ResultSet rs) -> rs.next() ? rs.getString(1) : null, fp);
            if (existingGroup != null) {
                return linkToExistingClaim(row, existingGroup, now);
            }

            String groupId = nextGroupReference();
            IssueGroupEntity group = new IssueGroupEntity();
            group.setId(groupId);
            group.setStatus(PENDING_ANALYSIS);
            group.setRepresentativeComplaintId(row.getId());
            group.setCreatedAt(now);
            group.setUpdatedAt(now);
            /* Flush: the native claim below references this row through a foreign key
               and JdbcTemplate cannot flush the JPA session on the caller's behalf. */
            groups.saveAndFlush(group);

            /* The claim is written with a NULL complaint id on purpose: the report must
               NOT be flushed before its issue is decided, or its NULL-membership row
               would enter the issue_group index before the issue is known. The report
               is written exactly once, below, already carrying its issue. */
            jdbc.update("INSERT INTO app_data.issue_group_fingerprints "
                            + "(fingerprint, group_id, complaint_id, created_at) "
                            + "VALUES (?, ?, NULL, ?)",
                    fp, groupId, now);

            row.setIssueGroupId(groupId);
            row.setGroupLinkState(LINK_LEADER);
            row.setGroupLinkScore(null);
            complaints.saveAndFlush(row);
            /* Now that the report exists, the claim can name it (audit). */
            jdbc.update("UPDATE app_data.issue_group_fingerprints SET complaint_id = ? "
                    + "WHERE fingerprint = ?", row.getId(), fp);

            recordEvent(groupId, row.getId(), IssueGroupEventEntity.GROUP_CREATED, "system",
                    "SYSTEM",
                    "Issue opened from the first report of this text and location.",
                    "link=new_group", now);
            return groupId;
        }
    }

    /**
     * The in-process lock that serialises the submissions of one report text. It is
     * striped (a fixed array indexed by the fingerprint's hash) so it costs bounded
     * memory no matter how many distinct texts the register accumulates, while the
     * fingerprints of two DIFFERENT reports almost never share a stripe.
     */
    private Object claimLockFor(String fingerprint) {
        return claimLocks[Math.floorMod(fingerprint.hashCode(), claimLocks.length)];
    }

    /**
     * Attaches a report to the issue that already owns its text. The issue row is
     * locked BEFORE the report is written: the report's foreign key takes a shared
     * lock on the issue, and asking for the exclusive lock afterwards would let two
     * simultaneous submissions of the same issue deadlock while upgrading it.
     */
    private String linkToExistingClaim(ComplaintEntity row, String groupId, LocalDateTime now) {
        lockGroups(groupId);
        row.setIssueGroupId(groupId);
        row.setGroupLinkState(LINK_SUBMITTED);
        row.setGroupLinkScore(null);
        complaints.saveAndFlush(row);
        recordEvent(groupId, row.getId(), IssueGroupEventEntity.AUTO_LINKED, "system", "SYSTEM",
                "Identical report text submitted for the same location.",
                "link=fingerprint report_count_before=" + countReports(groupId), now);
        recomputeGroupPriority(groupId);
        return groupId;
    }

    /* ==================================================================
       Analysis: strong matches link, ambiguous ones are queued for review
       ================================================================== */

    /** What the similarity evidence says about one report against the existing issues. */
    public record MatchDecision(Kind kind, String groupId, int textScore, int combinedScore,
                                String detail) {

        public enum Kind {
            /** Link the report to {@code groupId}. */
            STRONG,
            /** Queue {@code groupId} for an administrator's decision; do not link yet. */
            UNCERTAIN,
            /** Keep the report on its own issue. */
            NONE
        }

        static MatchDecision none() {
            return new MatchDecision(Kind.NONE, null, 0, 0, "No issue above the similarity threshold.");
        }
    }

    /**
     * Compares an analysed report with the reports of the existing issues and
     * decides whether it should join one of them.
     *
     * <p>Read-only: it never writes, so it can run before the analysis is applied
     * and simply be discarded if the caller's transaction does not commit. Only two
     * scores are used - text overlap (dominant) and combined similarity with
     * category and location - and both a shared category and a shared department
     * are explicitly NOT sufficient on their own.</p>
     */
    public MatchDecision decideMatch(ComplaintEntity row, AIAnalysisResult analysis) {
        String ownGroup = row.getIssueGroupId();
        List<Object[]> rows = candidateReports(row.getId(), ownGroup);
        Map<String, SimilarMatch> bestPerGroup = new LinkedHashMap<>();
        for (Object[] candidateRow : rows) {
            String groupId = (String) candidateRow[15];
            if (groupId == null || groupId.equals(ownGroup)) {
                continue;
            }
            com.publiccomplaint.model.Complaint candidate = toDomainCandidate(candidateRow);
            Optional<SimilarMatch> match = similarityDetector.compareComponents(
                    row.getDescription(), row.getLocation(), analysis.getCategory(), candidate);
            if (match.isEmpty()) {
                continue;
            }
            SimilarMatch found = match.get();
            SimilarMatch current = bestPerGroup.get(groupId);
            if (current == null || found.getCombinedScore() > current.getCombinedScore()) {
                bestPerGroup.put(groupId, found);
            }
        }

        SimilarMatch best = null;
        String bestGroup = null;
        for (Map.Entry<String, SimilarMatch> entry : bestPerGroup.entrySet()) {
            SimilarMatch match = entry.getValue();
            if (best == null || match.getCombinedScore() > best.getCombinedScore()
                    || (match.getCombinedScore() == best.getCombinedScore()
                        && match.getTextScore() > best.getTextScore())) {
                best = match;
                bestGroup = entry.getKey();
            }
        }
        if (best == null) {
            return MatchDecision.none();
        }

        String detail = "text=" + best.getTextScore() + " combined=" + best.getCombinedScore()
                + " vs " + best.getComplaint().getId() + " in " + bestGroup;
        if (best.getCombinedScore() >= STRONG_THRESHOLD
                && best.getTextScore() >= STRONG_MIN_TEXT_SIMILARITY) {
            return new MatchDecision(MatchDecision.Kind.STRONG, bestGroup,
                    best.getTextScore(), best.getCombinedScore(), detail);
        }
        if (best.isPotentiallyRelated()) {
            return new MatchDecision(MatchDecision.Kind.UNCERTAIN, bestGroup,
                    best.getTextScore(), best.getCombinedScore(), detail);
        }
        return MatchDecision.none();
    }

    /**
     * Writes a finished analysis onto its report and performs every grouping
     * consequence in ONE transaction: the report is linked to the issue the
     * evidence points at, the issue's priority is recalculated from its persisted
     * reports, and the shared status is advanced to match.
     *
     * <p>This is the single place where a report stops being
     * {@code PENDING_ANALYSIS}. It is <b>idempotent</b>: a row that is no longer
     * awaiting analysis - because it was already analysed, or because staff moved
     * it on while it waited - is left untouched and reported as {@code false}, so a
     * retry cannot produce a second status transition, a duplicated link or a
     * second notification.</p>
     *
     * @return true when this call applied the analysis
     */
    @Transactional
    public boolean applyAnalysisResult(String complaintId, AIAnalysisResult analysis) {
        return applyAnalysisResult(complaintId, analysis, null);
    }

    /**
     * Same write, additionally recording why a human must review the report.
     * The reason lives in {@code review_reason} and never replaces the
     * citizen's description or the AI summary.
     */
    @Transactional
    public boolean applyAnalysisResult(String complaintId, AIAnalysisResult analysis,
                                       String reviewReason) {
        if (analysis == null) {
            throw new IllegalArgumentException("analysis must not be null");
        }
        ComplaintEntity row = complaints.findById(complaintId).orElse(null);
        if (row == null) {
            log.warn("Complaint {} no longer exists; skipping analysis result.", complaintId);
            return false;
        }
        if (!PENDING_ANALYSIS.equalsIgnoreCase(row.getStatus())) {
            log.info("Complaint {} is already at status {}; the analysis result is discarded "
                    + "instead of overwriting staff work.", complaintId, row.getStatus());
            return false;
        }

        LocalDateTime now = LocalDateTime.now();
        MatchDecision decision = decideMatch(row, analysis);
        if (decision.kind() == MatchDecision.Kind.STRONG) {
            linkToIssue(row, decision, now);
        } else {
            /* Exclusive lock BEFORE the report is written: the report's foreign key
               takes a shared lock on its issue, and asking for the exclusive lock
               afterwards would let two analyses of the same issue deadlock while
               upgrading it. */
            lockGroups(row.getIssueGroupId());
            /* Not strong enough to merge: keep the report on its own issue and, when
               the evidence is ambiguous, ask an administrator to decide. */
            claimFingerprint(row, row.getIssueGroupId(), now);
            if (decision.kind() == MatchDecision.Kind.UNCERTAIN) {
                queueCandidate(row.getId(), decision, now);
                recordEvent(row.getIssueGroupId(), row.getId(),
                        IssueGroupEventEntity.UNCERTAIN_MATCH, "system", "SYSTEM",
                        "Similarity was not strong enough to merge automatically; queued for review.",
                        decision.detail() + " candidate=" + decision.groupId(), now);
            }
        }

        /* The analysis is stored on the report: its own AI severity stays untouched,
           the priority is filled in below from the shared issue. */
        ComplaintEntityMapper.applyAnalysisFields(row, analysis, null, null, "ANALYZED", now);
        row.setReviewReason(reviewReason == null || reviewReason.isBlank()
                ? null : truncate(reviewReason, 300));
        complaints.saveAndFlush(row);

        PriorityUpdate update = recomputeGroupPriority(row.getIssueGroupId());
        IssueGroupEntity group = groups.findById(row.getIssueGroupId()).orElse(null);
        String shared = group == null ? "ANALYZED"
                : statusAfterAnalysis("ANALYZED", group.getStatus());
        row.setStatus(shared);
        row.setUpdatedAt(now);
        complaints.save(row);
        if (group != null && !shared.equalsIgnoreCase(group.getStatus())) {
            /* The issue moves on with its new report (a single analysed report makes
               the issue ANALYZED), and every other report follows. */
            propagateStatus(group.getId(), shared, "system", "SYSTEM", null, now);
        }
        log.info("Analysed {} into issue {}: category={}, severity={}, issue_priority={} "
                        + "(independent reports={}), shared_status={}",
                complaintId, row.getIssueGroupId(), analysis.getCategory(), analysis.getSeverity(),
                update == null ? null : update.score(), update == null ? 0 : update.reporters(),
                shared);
        return true;
    }

    /** Moves one report into the issue a strong match points at. */
    private void linkToIssue(ComplaintEntity row, MatchDecision decision, LocalDateTime now) {
        String target = decision.groupId();
        if (target == null || target.equals(row.getIssueGroupId())) {
            claimFingerprint(row, row.getIssueGroupId(), now);
            return;
        }
        /* Lock both issues in ascending id order so two reports that match each
           other's issue cannot deadlock while interleaving the membership update. */
        lockGroups(target, row.getIssueGroupId());
        IssueGroupEntity targetGroup = groups.findById(target).orElse(null);
        if (targetGroup == null) {
            log.warn("Matched issue {} disappeared before report {} could be linked.", target, row.getId());
            claimFingerprint(row, row.getIssueGroupId(), now);
            return;
        }
        String ownGroup = row.getIssueGroupId();
        row.setIssueGroupId(target);
        row.setGroupLinkState(LINK_AUTO);
        row.setGroupLinkScore(decision.combinedScore());
        complaints.saveAndFlush(row);

        /* The report's own text joins the target's fingerprint claims, so a later
           identical submission is linked here instead of recreating a group. */
        claimFingerprint(row, target, now);

        recordEvent(target, row.getId(), IssueGroupEventEntity.AUTO_LINKED, "system", "SYSTEM",
                "Strong similarity match: the report was attached to this issue.",
                decision.detail(), now);

        dissolveIfEmpty(ownGroup, target, now);
    }

    /**
     * Queues one ambiguous (report, issue) pair for review. Idempotent: the pair
     * is unique, so a retried analysis cannot fill the review queue with copies of
     * the same question.
     */
    @Transactional
    public void queueCandidate(String complaintId, MatchDecision decision, LocalDateTime now) {
        if (decision.groupId() == null) {
            return;
        }
        if (candidates.findByComplaintIdAndCandidateGroupId(complaintId, decision.groupId()).isPresent()) {
            return;
        }
        IssueMatchCandidateEntity candidate = new IssueMatchCandidateEntity();
        candidate.setComplaintId(complaintId);
        candidate.setCandidateGroupId(decision.groupId());
        candidate.setTextScore(decision.textScore());
        candidate.setCombinedScore(decision.combinedScore());
        candidate.setState(IssueMatchCandidateEntity.PENDING);
        candidate.setCreatedAt(now);
        candidates.save(candidate);
    }

    /* ==================================================================
       Group priority and shared status
       ================================================================== */

    /** The group-level priority that was calculated, with the inputs it used. */
    public record PriorityUpdate(String groupId, int reports, int reporters, int score,
                                 String level) {
    }

    /**
     * Recalculates one issue's priority from its persisted reports and writes the
     * result to the group and to every member report.
     *
     * <p>The analysis used is the <b>most serious report</b> in the issue (urgency,
     * then safety risk, then severity, then affected people): a single credible
     * emergency report must never be diluted by quieter reports of the same issue,
     * and the AI-assessed severity of each report is left untouched on its own row.
     * The report count is the number of distinct citizen accounts, so one citizen
     * cannot raise the priority by reporting repeatedly. Because the input is
     * counted from the rows rather than incremented, calling this method twice
     * always produces the same score.</p>
     *
     * @return the applied priority, or {@code null} when the issue has no analysed
     *         report yet (nothing is invented before the AI has classified a report)
     */
    @Transactional
    public PriorityUpdate recomputeGroupPriority(String groupId) {
        IssueGroupEntity group = groups.findByIdForUpdate(groupId).orElse(null);
        if (group == null) {
            return null;
        }
        List<ComplaintEntity> members = complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(groupId);
        int reports = members.size();
        if (reports == 0) {
            return null;
        }
        int reporters = (int) members.stream()
                .map(ComplaintEntity::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .count();
        int reportsForPriority = Math.max(1, reporters);

        Optional<AIAnalysisResult> mostSerious = members.stream()
                .map(IssueGroupingService::analysisOf)
                .flatMap(Optional::stream)
                .max(MOST_SERIOUS);
        if (mostSerious.isEmpty()) {
            /* Every member is still waiting for analysis: nothing to prioritise yet. */
            return null;
        }

        AIAnalysisResult analysis = mostSerious.get();
        PriorityResult priority = priorityStrategy.calculatePriority(analysis, reportsForPriority);
        LocalDateTime now = LocalDateTime.now();

        boolean changed = !Objects.equals(group.getPriorityScore(), priority.getScore())
                || !Objects.equals(group.getPriorityLevel(), priority.getLevel().name())
                || !Objects.equals(group.getSeverity(), analysis.getSeverity());
        group.setCategory(analysis.getCategory().name());
        group.setDepartment(analysis.getDepartment());
        group.setSeverity(analysis.getSeverity());
        group.setPriorityScore(priority.getScore());
        group.setPriorityLevel(priority.getLevel().name());
        group.setUpdatedAt(now);
        groups.save(group);

        for (ComplaintEntity member : members) {
            /* The member keeps its own AI severity and its own text; the priority it
               displays is the shared issue priority, and related_count records how
               many independent reports produced it. */
            member.setPriorityScore(priority.getScore());
            member.setPriorityLevel(priority.getLevel().name());
            member.setRelatedCount(reportsForPriority);
            member.setUpdatedAt(now);
        }
        complaints.saveAll(members);

        if (changed) {
            recordEvent(groupId, null, IssueGroupEventEntity.PRIORITY_RECALCULATED, "system", "SYSTEM",
                    "Issue priority recalculated from its reports.",
                    "reports=" + reports + " independent_reports=" + reportsForPriority
                            + " severity=" + analysis.getSeverity()
                            + " score=" + priority.getScore()
                            + " level=" + priority.getLevel().name(), now);
        }
        return new PriorityUpdate(groupId, reports, reporters, priority.getScore(),
                priority.getLevel().name());
    }

    /**
     * Sets the authoritative status of an issue and mirrors it onto every member
     * report, so all citizens tracking one of the reports see the same status.
     *
     * <p>A member whose analysis is still queued keeps {@code PENDING_ANALYSIS}:
     * the queue must stay truthful, and discarding its late analysis as "staff
     * work" would leave the report unclassified. Those members adopt the shared
     * status when their analysis lands, and read paths report the group's status
     * meanwhile.</p>
     *
     * @param remark citizen-visible status remark written to every member report
     *               (may be null); internal notes never travel through here
     */
    @Transactional
    public String propagateStatus(String groupId, String newStatus, String actor, String actorRole,
                                  String remark, LocalDateTime now) {
        IssueGroupEntity group = groups.findByIdForUpdate(groupId).orElse(null);
        if (group == null) {
            return null;
        }
        String status = newStatus.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        String previous = group.getStatus();
        group.setStatus(status);
        group.setUpdatedAt(now);
        groups.save(group);

        List<ComplaintEntity> members = complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(groupId);
        for (ComplaintEntity member : members) {
            if (!PENDING_ANALYSIS.equalsIgnoreCase(member.getStatus())) {
                member.setStatus(status);
            }
            member.setUpdatedAt(now);
        }
        complaints.saveAll(members);

        if (remark != null && !remark.isBlank()) {
            writeRemarkToMembers(members, remark.trim(), actor, now);
        }
        if (!status.equals(previous)) {
            recordEvent(groupId, null, IssueGroupEventEntity.STATUS_CHANGED, actor, actorRole,
                    "Shared issue status changed.",
                    "from=" + previous + " to=" + status + " reports=" + members.size(), now);
        }
        return status;
    }

    /**
     * Adds a citizen-visible remark to the timeline of EVERY report of one issue.
     * Used when staff comment on the issue itself rather than on a single report, so
     * all the citizens who reported it read the same update.
     */
    @Transactional
    public void shareRemark(String groupId, String text, String actor, String actorRole,
                            LocalDateTime now) {
        if (groupId == null || text == null || text.isBlank()) {
            return;
        }
        List<ComplaintEntity> members =
                complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(groupId);
        if (members.isEmpty()) {
            return;
        }
        String trimmed = text.trim();
        writeRemarkToMembers(members, trimmed, actor, now);
        recordEvent(groupId, null, IssueGroupEventEntity.STATUS_REMARK, actor, actorRole,
                "Shared issue remark.", trimmed, now);
    }

    /**
     * Mirrors an administrator's classification correction onto the whole issue.
     *
     * <p>Category, routing and priority label belong to the issue, not to one of its
     * reports: correcting them on any report would otherwise leave the other reports
     * of the same issue describing it differently. Each parameter may be null to
     * leave the corresponding field unchanged.</p>
     */
    @Transactional
    public void propagateClassification(String groupId, String category, String department,
                                        String priorityLevel, String actor, String actorRole,
                                        LocalDateTime now) {
        if (groupId == null || (category == null && department == null && priorityLevel == null)) {
            return;
        }
        IssueGroupEntity group = groups.findByIdForUpdate(groupId).orElse(null);
        if (group == null) {
            return;
        }
        if (category != null) {
            group.setCategory(category);
        }
        if (department != null) {
            group.setDepartment(department);
        }
        if (priorityLevel != null) {
            group.setPriorityLevel(priorityLevel);
        }
        group.setUpdatedAt(now);
        groups.save(group);

        List<ComplaintEntity> members = complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(groupId);
        for (ComplaintEntity member : members) {
            if (category != null) {
                member.setCategory(category);
            }
            if (department != null) {
                member.setDepartment(department);
            }
            if (priorityLevel != null) {
                member.setPriorityLevel(priorityLevel);
            }
            member.setUpdatedAt(now);
        }
        complaints.saveAll(members);
        recordEvent(groupId, null, IssueGroupEventEntity.PRIORITY_RECALCULATED, actor, actorRole,
                "Issue classification corrected by staff.",
                "category=" + (category == null ? "unchanged" : category)
                        + " department=" + (department == null ? "unchanged" : department)
                        + " priority_level=" + (priorityLevel == null ? "unchanged" : priorityLevel)
                        + " reports=" + members.size(), now);
    }

    /**
     * Assigns (or clears) the officer handling an issue, after validating that the
     * officer is an active officer of the department the issue is routed to. The
     * assignment is mirrored onto every report, so an officer's queue and the
     * citizen's tracking view agree on who is working the issue.
     *
     * @param officerId the officer to assign, or {@code null}/0 to clear the
     *                  assignment
     */
    @Transactional
    public void assignOfficer(String groupId, Long officerId, LocalDateTime now) {
        IssueGroupEntity group = groups.findByIdForUpdate(groupId).orElse(null);
        if (group == null) {
            throw new IllegalArgumentException("Unknown issue group: " + groupId);
        }
        if (officerId == null || officerId == 0L) {
            propagateAssignment(groupId, null, null, now);
            return;
        }
        OfficerDirectory.Officer officer = officers.findActive(officerId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No active officer account with id " + officerId + "."));
        String officerDepartment = canonicalDepartment(officer.department());
        String issueDepartment = canonicalDepartment(group.getDepartment());
        if (issueDepartment != null && officerDepartment != null
                && !issueDepartment.equals(officerDepartment)) {
            throw new IllegalArgumentException(officer.fullName() + " does not belong to "
                    + group.getDepartment() + ".");
        }
        propagateAssignment(groupId, officer.id(), officer.fullName(), now);
    }

    private static String canonicalDepartment(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String canonical = value.trim().toUpperCase(Locale.ROOT)
                .replaceAll("\\s+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return canonical.contains("_") ? canonical : canonical + "_DEPARTMENT";
    }

    /** Mirrors an assignment onto the issue and every report of it. */
    @Transactional
    public void propagateAssignment(String groupId, Long officerId, String officerName,
                                    LocalDateTime now) {
        IssueGroupEntity group = groups.findByIdForUpdate(groupId).orElse(null);
        if (group == null) {
            return;
        }
        group.setAssignedOfficerId(officerId);
        group.setAssignedOfficerName(officerName);
        group.setAssignedAt(officerId == null ? null : now);
        group.setUpdatedAt(now);
        groups.save(group);

        List<ComplaintEntity> members = complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(groupId);
        for (ComplaintEntity member : members) {
            member.setAssignedOfficerId(officerId);
            member.setAssignedOfficerName(officerName);
            member.setAssignedAt(officerId == null ? null : now);
            member.setUpdatedAt(now);
        }
        complaints.saveAll(members);
        recordEvent(groupId, null, IssueGroupEventEntity.ASSIGNED, null, null,
                officerId == null ? "Issue unassigned." : "Issue assigned to an officer.",
                officerName == null ? "officer=none" : "officer=" + officerName
                        + " reports=" + members.size(), now);
    }

    /* ==================================================================
       Administrative operations
       ================================================================== */

    /**
     * Merges one issue into another: the absorbed issue's reports, fingerprint
     * claims, audit trail and open review questions all move to the surviving
     * issue, and the priorities of both are recalculated from the combined
     * membership. Rejecting is not offered as an alternative here - separating
     * wrongly merged reports is what {@link #split} is for.
     */
    @Transactional
    public void merge(String sourceGroupId, String targetGroupId, String reason, AccountPrincipal actor) {
        if (sourceGroupId == null || targetGroupId == null || sourceGroupId.equals(targetGroupId)) {
            throw new IllegalArgumentException("Merging requires two different issues.");
        }
        /* Lock in a stable order so two simultaneous merges cannot deadlock. */
        String first = sourceGroupId.compareTo(targetGroupId) < 0 ? sourceGroupId : targetGroupId;
        String second = first.equals(sourceGroupId) ? targetGroupId : sourceGroupId;
        IssueGroupEntity lockedFirst = groups.findByIdForUpdate(first).orElse(null);
        IssueGroupEntity lockedSecond = groups.findByIdForUpdate(second).orElse(null);
        if (lockedFirst == null || lockedSecond == null) {
            throw new IllegalArgumentException("Unknown issue group in merge request.");
        }
        IssueGroupEntity source = sourceGroupId.equals(first) ? lockedFirst : lockedSecond;
        IssueGroupEntity target = targetGroupId.equals(first) ? lockedFirst : lockedSecond;
        LocalDateTime now = LocalDateTime.now();
        String actorName = actorName(actor);
        String actorRole = actor == null ? null : actor.getRole();

        List<ComplaintEntity> moved = complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(sourceGroupId);
        for (ComplaintEntity member : moved) {
            member.setIssueGroupId(targetGroupId);
            if (!LINK_LEADER.equals(member.getGroupLinkState())) {
                member.setGroupLinkState(LINK_MANUAL);
            }
            member.setUpdatedAt(now);
        }
        complaints.saveAll(moved);

        jdbc.update("UPDATE app_data.issue_group_fingerprints SET group_id = ? WHERE group_id = ?",
                targetGroupId, sourceGroupId);
        /* Open questions about the absorbed issue are re-pointed at the survivor;
           a pair that already exists there is dropped instead of duplicated. */
        jdbc.update("UPDATE IGNORE app_data.issue_match_candidates SET candidate_group_id = ? "
                + "WHERE candidate_group_id = ? AND state = 'PENDING'", targetGroupId, sourceGroupId);
        jdbc.update("UPDATE app_data.issue_match_candidates SET candidate_group_id = ? "
                + "WHERE candidate_group_id = ?", targetGroupId, sourceGroupId);
        jdbc.update("UPDATE app_data.issue_group_events SET group_id = ? WHERE group_id = ?",
                targetGroupId, sourceGroupId);

        if (target.getRepresentativeComplaintId() == null) {
            target.setRepresentativeComplaintId(source.getRepresentativeComplaintId());
        }
        target.setUpdatedAt(now);
        groups.save(target);

        recordEvent(targetGroupId, null, IssueGroupEventEntity.MERGED, actorName, actorRole,
                reason == null || reason.isBlank() ? "Issues merged by an administrator." : reason,
                "absorbed=" + sourceGroupId + " moved_reports=" + moved.size(), now);

        /* The absorbed issue disappears as a distinct issue: it has no reports left.
           Its audit trail and claims now belong to the survivor. */
        groups.delete(source);

        recomputeGroupPriority(targetGroupId);
        propagateStatusIfBehind(targetGroupId, now);
    }

    /**
     * Separates reports from an issue into a new one. Each resulting issue keeps a
     * valid status and its own priority, and both sides are audited.
     *
     * @param complaintIds reports to move out (they must belong to the issue)
     * @return the reference of the new issue
     */
    @Transactional
    public String split(String groupId, List<String> complaintIds, String reason, AccountPrincipal actor) {
        if (complaintIds == null || complaintIds.isEmpty()) {
            throw new IllegalArgumentException("A split requires at least one report.");
        }
        IssueGroupEntity original = groups.findByIdForUpdate(groupId).orElse(null);
        if (original == null) {
            throw new IllegalArgumentException("Unknown issue group: " + groupId);
        }
        List<ComplaintEntity> all = complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(groupId);
        List<ComplaintEntity> moved = new ArrayList<>();
        List<String> wanted = complaintIds.stream().map(String::trim).toList();
        for (ComplaintEntity member : all) {
            if (wanted.contains(member.getId())) {
                moved.add(member);
            }
        }
        if (moved.size() != wanted.size()) {
            throw new IllegalArgumentException(
                    "Every report in a split must belong to the issue being split.");
        }
        if (moved.size() == all.size()) {
            throw new IllegalArgumentException(
                    "A split must leave at least one report on the original issue; "
                            + "to separate every report, merge them into another issue instead.");
        }

        LocalDateTime now = LocalDateTime.now();
        String actorName = actorName(actor);
        String actorRole = actor == null ? null : actor.getRole();
        String newGroupId = nextGroupReference();

        IssueGroupEntity created = new IssueGroupEntity();
        created.setId(newGroupId);
        /* The new issue starts at the furthest-along status of the reports that left,
           so no report is ever rolled back to an earlier workflow state. */
        String movedStatus = moved.stream()
                .map(ComplaintEntity::getStatus)
                .filter(Objects::nonNull)
                .max(Comparator.comparingInt(IssueStatusRank::rank))
                .orElse(original.getStatus());
        created.setStatus(PENDING_ANALYSIS.equalsIgnoreCase(movedStatus) ? movedStatus
                : IssueStatusRank.furthest(original.getStatus(), movedStatus));
        created.setRepresentativeComplaintId(moved.get(0).getId());
        created.setAssignedOfficerId(original.getAssignedOfficerId());
        created.setAssignedOfficerName(original.getAssignedOfficerName());
        created.setAssignedAt(original.getAssignedAt());
        created.setCreatedAt(now);
        created.setUpdatedAt(now);
        /* Flush: the native fingerprint update below references this row through a
           foreign key and JdbcTemplate cannot flush the JPA session on its behalf. */
        groups.saveAndFlush(created);

        for (ComplaintEntity member : moved) {
            member.setIssueGroupId(newGroupId);
            member.setGroupLinkState(LINK_SPLIT);
            member.setGroupLinkScore(null);
            member.setUpdatedAt(now);
        }
        complaints.saveAll(moved);

        for (ComplaintEntity member : moved) {
            jdbc.update("UPDATE app_data.issue_group_fingerprints SET group_id = ? "
                    + "WHERE complaint_id = ?", newGroupId, member.getId());
            claimFingerprint(member, newGroupId, now);
        }

        recordEvent(groupId, null, IssueGroupEventEntity.SPLIT, actorName, actorRole,
                reason == null || reason.isBlank() ? "Reports separated by an administrator." : reason,
                "moved=" + String.join(",", wanted) + " into=" + newGroupId + " remaining="
                        + (all.size() - moved.size()), now);
        recordEvent(newGroupId, null, IssueGroupEventEntity.SPLIT, actorName, actorRole,
                reason == null || reason.isBlank() ? "Issue created by splitting another issue." : reason,
                "from=" + groupId + " reports=" + moved.size(), now);

        recomputeGroupPriority(groupId);
        recomputeGroupPriority(newGroupId);
        log.info("Split {} report(s) out of issue {} into {} ({})",
                moved.size(), groupId, newGroupId, actorName);
        return newGroupId;
    }

    /**
     * Confirms an uncertain match: the report is merged into the issue an
     * administrator judged to be the same one.
     */
    @Transactional
    public void confirmCandidate(long candidateId, String reason, AccountPrincipal actor) {
        IssueMatchCandidateEntity candidate = decideCandidate(candidateId, reason, actor,
                IssueMatchCandidateEntity.CONFIRMED);
        ComplaintEntity row = complaints.findById(candidate.getComplaintId()).orElse(null);
        if (row == null) {
            throw new IllegalArgumentException("The report of this match no longer exists.");
        }
        IssueGroupEntity target = groups.findByIdForUpdate(candidate.getCandidateGroupId())
                .orElseThrow(() -> new IllegalArgumentException("The matched issue no longer exists."));
        LocalDateTime now = LocalDateTime.now();
        String previousGroup = row.getIssueGroupId();

        row.setIssueGroupId(target.getId());
        row.setGroupLinkState(LINK_CONFIRMED);
        row.setGroupLinkScore(candidate.getCombinedScore());
        row.setUpdatedAt(now);
        complaints.save(row);
        claimFingerprint(row, target.getId(), now);

        recordEvent(target.getId(), row.getId(), IssueGroupEventEntity.CANDIDATE_CONFIRMED,
                actorName(actor), actor == null ? null : actor.getRole(),
                candidate.getDecisionReason() == null
                        ? "Confirmed by an administrator as the same issue." : candidate.getDecisionReason(),
                "text=" + candidate.getTextScore() + " combined=" + candidate.getCombinedScore(), now);

        dissolveIfEmpty(previousGroup, target.getId(), now);
        recomputeGroupPriority(target.getId());
        propagateStatusIfBehind(target.getId(), now);
    }

    /** Rejects an uncertain match: the reports stay on their own issues. */
    @Transactional
    public void rejectCandidate(long candidateId, String reason, AccountPrincipal actor) {
        IssueMatchCandidateEntity candidate = decideCandidate(candidateId, reason, actor,
                IssueMatchCandidateEntity.REJECTED);
        recordEvent(candidate.getCandidateGroupId(), candidate.getComplaintId(),
                IssueGroupEventEntity.CANDIDATE_REJECTED, actorName(actor),
                actor == null ? null : actor.getRole(),
                candidate.getDecisionReason() == null
                        ? "Rejected by an administrator: judged a different issue."
                        : candidate.getDecisionReason(),
                "text=" + candidate.getTextScore() + " combined=" + candidate.getCombinedScore(),
                LocalDateTime.now());
    }

    private IssueMatchCandidateEntity decideCandidate(long candidateId, String reason,
                                                      AccountPrincipal actor, String state) {
        IssueMatchCandidateEntity candidate = candidates.findById(candidateId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown match candidate: " + candidateId));
        if (!IssueMatchCandidateEntity.PENDING.equals(candidate.getState())) {
            throw new IllegalArgumentException(
                    "This match was already " + candidate.getState().toLowerCase(Locale.ROOT) + ".");
        }
        candidate.setState(state);
        candidate.setDecidedAt(LocalDateTime.now());
        candidate.setDecidedBy(actorName(actor));
        candidate.setDecisionReason(reason == null || reason.isBlank() ? null : reason.trim());
        return candidates.save(candidate);
    }

    /**
     * Keeps the shared status of an issue at least as far along as the statuses of
     * its reports. Called after membership changes so a newly linked report can
     * never pull an in-progress issue back to "analysed".
     */
    @Transactional
    public void propagateStatusIfBehind(String groupId, LocalDateTime now) {
        IssueGroupEntity group = groups.findByIdForUpdate(groupId).orElse(null);
        if (group == null) {
            return;
        }
        List<ComplaintEntity> members = complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc(groupId);
        if (members.isEmpty()) {
            return;
        }
        String furthest = group.getStatus();
        boolean pendingOnly = true;
        for (ComplaintEntity member : members) {
            String status = member.getStatus();
            if (status == null || PENDING_ANALYSIS.equalsIgnoreCase(status)) {
                continue;
            }
            pendingOnly = false;
            furthest = IssueStatusRank.furthest(furthest, status);
        }
        if (pendingOnly) {
            return;
        }
        if (!Objects.equals(furthest, group.getStatus())) {
            propagateStatus(groupId, furthest, "system", "SYSTEM",
                    null, now);
            return;
        }
        for (ComplaintEntity member : members) {
            if (!PENDING_ANALYSIS.equalsIgnoreCase(member.getStatus())
                    && !furthest.equalsIgnoreCase(member.getStatus())) {
                member.setStatus(furthest);
                member.setUpdatedAt(now);
                complaints.save(member);
            }
        }
    }

    /* ==================================================================
       Read helpers used by the complaint and issue APIs
       ================================================================== */

    /**
     * Shared information about the issue a complaint belongs to: the authoritative
     * status, the report counts and the group-level classification. Never contains
     * any other citizen's identity - counts only, so it is safe for citizens.
     */
    public record IssueSummary(String groupId, String status, int reportCount, int reporterCount,
                               String department, Integer severity, Integer priorityScore,
                               String priorityLevel, String assignedOfficerName,
                               Long assignedOfficerId, String assignedAt) {
    }

    /** Summary of one issue, or empty when the complaint has no group yet. */
    public Optional<IssueSummary> summaryFor(String groupId) {
        if (groupId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(groups.findById(groupId).map(group -> {
            Counts counts = countsFor(groupId);
            return toSummary(group, counts);
        }).orElse(null));
    }

    /**
     * Summaries for a whole page of complaints in two queries (never one query per
     * row), so the report count can be shown on every list without an N+1 read.
     */
    public Map<String, IssueSummary> summariesFor(List<String> groupIds) {
        List<String> ids = groupIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<String, IssueGroupEntity> found = new LinkedHashMap<>();
        for (IssueGroupEntity group : groups.findAllById(ids)) {
            found.put(group.getId(), group);
        }
        Map<String, Counts> counts = countsFor(ids);
        Map<String, IssueSummary> result = new LinkedHashMap<>();
        for (Map.Entry<String, IssueGroupEntity> entry : found.entrySet()) {
            result.put(entry.getKey(), toSummary(entry.getValue(),
                    counts.getOrDefault(entry.getKey(), new Counts(0, 0))));
        }
        return result;
    }

    /** Number of reports linked to one issue. */
    public long countReports(String groupId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_data.complaints WHERE issue_group_id = ?",
                Long.class, groupId);
        return count == null ? 0L : count;
    }

    private record Counts(int reports, int reporters) {
    }

    private Map<String, Counts> countsFor(List<String> groupIds) {
        Map<String, Counts> counts = new LinkedHashMap<>();
        if (groupIds.isEmpty()) {
            return counts;
        }
        String placeholders = String.join(",", groupIds.stream().map(id -> "?").toList());
        jdbc.query("SELECT issue_group_id, COUNT(*) AS reports, "
                        + "COUNT(DISTINCT user_id) AS reporters FROM app_data.complaints "
                        + "WHERE issue_group_id IN (" + placeholders + ") GROUP BY issue_group_id",
                rs -> {
                    counts.put(rs.getString("issue_group_id"),
                            new Counts(rs.getInt("reports"), rs.getInt("reporters")));
                },
                groupIds.toArray());
        return counts;
    }

    private Counts countsFor(String groupId) {
        Counts counts = countsFor(List.of(groupId)).get(groupId);
        return counts == null ? new Counts(0, 0) : counts;
    }

    private static IssueSummary toSummary(IssueGroupEntity group, Counts counts) {
        return new IssueSummary(group.getId(), group.getStatus(), counts.reports(),
                counts.reporters(), group.getDepartment(), group.getSeverity(),
                group.getPriorityScore(), group.getPriorityLevel(),
                group.getAssignedOfficerName(), group.getAssignedOfficerId(),
                group.getAssignedAt() == null ? null : group.getAssignedAt().toString());
    }

    /** True when the given status is one of the tokens the workflow accepts. */
    public static boolean isWorkflowStatus(String value) {
        return IssueStatusRank.isWorkflowStatus(value);
    }

    /** The furthest-along of two workflow statuses (used when reports are merged). */
    public static String furthestStatus(String left, String right) {
        return IssueStatusRank.furthest(left, right);
    }

    /** The status a report adopts once its analysis is applied. */
    public static String statusAfterAnalysis(String currentStatus, String groupStatus) {
        String base = IssueStatusRank.furthest(currentStatus, "ANALYZED");
        return IssueStatusRank.furthest(base, groupStatus);
    }

    /* ==================================================================
       Internals
       ================================================================== */

    /**
     * The candidate reports a new report is compared against: analysed complaints
     * of other issues, most recently updated first, bounded by
     * {@code app.similarity.candidate-window} so the comparison cost stays flat as
     * the register grows.
     */
    private List<Object[]> candidateReports(String ownComplaintId, String ownGroupId) {
        return jdbc.query(
                "SELECT c.id, c.description, c.location, c.category, c.problem_type, "
                        + "c.analysis_location, c.severity, c.urgency, c.safety_risk, "
                        + "c.affected_people, c.department, c.summary, c.suggested_action, "
                        + "c.priority_score, c.created_at, c.issue_group_id "
                        + "FROM app_data.complaints c "
                        + "WHERE c.analyzed_at IS NOT NULL AND c.issue_group_id IS NOT NULL "
                        + "AND c.id <> ? AND (c.issue_group_id <> ? OR ? IS NULL) "
                        + "ORDER BY c.updated_at DESC LIMIT ?",
                (rs, rowNum) -> new Object[]{
                        rs.getString("id"), rs.getString("description"), rs.getString("location"),
                        rs.getString("category"), rs.getString("problem_type"),
                        rs.getString("analysis_location"), rs.getObject("severity"),
                        rs.getString("urgency"), rs.getString("safety_risk"),
                        rs.getObject("affected_people"), rs.getString("department"),
                        rs.getString("summary"), rs.getString("suggested_action"),
                        rs.getObject("priority_score"), rs.getTimestamp("created_at"),
                        rs.getString("issue_group_id")},
                ownComplaintId, ownGroupId, ownGroupId, candidateWindow);
    }

    /**
     * Takes the exclusive lock on the given issues in ascending id order. Every
     * multi-issue operation locks through here, so lock acquisition has one global
     * order and two concurrent transactions cannot form a lock cycle.
     */
    private void lockGroups(String... groupIds) {
        java.util.TreeSet<String> ordered = new java.util.TreeSet<>();
        for (String id : groupIds) {
            if (id != null && !id.isBlank()) {
                ordered.add(id);
            }
        }
        for (String id : ordered) {
            groups.findByIdForUpdate(id);
        }
    }

    /**
     * Rebuilds the AI analysis of one stored report from its own columns.
     *
     * <p>It deliberately does NOT read through
     * {@link ComplaintRepository#toDomain}: that projection only re-attaches an
     * analysis once the PRIORITY is present, and the priority is exactly what this
     * service is about to compute from the issue's membership. Going through it
     * would make the priority unreachable (and every new report unprioritised).</p>
     */
    private static Optional<AIAnalysisResult> analysisOf(ComplaintEntity row) {
        if (row == null || row.getAnalyzedAt() == null || row.getCategory() == null
                || row.getSeverity() == null || row.getUrgency() == null
                || row.getSafetyRisk() == null || row.getAffectedPeople() == null
                || row.getProblemType() == null || row.getDepartment() == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new AIAnalysisResult(
                    com.publiccomplaint.model.Category.valueOf(row.getCategory()),
                    row.getProblemType(), row.getAnalysisLocation(), row.getSeverity(),
                    Urgency.valueOf(row.getUrgency()), SafetyRisk.valueOf(row.getSafetyRisk()),
                    row.getAffectedPeople(), row.getDepartment(), row.getSummary(),
                    row.getSuggestedAction(),
                    SafetyOverride.from(row.getSafetyOverride())));
        } catch (RuntimeException ex) {
            /* A legacy row with an unknown token is treated as unanalyzed rather than
               breaking the whole priority recalculation. */
            return Optional.empty();
        }
    }

    /**
     * JDBC hands back an integer column as whichever {@link Number} its width maps
     * to (Integer for TINYINT, Long for an unsigned INT or an aggregate), so the
     * value is normalized instead of cast.
     */
    private static Integer toInt(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    /** Rebuilds a stored candidate row as the classic aggregate the detector reads. */
    private static com.publiccomplaint.model.Complaint toDomainCandidate(Object[] row) {
        String id = (String) row[0];
        String description = (String) row[1];
        String location = (String) row[2];
        com.publiccomplaint.model.Complaint complaint =
                new com.publiccomplaint.model.Complaint(id, description, location,
                        ((java.sql.Timestamp) row[14]).toLocalDateTime(),
                        com.publiccomplaint.model.ComplaintStatus.ANALYZED);
        Integer severity = toInt(row[6]);
        Integer affectedPeople = toInt(row[9]);
        Integer priorityScore = toInt(row[13]);
        if (severity != null && affectedPeople != null && priorityScore != null
                && row[3] != null && row[7] != null && row[8] != null) {
            complaint.applyAnalysis(new AIAnalysisResult(
                    com.publiccomplaint.model.Category.valueOf((String) row[3]),
                    (String) row[4], (String) row[5], severity,
                    Urgency.valueOf((String) row[7]), SafetyRisk.valueOf((String) row[8]),
                    affectedPeople, (String) row[10], (String) row[11], (String) row[12]),
                    new PriorityResult(priorityScore));
        }
        return complaint;
    }

    /** Records the report's text as belonging to the target issue. */
    private void claimFingerprint(ComplaintEntity row, String targetGroupId, LocalDateTime now) {
        if (targetGroupId == null) {
            return;
        }
        String fp = fingerprint(row.getDescription(), row.getLocation());
        /* Native SQL, exactly like the merges and splits that move these same rows:
           the claim table is written outside the JPA session, so a row created by the
           atomic INSERT IGNORE above is never mistaken for a stale detached entity. */
        int updated = jdbc.update("UPDATE app_data.issue_group_fingerprints "
                        + "SET group_id = ?, complaint_id = ? WHERE fingerprint = ?",
                targetGroupId, row.getId(), fp);
        if (updated == 0) {
            jdbc.update("INSERT IGNORE INTO app_data.issue_group_fingerprints "
                            + "(fingerprint, group_id, complaint_id, created_at) "
                            + "VALUES (?, ?, ?, ?)",
                    fp, targetGroupId, row.getId(), now);
        }
    }

    /**
     * Removes a group that has just lost its last report (a report moved into a
     * different issue at analysis time). An issue with no reports is not an issue:
     * leaving it behind would show an empty row in the admin list and would keep a
     * fingerprint claim pointing at nothing.
     */
    private void dissolveIfEmpty(String groupId, String movedTo, LocalDateTime now) {
        if (groupId == null || groupId.equals(movedTo)) {
            return;
        }
        if (countReports(groupId) > 0) {
            return;
        }
        /* The audit trail is kept: it moves to the issue that absorbed the report,
           so "this report first opened its own issue" stays visible. */
        jdbc.update("UPDATE app_data.issue_group_events SET group_id = ? WHERE group_id = ?",
                movedTo, groupId);
        jdbc.update("DELETE FROM app_data.issue_group_fingerprints WHERE group_id = ?", groupId);
        jdbc.update("UPDATE IGNORE app_data.issue_match_candidates SET candidate_group_id = ? "
                + "WHERE candidate_group_id = ?", movedTo, groupId);
        jdbc.update("DELETE FROM app_data.issue_match_candidates WHERE candidate_group_id = ?",
                groupId);
        groups.deleteById(groupId);
        log.info("Issue {} had no reports left after a report moved to {}; the empty issue was removed.",
                groupId, movedTo);
    }

    private void writeRemarkToMembers(List<ComplaintEntity> members, String text,
                                      String author, LocalDateTime now) {
        for (ComplaintEntity member : members) {
            jdbc.update("INSERT INTO app_data.complaint_remarks "
                            + "(complaint_id, author_name, body, is_internal, created_at) "
                            + "VALUES (?, ?, ?, 0, ?)",
                    member.getId(), author, text, now);
        }
    }

    /** Allocates the next ISS-nnnn reference from the atomic counter. */
    private String nextGroupReference() {
        org.springframework.jdbc.support.KeyHolder keys =
                new GeneratedKeyHolder();
        jdbc.update(connection -> connection.prepareStatement(
                "INSERT INTO app_data.issue_number_seq (created_at) VALUES (NOW())",
                Statement.RETURN_GENERATED_KEYS), keys);
        Number generated = keys.getKey();
        if (generated == null) {
            throw new IllegalStateException("The issue number counter did not return a value.");
        }
        long number = generated.longValue();
        if (number > MAX_ISSUE_NUMBER) {
            throw new IllegalStateException("Issue references have reached the maximum supported "
                    + "number (" + MAX_ISSUE_NUMBER + "); widen the id column before continuing.");
        }
        return String.format("ISS-%04d", number);
    }

    /** Appends an audit entry; never throws, so auditing cannot break a workflow. */
    @Transactional
    public void recordEvent(String groupId, String complaintId, String eventType, String actor,
                            String actorRole, String reason, String detail, LocalDateTime now) {
        if (groupId == null) {
            return;
        }
        try {
            IssueGroupEventEntity event = new IssueGroupEventEntity();
            event.setGroupId(groupId);
            event.setComplaintId(complaintId);
            event.setEventType(eventType);
            event.setActor(actor == null ? "system" : actor);
            event.setActorRole(actorRole);
            event.setReason(truncate(reason, 500));
            event.setDetail(truncate(detail, 500));
            event.setCreatedAt(now == null ? LocalDateTime.now() : now);
            events.save(event);
        } catch (RuntimeException e) {
            /* An audit write must never roll back the citizen-visible outcome. */
            log.warn("Could not record issue event {} for {}: {}", eventType, groupId, e.getMessage());
        }
    }

    private static String actorName(AccountPrincipal actor) {
        return actor == null ? "system" : actor.getFullName();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max);
    }

    /**
     * Ordering of the workflow statuses, used to decide the shared status of an
     * issue. Terminal states rank highest, so handing an issue back to an earlier
     * state is always an explicit staff action rather than a side effect of a new
     * report arriving.
     */
    static final class IssueStatusRank {

        private static final List<String> ORDER = List.of(
                PENDING_ANALYSIS, "OPEN", "SUBMITTED", "REVIEW_REQUIRED", "ANALYZED",
                "UNDER_REVIEW", "ASSIGNED", "IN_PROGRESS", "RESOLVED", "REJECTED", "CLOSED");

        private IssueStatusRank() {
        }

        static int rank(String status) {
            if (status == null) {
                return 0;
            }
            int index = ORDER.indexOf(status.trim().toUpperCase(Locale.ROOT)
                    .replace(' ', '_').replace('-', '_'));
            return index < 0 ? 0 : index;
        }

        static String furthest(String left, String right) {
            return rank(right) > rank(left) ? right : left;
        }

        static boolean isWorkflowStatus(String value) {
            if (value == null || value.isBlank()) {
                return false;
            }
            return rank(value) > 0 || PENDING_ANALYSIS.equalsIgnoreCase(value.trim());
        }
    }

    /**
     * Picks the report whose analysis must drive the issue's priority.
     *
     * <p>A confirmed deterministic safety override sorts first: its priority
     * floor must survive the issue-level recalculation even when another report
     * of the same issue happens to have more affected people.</p>
     */
    private static final Comparator<AIAnalysisResult> MOST_SERIOUS =
            Comparator.comparing((AIAnalysisResult a) ->
                            a.getSafetyOverride().isConfirmedImminentDanger())
                    .thenComparingInt(a -> urgencyRank(a.getUrgency()))
                    .thenComparingInt(a -> safetyRank(a.getSafetyRisk()))
                    .thenComparingInt(AIAnalysisResult::getSeverity)
                    .thenComparingInt(AIAnalysisResult::getAffectedPeople);

    private static int urgencyRank(Urgency urgency) {
        return switch (urgency) {
            case LOW -> 0;
            case MEDIUM -> 1;
            case HIGH -> 2;
            case CRITICAL -> 3;
        };
    }

    private static int safetyRank(SafetyRisk risk) {
        return switch (risk) {
            case LOW -> 0;
            case MEDIUM -> 1;
            case HIGH -> 2;
        };
    }

    /** Visible for the queue-status endpoint: how many matches await a decision. */
    public long pendingCandidateCount() {
        return candidates.countByState(IssueMatchCandidateEntity.PENDING);
    }

    /** Page of the most recent pending match questions (admin review queue). */
    public List<IssueMatchCandidateEntity> pendingCandidates(int limit) {
        return candidates.findByStateOrderByCreatedAtDesc(IssueMatchCandidateEntity.PENDING,
                PageRequest.of(0, Math.max(1, limit)));
    }
}
