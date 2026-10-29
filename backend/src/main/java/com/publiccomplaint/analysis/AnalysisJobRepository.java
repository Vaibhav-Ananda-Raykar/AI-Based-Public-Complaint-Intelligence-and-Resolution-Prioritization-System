package com.publiccomplaint.analysis;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Queue operations for the analysis pipeline. Everything here is expressed as a
 * conditional SQL statement rather than a read-then-write, so two workers (or
 * two application instances) can share one queue without a distributed lock:
 * the claim only succeeds if the row is still PENDING and due, and the caller
 * checks the number of affected rows.
 *
 * <p>MariaDB 10.4 has no {@code SELECT ... FOR UPDATE SKIP LOCKED}, which is the
 * usual way to build this; the conditional UPDATE below gives the same safety
 * with a feature that is available on both MariaDB and MySQL.</p>
 */
@Repository
public interface AnalysisJobRepository extends JpaRepository<AnalysisJobEntity, String> {

    /** Ids of jobs that are due now, oldest first. Bounded by {@code pageable}. */
    @Query("SELECT j.complaintId FROM AnalysisJobEntity j "
            + "WHERE j.status = :pending AND j.nextAttemptAt <= :now "
            + "ORDER BY j.nextAttemptAt ASC, j.createdAt ASC")
    List<String> findDueIds(@Param("pending") String pending,
                            @Param("now") LocalDateTime now,
                            Pageable pageable);

    /**
     * Atomically claims one job: succeeds only while the row is still PENDING
     * and due, and counts the attempt. Returns the number of affected rows, so
     * {@code 1} means "this caller owns the job" and {@code 0} means another
     * worker got there first.
     */
    @Modifying
    @Transactional
    @Query("UPDATE AnalysisJobEntity j SET j.status = :processing, j.attempts = j.attempts + 1, "
            + "j.leaseUntil = :leaseUntil, j.updatedAt = :now "
            + "WHERE j.complaintId = :id AND j.status = :pending AND j.nextAttemptAt <= :now")
    int claim(@Param("id") String id,
              @Param("pending") String pending,
              @Param("processing") String processing,
              @Param("leaseUntil") LocalDateTime leaseUntil,
              @Param("now") LocalDateTime now);

    /**
     * Recovers jobs abandoned mid-analysis (worker crash, kill -9, machine
     * restart): a claim whose lease has expired goes back to PENDING so another
     * attempt can pick it up. This is what makes a restart safe rather than a
     * source of silently lost complaints.
     */
    @Modifying
    @Transactional
    @Query("UPDATE AnalysisJobEntity j SET j.status = :pending, j.leaseUntil = NULL, "
            + "j.nextAttemptAt = :now, j.updatedAt = :now "
            + "WHERE j.status = :processing AND (j.leaseUntil IS NULL OR j.leaseUntil < :now)")
    int requeueExpiredLeases(@Param("pending") String pending,
                             @Param("processing") String processing,
                             @Param("now") LocalDateTime now);

    /**
     * Startup recovery: when the application starts, no worker from the previous
     * process exists any more, so every PROCESSING row is abandoned regardless of
     * its lease. Requeueing them all is deliberately more aggressive than the
     * expiry check because the in-flight work is already lost.
     */
    @Modifying
    @Transactional
    @Query("UPDATE AnalysisJobEntity j SET j.status = :pending, j.leaseUntil = NULL, "
            + "j.nextAttemptAt = :now, j.updatedAt = :now "
            + "WHERE j.status = :processing")
    int requeueAllProcessing(@Param("pending") String pending,
                             @Param("processing") String processing,
                             @Param("now") LocalDateTime now);

    /** Schedules another attempt after a backoff delay, recording why it failed. */
    @Modifying
    @Transactional
    @Query("UPDATE AnalysisJobEntity j SET j.status = :pending, j.lastError = :error, "
            + "j.nextAttemptAt = :nextAttemptAt, j.leaseUntil = NULL, j.updatedAt = :now "
            + "WHERE j.complaintId = :id")
    int scheduleRetry(@Param("id") String id,
                      @Param("pending") String pending,
                      @Param("error") String error,
                      @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
                      @Param("now") LocalDateTime now);

    /** Gives up on a job after its final failed attempt. */
    @Modifying
    @Transactional
    @Query("UPDATE AnalysisJobEntity j SET j.status = :failed, j.lastError = :error, "
            + "j.leaseUntil = NULL, j.updatedAt = :now WHERE j.complaintId = :id")
    int markFailed(@Param("id") String id,
                   @Param("failed") String failed,
                   @Param("error") String error,
                   @Param("now") LocalDateTime now);

    /** Records success together with what produced it and how long it took. */
    @Modifying
    @Transactional
    @Query("UPDATE AnalysisJobEntity j SET j.status = :completed, j.provider = :provider, "
            + "j.model = :model, j.durationMs = :durationMs, j.lastError = NULL, "
            + "j.leaseUntil = NULL, j.updatedAt = :now WHERE j.complaintId = :id")
    int markCompleted(@Param("id") String id,
                      @Param("completed") String completed,
                      @Param("provider") String provider,
                      @Param("model") String model,
                      @Param("durationMs") Long durationMs,
                      @Param("now") LocalDateTime now);

    long countByStatus(String status);

    /** Oldest job still waiting, used to report queue latency. */
    @Query("SELECT MIN(j.createdAt) FROM AnalysisJobEntity j WHERE j.status = :pending")
    LocalDateTime oldestPendingCreatedAt(@Param("pending") String pending);
}
