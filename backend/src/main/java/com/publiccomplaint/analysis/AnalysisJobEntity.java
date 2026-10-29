package com.publiccomplaint.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * JPA mapping of {@code app_data.complaint_analysis_jobs}, the durable queue
 * behind the persist-first submission pipeline
 * ({@code database/migrations/2026-10-13_async_analysis_pipeline.sql}).
 *
 * <p>One row per complaint, so enqueueing is idempotent by construction
 * (the primary key is the complaint id). The row is the single source of truth
 * for "has this complaint been analysed yet": nothing is held only in memory,
 * which is what makes the pipeline survive a restart or a crash.</p>
 *
 * <p>Lifecycle:</p>
 * <pre>
 *   PENDING  --claim (conditional UPDATE)-->  PROCESSING  --success--> COMPLETED
 *      ^                                          |
 *      |                                          +--failure, attempts left--> PENDING
 *      |                                          |      (next_attempt_at = backoff)
 *      +---- expired lease (worker died) ---------+--failure, attempts spent--> FAILED
 * </pre>
 */
@Entity
@Table(name = "complaint_analysis_jobs")
public class AnalysisJobEntity {

    /** Waiting for a worker; {@code next_attempt_at} gates the earliest start. */
    public static final String PENDING = "PENDING";
    /** Claimed by a worker until {@code lease_until}; an expired lease is requeued. */
    public static final String PROCESSING = "PROCESSING";
    /** Analysed (or deliberately skipped) successfully. */
    public static final String COMPLETED = "COMPLETED";
    /** Every attempt failed; the complaint itself is flagged for manual review. */
    public static final String FAILED = "FAILED";

    @Id
    @Column(name = "complaint_id", length = 8, nullable = false, updatable = false)
    private String complaintId;

    @Column(name = "status", length = 16, nullable = false)
    private String status = PENDING;

    /** Incremented when a worker claims the row, so a claim is also an attempt. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 3;

    /** Backoff gate: a PENDING job is only due once this instant has passed. */
    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt;

    /** Claim expiry. A PROCESSING row past this instant was abandoned. */
    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    /** Last failure reason, truncated; never a stack trace or a secret. */
    @Column(name = "last_error", length = 500)
    private String lastError;

    /** Which provider/model produced the analysis (audit + cost diagnosis). */
    @Column(name = "provider", length = 64)
    private String provider;

    @Column(name = "model", length = 64)
    private String model;

    /** Wall-clock analysis duration in milliseconds, for latency reporting. */
    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getComplaintId() { return complaintId; }
    public void setComplaintId(String complaintId) { this.complaintId = complaintId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }

    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }

    public LocalDateTime getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(LocalDateTime nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }

    public LocalDateTime getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(LocalDateTime leaseUntil) { this.leaseUntil = leaseUntil; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public Long getDurationMs() { return durationMs; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
