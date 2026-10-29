package com.publiccomplaint.analysis;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIAnalysisGuard;
import com.publiccomplaint.ai.AIConsistencyException;
import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.ai.AIProvider;
import com.publiccomplaint.model.AIAnalysisResult;
import com.publiccomplaint.safety.SafetyTriage;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRepository;
import jakarta.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * Drains the durable analysis queue.
 *
 * <p>The submission request never waits for the AI provider: it stores the
 * complaint and enqueues a job, then returns. This worker is what turns a stored
 * complaint into an analysed one, and it is deliberately the only place that calls
 * the AI provider: the deterministic department mapping, the duplicate matching,
 * the priority calculation and the shared status all happen behind the single
 * transactional call to {@link AnalysisResultWriter}.</p>
 *
 * <h2>Properties that come from the design rather than from tuning</h2>
 * <ul>
 *   <li><b>Bounded concurrency.</b> A fixed pool plus a {@link Semaphore} sized
 *       by {@code app.analysis.concurrency} means a slow provider cannot create
 *       unbounded threads, and the number of simultaneous provider calls is a
 *       configuration value instead of a consequence of traffic.</li>
 *   <li><b>Leases.</b> A claim carries an expiry. If the worker dies mid-call
 *       (kill -9, restart, power loss) the lease expires and another attempt
 *       picks the job up, so no complaint is stuck forever.</li>
 *   <li><b>Bounded retries with backoff.</b> Failures are retried at most
 *       {@code app.analysis.max-attempts} times, doubling the delay from
 *       {@code app.analysis.base-backoff-ms} up to
 *       {@code app.analysis.max-backoff-ms}, with jitter so a provider outage
 *       does not produce a synchronised retry storm.</li>
 *   <li><b>Idempotency.</b> The result is written through
 *       {@link AnalysisResultWriter}, which refuses to touch a complaint that is
 *       no longer awaiting analysis, so a retry can never produce a duplicate
 *       status change or notification.</li>
 *   <li><b>Bounded similarity window.</b> Duplicate matching runs against the
 *       {@code app.similarity.candidate-window} most recently updated complaints
 *       instead of the whole register, which keeps the per-complaint cost flat
 *       as the database grows. The comparison itself lives in
 *       {@code IssueGroupingService}, together with the linking, the issue-level
 *       priority and the shared status.</li>
 * </ul>
 *
 * <p>Failure is reported rather than hidden. Once attempts are exhausted the job
 * is FAILED, the reason is stored on the job row, and the complaint is moved to
 * {@code REVIEW_REQUIRED} so it appears in the administrator review queue
 * instead of being displayed as if it had been classified.</p>
 */
@Component
public class AnalysisWorker {

    private static final Logger log = LoggerFactory.getLogger(AnalysisWorker.class);

    /** Keeps a provider error message inside the {@code last_error} column. */
    private static final int ERROR_MAX_LENGTH = 400;

    private final AnalysisJobRepository jobs;
    private final ComplaintRepository complaints;
    private final AIAnalyzer analyzer;
    private final DepartmentAssigner departmentAssigner;
    private final AnalysisResultWriter writer;
    private final ThreadPoolTaskExecutor executor;
    private final Semaphore permits;

    private final boolean enabled;
    private final int batchSize;
    private final int maxAttempts;
    private final long baseBackoffMs;
    private final long maxBackoffMs;
    private final long leaseMs;
    private final String providerLabel;
    private final String modelLabel;

    /** Visible to the queue-status endpoint: how many jobs this process ran. */
    private final AtomicLong processedTotal = new AtomicLong();
    private final AtomicLong failedTotal = new AtomicLong();

