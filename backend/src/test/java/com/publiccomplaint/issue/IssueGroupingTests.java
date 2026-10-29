package com.publiccomplaint.issue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.OfficerDirectory;
import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.model.Category;
import com.publiccomplaint.model.Complaint;
import com.publiccomplaint.model.ComplaintStatus;
import com.publiccomplaint.model.PriorityResult;
import com.publiccomplaint.model.SafetyRisk;
import com.publiccomplaint.model.Urgency;
import com.publiccomplaint.priority.PriorityStrategy;
import com.publiccomplaint.priority.RuleBasedPriority;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRepository;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.KeyHolder;

/**
 * The grouping rules, verified without a database.
 *
 * <p>What can be pinned here is the DECISION logic: which reports are treated as
 * the same issue (identical text at submission, strong similarity after analysis,
 * ambiguous similarity queued for a human), how the shared status and the
 * issue-level priority follow from the persisted membership, and what merging,
 * splitting and reviewing do to that membership. The database guarantees behind it
 * - the fingerprint primary key that makes simultaneous submissions collision-safe,
 * the migration that grouped existing rows, and the real SQL counts - are verified
 * against MariaDB by {@code tools/e2e_issue_grouping_check.sh}.</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class IssueGroupingTests {

    private static final String ROAD_TEXT =
            "A large pothole has opened on the main road near the Shivaji Nagar bus stop and "
                    + "two-wheelers skid near it every evening.";
    private static final String ROAD_LOCATION = "Shivaji Nagar Main Road, Ward 4";

    @Mock private ComplaintRepository complaints;
    @Mock private IssueGroupRepository groups;
    @Mock private IssueGroupFingerprintRepository fingerprints;
    @Mock private IssueGroupEventRepository events;
    @Mock private IssueMatchCandidateRepository candidates;
    @Mock private OfficerDirectory officers;
    @Mock private JdbcTemplate jdbc;

    private SimilarityDetector detector;
    private PriorityStrategy priority;
    private IssueGroupingService grouping;

    @BeforeEach
    void setUp() {
        detector = new SimilarityDetector();
        priority = new RuleBasedPriority();
        grouping = new IssueGroupingService(complaints, groups, fingerprints, events, candidates,
                detector, priority, officers, jdbc, 500);
        /* Rows are returned as identity from the repository; the assertions below
           inspect those very instances. */
        when(complaints.save(any(ComplaintEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(complaints.saveAndFlush(any(ComplaintEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(groups.save(any(IssueGroupEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(groups.saveAndFlush(any(IssueGroupEntity.class))).thenAnswer(i -> i.getArgument(0));
        /* The per-text advisory lock is always granted, and the fingerprint claim
           reports one inserted row, so a single submission keeps the issue it opened. */
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any())).thenReturn(1);
        when(jdbc.update(anyString(), any(), any(), any())).thenReturn(1);
        when(fingerprints.save(any(IssueGroupFingerprintEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(candidates.save(any(IssueMatchCandidateEntity.class))).thenAnswer(i -> i.getArgument(0));
    }

    /* ==================================================================
       Fingerprints
       ================================================================== */

    @Test
    void fingerprintIgnoresFormattingButNotWordingOrPlace() {
        String base = IssueGroupingService.fingerprint(
                "Water is leaking near the Model Colony gate!", "Model Colony, Ward 7");

        assertThat(IssueGroupingService.fingerprint(
                "water is leaking near the model colony gate", "model colony ward 7"))
                .as("case, punctuation and spacing must not create a second issue")
                .isEqualTo(base);
        assertThat(IssueGroupingService.fingerprint(
                "Water is leaking near the Model Colony school", "Model Colony, Ward 7"))
                .as("different wording is a different text and gets its own claim")
                .isNotEqualTo(base);
        assertThat(IssueGroupingService.fingerprint(
                "Water is leaking near the Model Colony gate!", "Sector 4, Ward 9"))
                .as("the same words elsewhere are a different claim")
                .isNotEqualTo(base);
    }

    /* ==================================================================
       Submission-time linking
       ================================================================== */

    @Test
    void anIdenticalReportJoinsTheExistingIssueInsteadOfOpeningANewOne() {
        ComplaintEntity row = row("CMP-0002", ROAD_TEXT, ROAD_LOCATION, 9L);
        /* The locking claim lookup already finds the text in issue ISS-0001. */
        when(jdbc.query(anyString(), any(ResultSetExtractor.class), any(Object[].class)))
                .thenReturn("ISS-0001");

        String groupId = grouping.claimForSubmission(row, LocalDateTime.now());

        assertThat(groupId).isEqualTo("ISS-0001");
        assertThat(row.getIssueGroupId()).isEqualTo("ISS-0001");
        assertThat(row.getGroupLinkState()).isEqualTo(IssueGroupingService.LINK_SUBMITTED);
        verify(groups, never()).save(any(IssueGroupEntity.class));
    }

    @Test
    void theFirstReportOfANewTextOpensItsOwnIssueAndClaimsItsText() {
        ComplaintEntity row = row("CMP-0001", ROAD_TEXT, ROAD_LOCATION, 7L);
        when(fingerprints.findByFingerprint(anyString())).thenReturn(Optional.empty());
        stubIssueNumber(12L);

        String groupId = grouping.claimForSubmission(row, LocalDateTime.now());

        assertThat(groupId).isEqualTo("ISS-0012");
        ArgumentCaptor<IssueGroupEntity> savedGroup = ArgumentCaptor.forClass(IssueGroupEntity.class);
        verify(groups).saveAndFlush(savedGroup.capture());
        assertThat(savedGroup.getValue().getStatus()).isEqualTo("PENDING_ANALYSIS");
        assertThat(savedGroup.getValue().getRepresentativeComplaintId()).isEqualTo("CMP-0001");

        /* The text is claimed atomically: one row is inserted into the fingerprint
           table, keyed by the report's fingerprint, pointing at the new issue; the
           report it names is filled in once the row exists. */
        verify(jdbc).update(contains("INSERT INTO app_data.issue_group_fingerprints"),
                eq(IssueGroupingService.fingerprint(ROAD_TEXT, ROAD_LOCATION)),
                eq("ISS-0012"), any());
        verify(jdbc).update(contains("SET complaint_id = ?"), eq("CMP-0001"),
                eq(IssueGroupingService.fingerprint(ROAD_TEXT, ROAD_LOCATION)));
        assertThat(row.getGroupLinkState()).isEqualTo(IssueGroupingService.LINK_LEADER);
    }

    /* ==================================================================
       Matching bands
       ================================================================== */

    @Test
    void aRephrasedReportOfTheSameIssueIsAStrongMatch() {
        ComplaintEntity row = row("CMP-0002", ROAD_TEXT, ROAD_LOCATION, 9L);
        row.setIssueGroupId("ISS-0002");
        stubCandidates(candidate("CMP-0001", "ISS-0001",
                "There is a big pothole on the main road near the Shivaji Nagar bus stop and "
                        + "bikes skid near it every evening.",
                "Shivaji Nagar Main Road, Ward 4", "ROAD"));

        IssueGroupingService.MatchDecision decision = grouping.decideMatch(row, roadAnalysis());

        assertThat(decision.kind()).isEqualTo(IssueGroupingService.MatchDecision.Kind.STRONG);
        assertThat(decision.groupId()).isEqualTo("ISS-0001");
        assertThat(decision.combinedScore()).isGreaterThanOrEqualTo(70);
    }

    @Test
    void aVaguelySimilarReportIsQueuedForReviewInsteadOfBeingMerged() {
        ComplaintEntity row = row("CMP-0003",
                "The road near the bus stop is in a bad condition and needs attention.",
                "Shivaji Nagar Main Road, Ward 4", 10L);
        row.setIssueGroupId("ISS-0003");
        stubCandidates(candidate("CMP-0001", "ISS-0001", ROAD_TEXT, ROAD_LOCATION, "ROAD"));

        IssueGroupingService.MatchDecision decision = grouping.decideMatch(row, roadAnalysis());

        assertThat(decision.kind()).isEqualTo(IssueGroupingService.MatchDecision.Kind.UNCERTAIN);
        assertThat(decision.groupId()).isEqualTo("ISS-0001");
    }

    @Test
    void aDifferentProblemInTheSameDepartmentStaysItsOwnIssue() {
        ComplaintEntity row = row("CMP-0004",
                "Garbage bins near the market mandi have not been emptied for four days.",
                "Market Road, Ward 2", 11L);
        row.setIssueGroupId("ISS-0004");
        stubCandidates(candidate("CMP-0001", "ISS-0001", ROAD_TEXT, ROAD_LOCATION, "ROAD"));

        IssueGroupingService.MatchDecision decision = grouping.decideMatch(row, roadAnalysis());

        assertThat(decision.kind())
                .as("a shared category, department or area is never enough on its own")
                .isEqualTo(IssueGroupingService.MatchDecision.Kind.NONE);
        assertThat(decision.groupId()).isNull();
    }

    /* ==================================================================
       Applying an analysis: link, priority, shared status
       ================================================================== */

    @Test
    void aStrongMatchLinksTheReportAndLeavesOneIssueWithTwoReports() {
        ComplaintEntity row = row("CMP-0002", ROAD_TEXT, ROAD_LOCATION, 9L);
        row.setStatus(IssueGroupingService.PENDING_ANALYSIS);
        row.setIssueGroupId("ISS-0002");
        ComplaintEntity leader = analysedRow("CMP-0001", ROAD_TEXT, ROAD_LOCATION, 7L, "ISS-0001", 70);
        IssueGroupEntity target = group("ISS-0001", "PENDING_ANALYSIS");

        when(complaints.findById("CMP-0002")).thenReturn(Optional.of(row));
        stubCandidates(candidate("CMP-0001", "ISS-0001", ROAD_TEXT, ROAD_LOCATION, "ROAD"));
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(target));
        when(groups.findById("ISS-0001")).thenReturn(Optional.of(target));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(leader, row));

        boolean applied = grouping.applyAnalysisResult("CMP-0002", roadAnalysis());

        assertThat(applied).isTrue();
        assertThat(row.getIssueGroupId()).isEqualTo("ISS-0001");
        assertThat(row.getGroupLinkState()).isEqualTo(IssueGroupingService.LINK_AUTO);
        assertThat(row.getGroupLinkScore()).isGreaterThanOrEqualTo(70);
        assertThat(row.getCategory()).isEqualTo("ROAD");
        assertThat(row.getStatus()).isEqualTo("ANALYZED");
        /* One issue, two reports, both showing the issue-level priority. */
        assertThat(target.getPriorityScore()).isNotNull();
        assertThat(row.getPriorityScore()).isEqualTo(target.getPriorityScore());
        assertThat(row.getRelatedCount()).isEqualTo(2);
        assertThat(leader.getRelatedCount()).isEqualTo(2);
        assertThat(target.getStatus()).isEqualTo("ANALYZED");
    }

    @Test
    void theSameAnalysisIsNeverAppliedTwice() {
        ComplaintEntity row = row("CMP-0002", ROAD_TEXT, ROAD_LOCATION, 9L);
        row.setStatus("ANALYZED");
        when(complaints.findById("CMP-0002")).thenReturn(Optional.of(row));

        assertThat(grouping.applyAnalysisResult("CMP-0002", roadAnalysis())).isFalse();
        verify(complaints, never()).saveAndFlush(any());
    }

    @Test
    void anUncertainMatchIsQueuedWithoutChangingAnyReportCount() {
        ComplaintEntity row = row("CMP-0003",
                "The road near the bus stop is in a bad condition and needs attention.",
                "Shivaji Nagar Main Road, Ward 4", 10L);
        row.setStatus(IssueGroupingService.PENDING_ANALYSIS);
        row.setIssueGroupId("ISS-0003");
        when(complaints.findById("CMP-0003")).thenReturn(Optional.of(row));
        stubCandidates(candidate("CMP-0001", "ISS-0001", ROAD_TEXT, ROAD_LOCATION, "ROAD"));
        when(candidates.findByComplaintIdAndCandidateGroupId("CMP-0003", "ISS-0001"))
                .thenReturn(Optional.empty());
        when(groups.findById("ISS-0003")).thenReturn(Optional.of(group("ISS-0003", "ANALYZED")));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0003"))
                .thenReturn(List.of(row));

        grouping.applyAnalysisResult("CMP-0003", roadAnalysis());

        assertThat(row.getIssueGroupId())
                .as("an ambiguous match must never move the report by itself")
                .isEqualTo("ISS-0003");
        ArgumentCaptor<IssueMatchCandidateEntity> queued =
                ArgumentCaptor.forClass(IssueMatchCandidateEntity.class);
        verify(candidates).save(queued.capture());
        assertThat(queued.getValue().getCandidateGroupId()).isEqualTo("ISS-0001");
        assertThat(queued.getValue().getState()).isEqualTo(IssueMatchCandidateEntity.PENDING);
    }

    /* ==================================================================
       Shared status
       ================================================================== */

    @Test
    void aSharedStatusChangeReachesEveryReportOfTheIssue() {
        IssueGroupEntity group = group("ISS-0001", "ANALYZED");
        ComplaintEntity first = analysedRow("CMP-0001", ROAD_TEXT, ROAD_LOCATION, 7L, "ISS-0001", 70);
        ComplaintEntity second = analysedRow("CMP-0002", ROAD_TEXT, ROAD_LOCATION, 9L, "ISS-0001", 70);
        ComplaintEntity waiting = row("CMP-0003", ROAD_TEXT, ROAD_LOCATION, 12L);
        waiting.setIssueGroupId("ISS-0001");
        waiting.setStatus(IssueGroupingService.PENDING_ANALYSIS);
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(group));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(first, second, waiting));

        String applied = grouping.propagateStatus("ISS-0001", "in-progress", "K. Sharma",
                "OFFICER", "Crew scheduled for tomorrow morning.", LocalDateTime.now());

        assertThat(applied).isEqualTo("IN_PROGRESS");
        assertThat(first.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(second.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(waiting.getStatus())
                .as("a report still queued for analysis keeps its processing state")
                .isEqualTo(IssueGroupingService.PENDING_ANALYSIS);
        /* The remark is written to every report's timeline, not only to one. */
        verify(jdbc, times(3)).update(anyString(), anyString(), anyString(),
                eq("Crew scheduled for tomorrow morning."), any());
        verify(events).save(any(IssueGroupEventEntity.class));
    }

    /* ==================================================================
       Issue-level priority
       ================================================================== */

    @Test
    void theIssuePriorityCountsIndependentCitizensAndFollowsTheWorstReport() {
        IssueGroupEntity group = group("ISS-0001", "ANALYZED");
        ComplaintEntity first = analysedRow("CMP-0001", ROAD_TEXT, ROAD_LOCATION, 7L, "ISS-0001", 70);
        ComplaintEntity second = analysedRow("CMP-0002", ROAD_TEXT, ROAD_LOCATION, 9L, "ISS-0001", 70);
        ComplaintEntity third = analysedRow("CMP-0003", ROAD_TEXT, ROAD_LOCATION, 9L, "ISS-0001", 70);
        /* The same citizen reporting twice counts once for the priority. */
        third.setUserId(9L);
        ComplaintEntity hazard = analysedRow("CMP-0004", ROAD_TEXT, ROAD_LOCATION, 13L, "ISS-0001", 70);
        hazard.setSeverity(10);
        hazard.setUrgency("CRITICAL");
        hazard.setSafetyRisk("HIGH");
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(group));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(first, second, third, hazard));
        /* The hazard report's own analysis: severity 10, CRITICAL urgency, HIGH risk,
           50 people affected. This is the report that must drive the issue. */
        AIAnalysisResult hazardAnalysis = analysis(10, Urgency.CRITICAL, SafetyRisk.HIGH, 50);

        IssueGroupingService.PriorityUpdate update = grouping.recomputeGroupPriority("ISS-0001");

        assertThat(update.reports()).isEqualTo(4);
        assertThat(update.reporters()).isEqualTo(3);
        assertThat(update.score())
                .isEqualTo(priority.calculatePriority(hazardAnalysis, 3).getScore());
        /* 80 = HIGH; the point is that the issue follows its most serious report
           rather than an average of quieter ones. */
        assertThat(update.level()).isEqualTo("HIGH");
        assertThat(group.getSeverity()).as("the group keeps the worst report's severity")
                .isEqualTo(10);
        assertThat(first.getPriorityScore()).isEqualTo(update.score());
        assertThat(first.getSeverity()).as("a report keeps its own AI severity")
                .isEqualTo(8);
        assertThat(first.getRelatedCount()).isEqualTo(3);
    }

    @Test
    void moreReportsNeverLowerTheIssuePriorityAndTheScoreStaysBounded() {
        IssueGroupEntity group = group("ISS-0001", "ANALYZED");
        AIAnalysisResult analysis = analysis(8, Urgency.HIGH, SafetyRisk.HIGH, 50);
        int previous = -1;
        for (int reporters = 1; reporters <= 40; reporters++) {
            List<ComplaintEntity> members = new ArrayList<>();
            for (int i = 0; i < reporters; i++) {
                ComplaintEntity member = analysedRow("CMP-%04d".formatted(i + 1), ROAD_TEXT,
                        ROAD_LOCATION, (long) i + 1, "ISS-0001", 70);
                members.add(member);
            }
            when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(group));
            when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                    .thenReturn(members);
            IssueGroupingService.PriorityUpdate update = grouping.recomputeGroupPriority("ISS-0001");

            assertThat(update.score()).isBetween(0, 100);
            assertThat(update.score()).isGreaterThanOrEqualTo(previous);
            previous = update.score();
        }
        assertThat(previous).as("a 40-report issue is still capped, never unbounded")
                .isEqualTo(priority.calculatePriority(analysis, 40).getScore());
    }

    /**
     * A confirmed deterministic safety override must survive the issue-level
     * recalculation. It is preferred over a report with more affected people,
     * because only the override report carries the documented CRITICAL floor.
     */
    @Test
    void aConfirmedSafetyOverrideKeepsTheIssueCritical() {
        IssueGroupEntity group = group("ISS-0001", "ANALYZED");
        ComplaintEntity ordinary = analysedRow("CMP-0001", ROAD_TEXT, ROAD_LOCATION,
                7L, "ISS-0001", 78);
        ordinary.setSeverity(10);
        ordinary.setUrgency("CRITICAL");
        ordinary.setSafetyRisk("HIGH");
        ordinary.setAffectedPeople(100);

        ComplaintEntity bridge = analysedRow("CMP-0002",
                "the river road bridge pillar has a huge crack and may fall on traffic",
                "River Road, Ward 6", 8L, "ISS-0001", 90);
        bridge.setCategory("PUBLIC_SAFETY");
        bridge.setProblemType("STRUCTURAL_COLLAPSE_RISK");
        bridge.setDepartment("PUBLIC_SAFETY_DEPARTMENT");
        bridge.setSeverity(10);
        bridge.setUrgency("CRITICAL");
        bridge.setSafetyRisk("HIGH");
        bridge.setAffectedPeople(0);
        bridge.setSafetyOverride("STRUCTURAL_COLLAPSE");

        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(group));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(ordinary, bridge));

        IssueGroupingService.PriorityUpdate update = grouping.recomputeGroupPriority("ISS-0001");

        assertThat(update.score()).isGreaterThanOrEqualTo(PriorityResult.CRITICAL_MIN);
        assertThat(update.level()).isEqualTo("CRITICAL");
        assertThat(ordinary.getPriorityLevel()).isEqualTo("CRITICAL");
    }

    @Test
    void aSingleEmergencyReportIsStillCriticalOnItsOwn() {
        IssueGroupEntity group = group("ISS-0001", "ANALYZED");
        ComplaintEntity emergency = analysedRow("CMP-0001",
                "An unstable construction hoarding is tilting over the footpath where children "
                        + "walk every morning.",
                "Sector 4 Footpath Worksite, Ward 9", 4L, "ISS-0001", 91);
        /* Its own stored analysis: the most serious possible report. */
        emergency.setSeverity(10);
        emergency.setUrgency("CRITICAL");
        emergency.setSafetyRisk("HIGH");
        emergency.setAffectedPeople(500);
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(group));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(emergency));

        IssueGroupingService.PriorityUpdate update = grouping.recomputeGroupPriority("ISS-0001");

        assertThat(update.reporters()).isEqualTo(1);
        assertThat(update.level()).isEqualTo("CRITICAL");
        assertThat(update.score()).isGreaterThanOrEqualTo(90);
    }

    /* ==================================================================
       Administrative operations
       ================================================================== */

    @Test
    void mergingMovesReportsClaimsAndHistoryAndRemovesTheAbsorbedIssue() {
        IssueGroupEntity source = group("ISS-0002", "ANALYZED");
        IssueGroupEntity target = group("ISS-0001", "IN_PROGRESS");
        ComplaintEntity moved = row("CMP-0002", ROAD_TEXT, ROAD_LOCATION, 9L);
        moved.setIssueGroupId("ISS-0002");
        ComplaintEntity kept = analysedRow("CMP-0001", ROAD_TEXT, ROAD_LOCATION, 7L, "ISS-0001", 70);
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(target));
        when(groups.findByIdForUpdate("ISS-0002")).thenReturn(Optional.of(source));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0002"))
                .thenReturn(List.of(moved));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(kept, moved));

        grouping.merge("ISS-0002", "ISS-0001", "Field inspection confirmed one leak.",
                officer());

        assertThat(moved.getIssueGroupId()).isEqualTo("ISS-0001");
        assertThat(moved.getGroupLinkState()).isEqualTo(IssueGroupingService.LINK_MANUAL);
        verify(jdbc).update("UPDATE app_data.issue_group_fingerprints SET group_id = ? WHERE group_id = ?",
                "ISS-0001", "ISS-0002");
        verify(jdbc).update("UPDATE app_data.issue_group_events SET group_id = ? WHERE group_id = ?",
                "ISS-0001", "ISS-0002");
        verify(groups).delete(source);
        verify(events, org.mockito.Mockito.atLeastOnce()).save(any(IssueGroupEventEntity.class));
    }

    @Test
    void splittingCreatesANewIssueAndKeepsTheOriginalOne() {
        IssueGroupEntity original = group("ISS-0001", "IN_PROGRESS");
        ComplaintEntity keep = analysedRow("CMP-0001", ROAD_TEXT, ROAD_LOCATION, 7L, "ISS-0001", 70);
        ComplaintEntity move = analysedRow("CMP-0002",
                "Garbage is piling up beside the same bus stop.", ROAD_LOCATION, 9L, "ISS-0001", 70);
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(original));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(keep, move));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0004"))
                .thenReturn(List.of(move));
        when(groups.findByIdForUpdate("ISS-0004"))
                .thenReturn(Optional.of(group("ISS-0004", "IN_PROGRESS")));
        stubIssueNumber(4L);

        String created = grouping.split("ISS-0001", List.of("CMP-0002"),
                "Different problem at the same spot.", admin());

        assertThat(created).isEqualTo("ISS-0004");
        assertThat(move.getIssueGroupId()).isEqualTo("ISS-0004");
        assertThat(move.getGroupLinkState()).isEqualTo(IssueGroupingService.LINK_SPLIT);
        assertThat(keep.getIssueGroupId()).isEqualTo("ISS-0001");
    }

    @Test
    void aSplitCannotEmptyTheOriginalIssueOrMoveForeignReports() {
        IssueGroupEntity original = group("ISS-0001", "ANALYZED");
        ComplaintEntity only = analysedRow("CMP-0001", ROAD_TEXT, ROAD_LOCATION, 7L, "ISS-0001", 70);
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(original));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(only));

        assertThatThrownBy(() -> grouping.split("ISS-0001", List.of("CMP-0001"), null, admin()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one report");
        assertThatThrownBy(() -> grouping.split("ISS-0001", List.of("CMP-0009"), null, admin()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must belong to the issue");
        verify(groups, never()).delete(any(IssueGroupEntity.class));
    }

    @Test
    void confirmingAReviewQuestionMergesTheReportAndRejectingKeepsItSeparate() {
        ComplaintEntity row = row("CMP-0003", ROAD_TEXT, ROAD_LOCATION, 10L);
        row.setIssueGroupId("ISS-0003");
        IssueMatchCandidateEntity candidate = new IssueMatchCandidateEntity();
        candidate.setId(5L);
        candidate.setComplaintId("CMP-0003");
        candidate.setCandidateGroupId("ISS-0001");
        candidate.setCombinedScore(48);
        candidate.setTextScore(60);
        candidate.setState(IssueMatchCandidateEntity.PENDING);
        when(candidates.findById(5L)).thenReturn(Optional.of(candidate));
        when(complaints.findById("CMP-0003")).thenReturn(Optional.of(row));
        when(groups.findByIdForUpdate("ISS-0001")).thenReturn(Optional.of(group("ISS-0001", "ANALYZED")));
        when(groups.findById("ISS-0001")).thenReturn(Optional.of(group("ISS-0001", "ANALYZED")));
        when(complaints.findByIssueGroupIdOrderByCreatedAtAscIdAsc("ISS-0001"))
                .thenReturn(List.of(row));

        grouping.confirmCandidate(5L, "Same leak, verified on site.", admin());

        assertThat(candidate.getState()).isEqualTo(IssueMatchCandidateEntity.CONFIRMED);
        assertThat(candidate.getDecidedBy()).isEqualTo("S. Verma");
        assertThat(row.getIssueGroupId()).isEqualTo("ISS-0001");
        assertThat(row.getGroupLinkState()).isEqualTo(IssueGroupingService.LINK_CONFIRMED);

        IssueMatchCandidateEntity second = new IssueMatchCandidateEntity();
        second.setId(6L);
        second.setComplaintId("CMP-0004");
        second.setCandidateGroupId("ISS-0001");
        second.setState(IssueMatchCandidateEntity.PENDING);
        when(candidates.findById(6L)).thenReturn(Optional.of(second));

        grouping.rejectCandidate(6L, "Different street, different leak.", admin());

        assertThat(second.getState()).isEqualTo(IssueMatchCandidateEntity.REJECTED);
        assertThat(second.getDecisionReason()).isEqualTo("Different street, different leak.");
    }

    @Test
    void anIssueSummaryCarriesCountsAndNeverOtherCitizensIdentities() {
        IssueGroupEntity group = group("ISS-0001", "IN_PROGRESS");
        group.setDepartment("ROAD_DEPARTMENT");
        group.setPriorityScore(74);
        group.setPriorityLevel("HIGH");
        when(groups.findById("ISS-0001")).thenReturn(Optional.of(group));
        stubReportCounts(3, 2);

        IssueGroupingService.IssueSummary summary =
                grouping.summaryFor("ISS-0001").orElseThrow();

        assertThat(summary.reportCount()).isEqualTo(3);
        assertThat(summary.reporterCount()).isEqualTo(2);
        assertThat(summary.status()).isEqualTo("IN_PROGRESS");
        assertThat(summary.department()).isEqualTo("ROAD_DEPARTMENT");
        /* The record has no field for a citizen's name, contact or account: the same
           summary is safe to return to every role. */
        assertThat(summary.toString()).doesNotContain("Arjun").doesNotContain("@");
    }

    /* ==================================================================
       Test doubles and builders
       ================================================================== */

    private static ComplaintEntity row(String id, String description, String location, Long userId) {
        ComplaintEntity row = new ComplaintEntity();
        row.setId(id);
        row.setDescription(description);
        row.setLocation(location);
        row.setUserId(userId);
        row.setStatus(IssueGroupingService.PENDING_ANALYSIS);
        row.setRelatedCount(0);
        row.setCreatedAt(LocalDateTime.now().minusMinutes(5));
        row.setUpdatedAt(LocalDateTime.now().minusMinutes(5));
        return row;
    }

    private static ComplaintEntity analysedRow(String id, String description, String location,
                                               Long userId, String groupId, int priorityScore) {
        ComplaintEntity row = row(id, description, location, userId);
        row.setIssueGroupId(groupId);
        row.setStatus("ANALYZED");
        row.setCategory("ROAD");
        row.setProblemType("POTHOLE");
        row.setAnalysisLocation("Shivaji Nagar Bus Stop");
        row.setSeverity(8);
        row.setUrgency("HIGH");
        row.setSafetyRisk("HIGH");
        row.setAffectedPeople(50);
        row.setDepartment("ROAD_DEPARTMENT");
        row.setSummary("Pothole on the main road.");
        row.setSuggestedAction("Repair the road surface.");
        row.setPriorityScore(priorityScore);
        row.setPriorityLevel("HIGH");
        row.setAnalyzedAt(LocalDateTime.now().minusMinutes(4));
        return row;
    }

    private static IssueGroupEntity group(String id, String status) {
        IssueGroupEntity group = new IssueGroupEntity();
        group.setId(id);
        group.setStatus(status);
        group.setCategory("ROAD");
        group.setDepartment("ROAD_DEPARTMENT");
        group.setCreatedAt(LocalDateTime.now().minusHours(1));
        group.setUpdatedAt(LocalDateTime.now().minusMinutes(1));
        return group;
    }

    private static IssueGroupFingerprintEntity fingerprintClaim(String fingerprint, String groupId,
                                                                String complaintId) {
        IssueGroupFingerprintEntity claim = new IssueGroupFingerprintEntity();
        claim.setFingerprint(fingerprint);
        claim.setGroupId(groupId);
        claim.setComplaintId(complaintId);
        claim.setCreatedAt(LocalDateTime.now().minusHours(1));
        return claim;
    }

    private static AIAnalysisResult roadAnalysis() {
        return analysis(8, Urgency.HIGH, SafetyRisk.HIGH, 50);
    }

    private static AIAnalysisResult analysis(int severity, Urgency urgency, SafetyRisk risk,
                                             int affectedPeople) {
        return new AIAnalysisResult(Category.ROAD, "POTHOLE", "Shivaji Nagar Bus Stop", severity,
                urgency, risk, affectedPeople, "ROAD_DEPARTMENT",
                "Pothole on the main road.", "Repair the road surface.");
    }

    private static AccountPrincipal admin() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setFullName("S. Verma");
        user.setEmail("s.verma@portal.example.com");
        user.setRole("ADMIN");
        return user;
    }

    private static AccountPrincipal officer() {
        UserEntity user = new UserEntity();
        user.setId(2L);
        user.setFullName("K. Sharma");
        user.setEmail("k.sharma@roaddept.example.com");
        user.setDepartment("ROAD_DEPARTMENT");
        user.setRole("OFFICER");
        return user;
    }

    /** One row of the candidate window, in the order the service reads them. */
    private static Object[] candidate(String id, String groupId, String description, String location,
                                      String category) {
        return new Object[]{id, description, location, category, "POTHOLE",
                "Shivaji Nagar Bus Stop", 8, "HIGH", "HIGH", 50, "ROAD_DEPARTMENT",
                "Pothole on the main road.", "Repair the road surface.", 70,
                Timestamp.valueOf(LocalDateTime.now().minusHours(1)), groupId};
    }

    /* ------------------------------------------------------------------
       Mockito stubs for the SQL the service issues directly. The real SQL is
       verified against MariaDB by tools/e2e_issue_grouping_check.sh; here the
       mock only has to return the shape the service expects.
       ------------------------------------------------------------------ */

    @SuppressWarnings("unchecked")
    private void stubCandidates(Object[]... rows) {
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(rows));
    }


    private void stubReportCounts(int reports, int reporters) {
        /* query(String, RowCallbackHandler, Object...) is void, so it is stubbed
           with doAnswer rather than when(...). */
        doAnswer(invocation -> {
                    org.springframework.jdbc.core.RowCallbackHandler handler =
                            invocation.getArgument(1);
            try {
                handler.processRow(countRow(reports, reporters));
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
            return null;
        }).when(jdbc).query(anyString(),
                any(org.springframework.jdbc.core.RowCallbackHandler.class), any(Object[].class));
    }

    private static java.sql.ResultSet countRow(int reports, int reporters)
            throws java.sql.SQLException {
        java.sql.ResultSet rs = org.mockito.Mockito.mock(java.sql.ResultSet.class);
        when(rs.getString("issue_group_id")).thenReturn("ISS-0001");
        when(rs.getInt("reports")).thenReturn(reports);
        when(rs.getInt("reporters")).thenReturn(reporters);
        return rs;
    }

    private void stubIssueNumber(long number) {
        when(jdbc.update(any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                any(KeyHolder.class))).thenAnswer(invocation -> {
                    KeyHolder keys = invocation.getArgument(1);
                    keys.getKeyList().add(Map.of("GENERATED_KEY", number));
                    return 1;
                });
    }
}