    public AnalysisWorker(AnalysisJobRepository jobs,
                          ComplaintRepository complaints,
                          AIAnalyzer analyzer,
                          AIProvider provider,
                          DepartmentAssigner departmentAssigner,
                          AnalysisResultWriter writer,
                          @Value("${app.analysis.enabled:true}") boolean enabled,
                          @Value("${app.analysis.concurrency:2}") int concurrency,
                          @Value("${app.analysis.batch-size:5}") int batchSize,
                          @Value("${app.analysis.max-attempts:3}") int maxAttempts,
                          @Value("${app.analysis.base-backoff-ms:2000}") long baseBackoffMs,
                          @Value("${app.analysis.max-backoff-ms:30000}") long maxBackoffMs,
                          @Value("${app.analysis.lease-ms:120000}") long leaseMs) {
        this.jobs = jobs;
        this.complaints = complaints;
        this.analyzer = analyzer;
        this.departmentAssigner = departmentAssigner;
        this.writer = writer;
        this.enabled = enabled;
        this.batchSize = Math.max(1, batchSize);
        this.maxAttempts = Math.max(1, maxAttempts);
        this.baseBackoffMs = Math.max(1, baseBackoffMs);
        this.maxBackoffMs = Math.max(this.baseBackoffMs, maxBackoffMs);
        this.leaseMs = Math.max(1000, leaseMs);
        /* The provider/model are recorded on each completed job so an operator can
           tell which engine classified a complaint, and how slow it was. */
        this.providerLabel = provider.getClass().getSimpleName();
        this.modelLabel = resolveModelLabel(providerLabel);

        int workers = Math.max(1, concurrency);
        this.permits = new Semaphore(workers, true);
        this.executor = new ThreadPoolTaskExecutor();
        this.executor.setCorePoolSize(workers);
        this.executor.setMaxPoolSize(workers);
        this.executor.setQueueCapacity(workers * Math.max(2, this.batchSize));
        this.executor.setThreadNamePrefix("pc-analysis-");
        this.executor.setWaitForTasksToCompleteOnShutdown(true);
        this.executor.setAwaitTerminationSeconds(10);
        this.executor.initialize();
    }

    /**
     * Startup recovery. When the process starts, work claimed by the previous
     * process is gone, so every PROCESSING row is requeued regardless of its
     * lease — a complaint accepted before the restart is still analysed after
     * it.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        if (!enabled) {
            log.info("Analysis worker is disabled (app.analysis.enabled=false); "
                    + "complaints will stay at PENDING_ANALYSIS.");
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            int requeued = jobs.requeueAllProcessing(AnalysisJobEntity.PENDING,
                    AnalysisJobEntity.PROCESSING, now);
            if (requeued > 0) {
                log.warn("Requeued {} analysis job(s) left in PROCESSING by a previous run.", requeued);
            }
            long pending = jobs.countByStatus(AnalysisJobEntity.PENDING);
            if (pending > 0) {
                log.info("Analysis queue holds {} pending job(s) at startup.", pending);
            }
        } catch (RuntimeException e) {
            /* A cold start without a reachable database must not stop the app. */
            log.warn("Could not inspect the analysis queue at startup: {}", e.getMessage());
        }
    }

    /** One polling tick: recover abandoned claims, then process what is due. */
    @Scheduled(fixedDelayString = "${app.analysis.poll-interval-ms:1500}",
               initialDelayString = "${app.analysis.initial-delay-ms:3000}")
    public void poll() {
        if (!enabled) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            jobs.requeueExpiredLeases(AnalysisJobEntity.PENDING, AnalysisJobEntity.PROCESSING, now);

            List<String> due = jobs.findDueIds(AnalysisJobEntity.PENDING, now,
                    PageRequest.of(0, batchSize));
            for (String complaintId : due) {
                /* Acquire before claiming: with the permit in hand the executor
                   cannot reject the task, so a claim never leaks. */
                if (!permits.tryAcquire()) {
                    break;
                }
                boolean claimed = false;
                try {
                    claimed = jobs.claim(complaintId, AnalysisJobEntity.PENDING,
                            AnalysisJobEntity.PROCESSING, now.plusNanos(leaseMs * 1_000_000L), now) == 1;
                    if (claimed) {
                        executor.execute(() -> {
                            try {
                                process(complaintId);
                            } finally {
                                permits.release();
                            }
                        });
                    }
                } catch (TaskRejectedException e) {
                    /* Cannot happen while the permit is held, but releasing here
                       keeps the job available instead of waiting for the lease. */
                    if (claimed) {
                        jobs.requeueExpiredLeases(AnalysisJobEntity.PENDING,
                                AnalysisJobEntity.PROCESSING, LocalDateTime.now().plusYears(1));
                    }
                } finally {
                    if (!claimed) {
                        permits.release();
                    }
                }
            }
        } catch (RuntimeException e) {
            /* Transient database trouble must not kill the scheduler. */
            log.warn("Analysis poll failed: {}", e.getMessage());
        }
    }

    /** Analyses one claimed complaint end to end. */
    void process(String complaintId) {
        long startedAt = System.nanoTime();
        try {
            ComplaintEntity row = complaints.findById(complaintId).orElse(null);
            if (row == null) {
                /* The complaint was removed (its job cascades away with it), so
                   there is nothing to analyse and nothing to report. */
                jobs.markCompleted(complaintId, AnalysisJobEntity.COMPLETED,
                        providerLabel, modelLabel, 0L, LocalDateTime.now());
                return;
            }
            if (!AnalysisResultWriter.PENDING_ANALYSIS.equalsIgnoreCase(row.getStatus())) {
                /* Already analysed, or staff moved it on while it waited: finish
                   the job without touching the complaint (idempotent). */
                jobs.markCompleted(complaintId, AnalysisJobEntity.COMPLETED,
                        providerLabel, modelLabel, 0L, LocalDateTime.now());
                return;
            }

            String text = row.getDescription();
            /* 0. Deterministic safety triage runs BEFORE any priority scoring and
                  independently of the AI. A structure at risk of collapse, or a
                  live conductor in a dangerous situation, must never become LOW
                  because the provider answered with its generic fallback, omitted
                  a field, or failed. Uncertain structural damage is routed to a
                  human instead of being guessed at. */
            SafetyTriage.Assessment triage = SafetyTriage.assess(text);
            if (triage.isUncertain()) {
                onUncertainHazard(complaintId, triage);
                return;
            }

            AIAnalysisResult analysis;
            String reviewReason = null;
            try {
                /* 1. AI extraction (validated inside AIAnalyzer against a strict
                      schema: category, urgency, safety risk, ranges). */
                analysis = analyzer.analyze(text);
                if (triage.isConfirmed()) {
                    /* A confirmed rule wins over the AI's own severity/urgency;
                       the marker then floors the priority at CRITICAL. */
                    analysis = SafetyTriage.apply(analysis, triage);
                }
            } catch (AIConsistencyException e) {
                if (!triage.isConfirmed()) {
                    /* The response is valid JSON but about a different problem.
                       Asking the same provider again cannot fix that, so the
                       complaint goes straight to human review - without writing
                       any of the contradictory fields. */
                    onInconsistent(complaintId, e.getMessage());
                    return;
                }
                /* A contradictory response must not downgrade a confirmed hazard:
                   classify from the deterministic rule and record why. */
                analysis = SafetyTriage.emergencyAnalysis(triage, row.getLocation());
                reviewReason = "AI response contradicted the reported hazard; deterministic "
                        + "safety classification applied. " + triage.reason();
            } catch (AIException e) {
                if (!triage.isConfirmed()) {
                    onFailure(complaintId, "AI: " + e.getMessage());
                    return;
                }
                /* Never turn a provider failure into a LOW classification for a
                   confirmed hazard: store the deterministic emergency result and
                   keep the failure visible for a human. */
                analysis = SafetyTriage.emergencyAnalysis(triage, row.getLocation());
                reviewReason = "AI analysis failed (" + e.getMessage() + "); deterministic "
                        + "safety classification applied. " + triage.reason();
            }
            /* 2. Trust an AI location only when the citizen's own text contains it.
                  A canned/hallucinated place never replaces the submitted one, and
                  the description itself is never touched. */
            analysis = AIAnalysisGuard.withTrustedLocation(text, analysis, row.getLocation());
            /* 3. Deterministic department mapping — the AI hint never decides. */
            analysis = withDepartment(analysis, departmentAssigner.resolveDepartment(analysis));
            /* 4. One transactional write: store the analysis, link the report to its
                  shared issue (bounded similarity window inside the grouping
                  service), recalculate the issue priority from its persisted
                  reports, and advance the shared status. */
            boolean applied = writer.applyAnalysis(complaintId, analysis, reviewReason);
            long durationMs = (System.nanoTime() - startedAt) / 1_000_000L;
            jobs.markCompleted(complaintId, AnalysisJobEntity.COMPLETED,
                    providerLabel, modelLabel, durationMs, LocalDateTime.now());
            processedTotal.incrementAndGet();
            log.info("Analysed {} in {} ms ({} / {}): category={}, department={}, "
                            + "safetyOverride={}, applied={}",
                    complaintId, durationMs, providerLabel, modelLabel,
                    analysis.getCategory(), analysis.getDepartment(),
                    analysis.getSafetyOverride(), applied);
        } catch (RuntimeException e) {
            /* Anything else (validation, storage, unexpected) is treated the same
               way: retry with backoff, then hand the complaint to a human. */
            onFailure(complaintId, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /**
     * A syntactically valid but contradictory AI response: fail the job now and
     * route the complaint to an administrator. No analysis column is written and
     * the citizen's description stays exactly as submitted.
     */
    private void onInconsistent(String complaintId, String reason) {
        String error = truncate("AI consistency: " + reason);
        try {
            jobs.markFailed(complaintId, AnalysisJobEntity.FAILED, error, LocalDateTime.now());
            boolean flagged = writer.markNeedsReview(complaintId, error);
            failedTotal.incrementAndGet();
            log.warn("AI analysis contradicted complaint {}; flagged for review={}: {}",
                    complaintId, flagged, error);
        } catch (RuntimeException e) {
            log.warn("Could not record the inconsistent analysis of job {}: {}",
                    complaintId, e.getMessage());
        }
    }

    /**
     * A structure is reported damaged but the text does not confirm an imminent
     * collapse. No classification is invented: the report keeps its text and is
     * routed to a human with the triage reason attached.
     */
    private void onUncertainHazard(String complaintId, SafetyTriage.Assessment triage) {
        String reason = truncate(triage.reason());
        try {
            /* Flag first: if this fails, the job stays PROCESSING and its lease
               requeues it, so the report can never be left silently unanalysed
               while its queue row claims completion. */
            boolean flagged = writer.markNeedsReview(complaintId, reason);
            jobs.markCompleted(complaintId, AnalysisJobEntity.COMPLETED,
                    "SafetyTriage", "deterministic-rules", 0L, LocalDateTime.now());
            log.warn("Complaint {} reports uncertain severe damage; flagged for review={}: {}",
                    complaintId, flagged, reason);
        } catch (RuntimeException e) {
            log.warn("Could not flag the uncertain hazard {} for review: {}",
                    complaintId, e.getMessage());
        }
    }

    /** Retries a failed attempt with backoff, or gives up and flags for review. */
    private void onFailure(String complaintId, String reason) {
        String error = truncate(reason);
        LocalDateTime now = LocalDateTime.now();
        AnalysisJobEntity job = jobs.findById(complaintId).orElse(null);
        int attempts = job == null ? maxAttempts : job.getAttempts();
        try {
            if (attempts >= maxAttempts) {
                jobs.markFailed(complaintId, AnalysisJobEntity.FAILED, error, now);
                boolean flagged = writer.markNeedsReview(complaintId, error);
                failedTotal.incrementAndGet();
                log.warn("Analysis failed permanently for {} after {} attempt(s); "
                        + "flagged for review={}: {}", complaintId, attempts, flagged, error);
            } else {
                long delay = backoffMillis(attempts);
                jobs.scheduleRetry(complaintId, AnalysisJobEntity.PENDING, error,
                        now.plusNanos(delay * 1_000_000L), now);
                log.warn("Analysis attempt {} failed for {} (retrying in {} ms): {}",
                        attempts, complaintId, delay, error);
            }
        } catch (RuntimeException e) {
            /* Leave the row PROCESSING: its lease expiry will requeue it. */
            log.warn("Could not record the failure of job {}: {}", complaintId, e.getMessage());
        }
    }

    /**
     * Exponential backoff with jitter, capped. Jitter matters because every
     * worker that failed during a provider outage would otherwise retry at the
     * same instant.
     */
    long backoffMillis(int attempts) {
        int exponent = Math.max(0, attempts - 1);
        long base = baseBackoffMs;
        for (int i = 0; i < exponent && base < maxBackoffMs; i++) {
            base = Math.min(maxBackoffMs, base * 2);
        }
        long capped = Math.min(maxBackoffMs, base);
        long jitter = (long) (capped * 0.2);
        long jittered = capped + ThreadLocalRandom.current().nextLong(-jitter, jitter + 1);
        return Math.max(1, Math.min(maxBackoffMs, jittered));
    }

    /** Rebuilds the immutable analysis with the resolved department (SDD step 5). */
    private static AIAnalysisResult withDepartment(AIAnalysisResult analysis, String department) {
        return new AIAnalysisResult(analysis.getCategory(), analysis.getProblemType(),
                analysis.getLocation(), analysis.getSeverity(), analysis.getUrgency(),
                analysis.getSafetyRisk(), analysis.getAffectedPeople(),
                department, analysis.getSummary(), analysis.getSuggestedAction(),
                analysis.getSafetyOverride());
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() <= ERROR_MAX_LENGTH ? flat : flat.substring(0, ERROR_MAX_LENGTH);
    }

    private static String resolveModelLabel(String providerName) {
        if (providerName != null && providerName.contains("Mock")) {
            return "deterministic-mock";
        }
        String configured = System.getenv("AI_MODEL");
        return configured != null && !configured.isBlank() ? configured.trim() : "provider-default";
    }

    /** Queue depth and this process's counters, for the admin status endpoint. */
    public AnalysisQueueSnapshot snapshot() {
        return new AnalysisQueueSnapshot(
                jobs.countByStatus(AnalysisJobEntity.PENDING),
                jobs.countByStatus(AnalysisJobEntity.PROCESSING),
                jobs.countByStatus(AnalysisJobEntity.COMPLETED),
                jobs.countByStatus(AnalysisJobEntity.FAILED),
                processedTotal.get(),
                failedTotal.get(),
                enabled,
                providerLabel,
                modelLabel);
    }

    /** Immutable view of queue state. */
    public record AnalysisQueueSnapshot(long pending, long processing, long completed, long failed,
                                        long processedByThisProcess, long failedByThisProcess,
                                        boolean workerEnabled, String provider, String model) {
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
