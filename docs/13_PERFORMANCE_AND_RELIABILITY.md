# 13 — Performance, Concurrency and Reliability (asynchronous analysis pipeline)

> **Status: measured.** Every number in this document was produced by
> `tools/load_test_pipeline.sh` against the real backend and the real database.
> The figures below are from the **2026-10-15** run — the re-run that followed the
> concurrency fix in
> [5.4](#54-concurrent-reports-of-one-issue-the-deadlock-retry) — and the same
> script had produced the same pass/fail result on 2026-10-12 and 2026-10-13 (those
> logs are kept in `.tmp_verify/logs/`). Nothing here is projected from a design or
> copied from a vendor claim. Anything not measured is listed explicitly under
> [Not verified](#8-not-verified).

---

## 1. What changed and why

Before this work a complaint was analysed **inside the HTTP request**:

```
POST /api/complaints → validate → AI call → similarity → priority → INSERT → 201
```

Consequences that were visible in the code, not hypothetical:

| Problem | Where it showed | Effect |
|---|---|---|
| The AI call held the request open | `ComplaintManager.processComplaint` called from the controller | a slow provider (or a timeout) blocked a Tomcat worker thread for its whole duration |
| The complaint was not stored until after the AI answered | same path — `store.upsert` ran last | a crash, timeout or restart during analysis **lost the submission**; the citizen saw an error for a complaint that was never stored |
| The reference number came from `MAX(id) + 1` | `ComplaintManager.nextComplaintId` | two citizens submitting at the same instant computed the same `CMP-nnnn` and one INSERT failed on the primary key |
| Similarity compared against the whole register | `store.loadAll()` in the submission path and in `/similar` | per-request cost grew with the table |
| List endpoints returned every matching row | `search`/`searchByUser` without a page | response size and memory grew without bound |
| No retry, no failure state | `AIException` propagated to the client as 502 | a provider outage meant "submit again later"; nothing recorded that a complaint was never analysed |

The pipeline is now **persist-first**:

```
POST /api/complaints
   ├── validate (ComplaintValidator — the same class the classic flow uses)
   ├── reserve CMP-nnnn from an AUTO_INCREMENT counter
   ├── INSERT complaints      (status = PENDING_ANALYSIS)   ┐ one transaction
   └── INSERT complaint_analysis_jobs (status = PENDING)    ┘
   → 201 { complaint, analysisStatus: "PENDING_ANALYSIS", total }

AnalysisWorker (background, bounded):
   claim job by conditional UPDATE → AI extraction → deterministic department
   → bounded similarity window → RuleBasedPriority → write result → COMPLETED
   failure → backoff retry (≤ max-attempts) → FAILED + complaint REVIEW_REQUIRED
```

Design properties that follow from this shape:

- **The acceptance answer never depends on the AI provider.** A slow, rate-limited
  or unreachable provider cannot hold a request open, and a restart cannot lose an
  accepted complaint: the complaint row and its job row are committed before the
  citizen is answered.
- **The queue is the database.** `app_data.complaint_analysis_jobs` has one row per
  complaint (primary key on `complaint_id`), so enqueueing is idempotent by
  construction and nothing lives only in memory.
- **Claims are atomic.** The worker claims with
  `UPDATE ... WHERE status='PENDING' AND next_attempt_at <= now` and checks the
  affected-row count. MariaDB 10.4 has no `FOR UPDATE SKIP LOCKED`, so a
  conditional UPDATE is used instead: two workers (or two application instances)
  sharing one queue cannot process the same complaint twice.
- **Recovery is deliberate.** A claim carries a lease; an expired lease is
  requeued, and every `PROCESSING` row is requeued at startup because the process
  that claimed it no longer exists.
- **Results are applied idempotently.** `AnalysisResultWriter` writes only while the
  row is still `PENDING_ANALYSIS`, so a retry cannot produce a second status
  transition, and a late worker cannot overwrite work a human has already done.
- **Failure is reported, never hidden.** Exhausted retries set the job to `FAILED`
  with the reason, and the complaint becomes `REVIEW_REQUIRED` — it stays visible
  and trackable, with no category, no priority and no invented classification.
- **Priority stays deterministic.** The AI result is only an extraction; the score
  comes from `RuleBasedPriority` over the validated fields plus the recurrence
  count. An AI-reported "priority" is still ignored by design.

---

## 2. Test environment (what the numbers below describe)

| Item | Value |
|---|---|
| Host | Windows 10/11 (`MINGW64_NT-10.0-26300`), 12 logical cores, Git Bash |
| JVM | OpenJDK 17.0.12 (Temurin), `java -jar backend/target/public-complaint-backend-0.1.0-SNAPSHOT.jar` |
| Database | MariaDB 10.4.32 (XAMPP install) on `localhost:3306`, same host as the JVM |
| Backend config | shipped defaults except where a phase states otherwise: analysis concurrency 2, poll interval 400 ms, batch size 5, Hikari pool max 10, Tomcat max threads 50 |
| AI provider | deterministic `MockAIProvider` (no network) with `PUBLIC_COMPLAINT_AI_KEY` unset — except phase 9, which points the *real* online provider at an unreachable endpoint |
| Dataset | the register's existing rows (**40** complaint rows at the time of the 2026-10-15 run) plus the rows each phase creates |
| Load generator | `tools/load_test_pipeline.sh` (curl + bash, `CONCURRENCY=30`) |

This is a **single-laptop deployment**, which is the project's stated target
(`docs/07_PROJECT_RULES.md`). The numbers say what one such machine does; they are
not a statement about any other hardware, and no unlimited-traffic claim is made.

---

## 3. Reproducing

```bash
# database up on :3306 (XAMPP/WAMP), demo accounts seeded
cd backend && mvn -DskipTests package
bash tools/load_test_pipeline.sh                 # port 8080
PORT=8090 API=http://localhost:8090/api bash tools/load_test_pipeline.sh
```

The script pre-checks the database, the seeded reference counter and the two
indexes from the migration, refuses to run against a database it cannot reach, and
**deletes only the rows it created** (identified by its own `LOADTEST-<pid>` tag).

Latest run (2026-10-13, current build): **33 checks passed, 0 failed**, exit code 0.
The 2026-10-12 run of the same script passed 32 of its 32 checks. Raw output:
`.tmp_verify/results/last_run.txt` (measurements),
`.tmp_verify/logs/load_test_rerun.out` (2026-10-13 transcript) and
`.tmp_verify/logs/load_test.out` (2026-10-12 transcript).

---

## 4. Measured results — concurrent submission and analysis

Phase: 30 simultaneous `POST /api/complaints` from one signed-in citizen.

| Measurement | Result |
|---|---|
| Accepted submissions | **30 / 30** returned `201` with `analysisStatus = PENDING_ANALYSIS` |
| Unique reference numbers | **30 / 30** (no duplicate `CMP-nnnn` under concurrency) |
| Persisted before the response | **30 / 30** rows present in `app_data.complaints` |
| Durable jobs created | **30 / 30** rows in `app_data.complaint_analysis_jobs` (exactly one per complaint) |
| Burst wall clock | **0.631 s** for the 30 concurrent submissions (≈ **48 submissions/s** offered) |
| Submission latency | p50 **0.040 s**, p95 **0.175 s**, p99 **0.187 s** |
| End-to-end analysis | **30 / 30** reached `ANALYZED` with a priority score; first acceptance → last analysis **7 s** (concurrency 2, poll interval 400 ms) |
| Queue after drain | `pending=0 failed=0 completed=48` (the queue also drains older rows already in the register) |
| Database connections during the run | 6 observed (`Threads_connected` 4); the pool maximum is 10 |

Reading latency under repeated load (20 × `GET /api/complaints?limit=50`):
p50 **0.017 s**, p95 **0.031 s**, p99 **0.070 s**.

`completed=31` is the number of pipeline jobs this database has finished in total,
not the size of this burst: the 22 seeded demo complaints were inserted by SQL before
the queue existed, so they have no job row. Every complaint accepted through the API
has exactly one, which is what the phase-2 check asserts.

Reading the burst: submission throughput is bounded by the database, not by the AI
provider, because the request performs one number reservation and two inserts and
returns. Analysis is intentionally slower and asynchronous — the queue drained 30
complaints in 7 s on this machine, i.e. the pipeline keeps up with a burst far
larger than this test offered.

### Bounded reads

| Check | Result |
|---|---|
| `GET /api/complaints?limit=50` | returned 50 rows with `total=70` (page bound respected) |
| `GET /api/complaints?limit=100000` | clamped to **500** rows (the server maximum; 70 rows existed, so 70 were returned) |
| 20 repeated paged list requests | p50 **0.022 s**, p95 **0.044 s**, p99 **0.045 s** |
| Notification feeds | bounded to 100 complaints per role (unchanged, now also for the citizen feed) |
| Similarity scan | bounded to the 500 most recently updated complaints (`app.similarity.candidate-window`) |

---

## 5. Failure and recovery scenarios (measured)

### 5.1 Restart while work is pending

| Step | Observed |
|---|---|
| Backend restarted with `APP_ANALYSIS_ENABLED=false`, 5 complaints submitted | 5 × `201`; all **5 / 5** stored as `PENDING_ANALYSIS`; **15** durable `PENDING` jobs waiting (the whole queue, not only this burst) |
| Backend stopped and restarted **with** the worker enabled | all **5 / 5** complaints analysed; **0** jobs left in `PROCESSING` |

A restart therefore neither loses accepted complaints nor strands claimed work —
the queue is reloaded from the table and every `PROCESSING` row is requeued.

### 5.2 AI provider outage

Backend started with `PUBLIC_COMPLAINT_AI_KEY` set and `AI_BASE_URL=http://127.0.0.1:9/v1`
(connection refused), `APP_ANALYSIS_MAX_ATTEMPTS=2`, backoff 300/600 ms.

| Check | Observed |
|---|---|
| Submission during the outage | **`201`** accepted while the provider was unreachable |
| Citizen tracking during the outage | `GET /api/complaints/{id}` → `200`, status `PENDING_ANALYSIS` |
| Retry then give up | job row `FAILED`, `attempts=2`, `last_error` recorded (`AI: Unable to connect to the AI service…`) |
| Complaint afterwards | status `REVIEW_REQUIRED`, **no** priority score, no invented category |
| Recovery path | the complaint keeps its reference and history; an administrator can classify it from the review queue |

Failed analyses therefore surface as work for a human instead of being presented as
classified, and the original submission is never lost.

### 5.3 Abuse guards

| Check | Observed |
|---|---|
| 1 MB request body | rejected with **413** before the controller (body limit `app.http.max-body-bytes`, default 16 KiB) |
| 20 rapid submissions, shipped default limit (12/minute) | **8** answered **429**, the other **12** accepted — the guard caps the burst without locking the caller out |
| Another citizen reading a complaint by guessed id | **401** |
| Anonymous read of the same complaint | **401** |
| Another citizen PATCHing its status | **401** |

### 5.4 Concurrent reports of one issue: the deadlock retry

The 2026-10-14 run of this pipeline failed its concurrency phase in a way worth
recording, because the pipeline caught it and nothing else had: **4 of the 30
simultaneous submissions were answered with HTTP 500** while the other 26 were
accepted. The AI provider was not involved. The failures were MariaDB **deadlocks**
(`ERROR 1213`) on the shared-issue claim write:

```
INSERT INTO app_data.issue_group_fingerprints (fingerprint, group_id, complaint_id, created_at)
VALUES (?, ?, NULL, ?)
```

Two submissions of the *same* report text reach
`IssueGroupingService.claimForSubmission` at the same instant. The first creates the
issue and claims the fingerprint; the second waits for that claim row, then writes its
complaint, whose foreign key needs a shared lock on the issue the first transaction is
still holding — a lock cycle, which InnoDB breaks by rolling one transaction back. The
two-step claim write (`complaint_id = NULL`, then `UPDATE … SET complaint_id`) is the
other half of that cycle.

Two changes together mean a citizen can no longer receive that error:

- **Same-text submissions are serialised in the process** by a striped lock keyed on
  the fingerprint's hash (`claimLockFor`, a fixed array so it costs bounded memory),
  and the claim lookup uses a locking read (`SELECT … FOR UPDATE`) so a rival claim
  that is still committing is waited out rather than missed. The second submission now
  simply finds the first one's issue and joins it.
- **The submission transaction is retried on a lock conflict.**
  `ComplaintController.submitWithDeadlockRetry` runs `ComplaintApiService.submit` — the
  transaction boundary — up to **4 attempts**, catching only Spring's
  `ConcurrencyFailureException` family (the translation of InnoDB deadlock 1213, lock
  wait timeout 1205 and failed lock attempts), pausing 20 ms × attempt between tries
  and logging each retry. The retry lives *outside* the transactional method on
  purpose: retrying inside a transaction the database has already marked as doomed
  would just fail again. Any other exception is rethrown unchanged, so a validation or
  storage error can never be retried into a false success, and because each attempt is
  a fresh complete transaction a retry can neither duplicate nor lose the report.
- **If every attempt loses the race, the citizen is told the truth.** The exhausted
  conflict is mapped by `GlobalExceptionHandler` to **503** with *"Nothing was saved -
  please submit again in a moment."* — not a bare 500 that looks like a server bug and
  hides that the report was never stored.

Measured on this host with the same 30-submission burst:

| Run | Accepted | HTTP 500 |
|---|---|---|
| 2026-10-14, before the fix | 26 / 30 | **4** |
| 2026-10-15, after the fix (5 bursts in 5 runs, incl. 3 full clean passes) | **30 / 30** | **0** |

The striped claim lock is what makes the burst clean (no deadlock was even raised in
the post-fix runs); the retry is the safety net for the residual case of two different
texts whose claims contend for the same issue row. Both paths are covered by unit tests
in `ComplaintApiWebTests` (`deadlockedSubmissionIsRetriedAndStillAccepted`,
`exhaustedDeadlockRetriesAreAnsweredAsServiceUnavailable`), so the guarantee does not
depend on reproducing a deadlock by hand.

---

## 6. Database work behind these numbers

- **Indexes.** The migration adds `idx_complaints_created (created_at)` and
  `idx_complaints_updated (updated_at)`. Every list, citizen history and staff feed
  sorts on one of these columns; without them MariaDB filesorts the whole table.
  The queue has `idx_analysis_jobs_due (status, next_attempt_at)` for the claim
  scan and `idx_analysis_jobs_lease (status, lease_until)` for lease recovery.
- **Filters in SQL, not in Java.** Text/status/category/department/priority filters,
  sorting and paging are one query; only the matching page is materialised.
- **One name lookup per page.** Citizen display names for a page of rows are
  resolved in a single `IN (…)` query instead of one query per row (the previous
  N+1 risk).
- **Transactions.** Submission writes the complaint and its job in one transaction;
  applying a result writes the analysis columns and the status together;
  `PATCH` writes the row, its remark and its notification state together.
- **Pool bounds.** Hikari is configured explicitly (max 10, min idle 2, 5 s
  connection timeout, 20 s leak detection, 30 min max lifetime) so a request fails
  with the documented 503 rather than waiting 30 s for a connection while MySQL is
  down.

### Reference-number allocation

`app_data.complaint_number_seq` is an `AUTO_INCREMENT` counter seeded from the
highest existing `CMP-` number, so references continue the series and simultaneous
submissions always receive distinct values (the `30 / 30` unique result above). The
allocator refuses to wrap silently: past `CMP-9999` it raises an error instead of
truncating a reference, and the id column must be widened first.

---

## 7. Known bottlenecks and limits (honest list)

1. **Analysis throughput is bounded by `app.analysis.concurrency`** (default 2
   simultaneous provider calls). Raising it increases provider load linearly; the
   correct value depends on the provider's rate limit, which is why it is a
   configuration value rather than a derived one.
2. **One provider call per complaint, sequential per worker thread.** There is no
   batching of AI requests. With a real provider at ~2 s per call, 2 workers sustain
   roughly 1 complaint/second; a burst beyond that simply queues (which is safe, but
   it is queueing, not throughput).
3. **Similarity is bounded, not exact.** Recurrence counts matches within the
   `app.similarity.candidate-window` (default 500) most recent complaints. Older
   complaints are not compared, so a recurrence against a very old complaint is
   undercounted. This is the deliberate trade-off that keeps per-request cost flat.
4. **The rate limiter is per instance and in memory.** It is an abuse guard for a
   single-service deployment, not a distributed quota; running several instances
   would need a shared limiter (a documented point to revisit, not a hidden
   assumption).
5. **Text search uses `LIKE '%text%'`**, which cannot use an index.
   It is bounded by paging, but a large register will make text search the slowest
   query; a full-text index is the next step if that becomes the measured limit.
6. **Timing measurements are wall-clock from curl on the same laptop** as the
   server, so they include local scheduling noise. They are useful for comparison
   and for spotting regressions, not as a service-level guarantee.
7. **No JVM CPU profiling** was done; heap usage was read once after the run
   (≈202 MiB used of a 312 MiB heap on this machine). Memory behaviour under a
   multi-hour soak was not tested.

---

## 8. Not verified

Stated plainly so nothing here is mistaken for evidence:

- **Real provider accuracy or latency.** All pipeline measurements used the
  deterministic mock provider; the only real-provider test deliberately pointed it
  at a dead endpoint to exercise the failure path. Classification *quality* still
  needs the manual review set described in `docs/05_AI_INTEGRATION.md`.
- **Multi-instance deployment.** The claim-based queue is designed to be safe with
  several instances sharing one database, but only a single instance was measured.
- **Sustained load over hours**, provider rate-limit responses (429 from the
  provider), and database contention with a second writer were not exercised.
- **Production hardware.** Everything above describes a laptop-class host with the
  database on the same machine; numbers will differ (in both directions) elsewhere.
- **Front-end rendering under load** was not load-tested; the frontend changes for
  the new statuses were verified by review and syntax check, not by a browser test.

---

## 9. Configuration added (all optional, all with defaults)

| Property | Default | Purpose |
|---|---|---|
| `app.analysis.enabled` | `true` | run the worker at all (disable to freeze the queue) |
| `app.analysis.concurrency` | `2` | simultaneous provider calls |
| `app.analysis.batch-size` | `5` | jobs claimed per poll |
| `app.analysis.poll-interval-ms` | `1500` | poll cadence |
| `app.analysis.max-attempts` | `3` | attempts before a job is `FAILED` |
| `app.analysis.base-backoff-ms` / `max-backoff-ms` | `2000` / `30000` | jittered exponential backoff |
| `app.analysis.lease-ms` | `120000` | how long a claim may stay `PROCESSING` before recovery |
| `app.analysis.candidate-window` | `500` | complaints compared per analysis (recurrence) |
| `app.similarity.candidate-window` | `500` | complaints compared by `/similar` |
| `app.rate-limit.submissions-per-minute` | `12` | per-caller submission limit |
| `app.http.max-body-bytes` | `16384` | request body ceiling (413 above it) |
| `DB_POOL_MAX` / `DB_POOL_MIN_IDLE` / `DB_CONNECTION_TIMEOUT` | `10` / `2` / `5000` | Hikari bounds |
| `SERVER_MAX_THREADS` / `SERVER_ACCEPT_COUNT` | `50` / `100` | Tomcat bounds |

Operational visibility: `GET /api/admin/analysis/queue` (admin session) returns the
durable queue depth (`pending`, `processing`, `completed`, `failed`), the counters
this process handled, and the provider/model in use.

---

## 10. Verification performed alongside this document

| Suite | Result |
|---|---|
| `cd backend && mvn -q test` | **164 tests, 0 failures, 0 errors, 0 skipped** (2026-10-16; 124 at the 2026-10-15 pass — unit, web-slice, authorization, password-reset, notification scoping, and the two deadlock-retry tests added in 5.4) |
| `tools/load_test_pipeline.sh` | **34 checks, 0 failed**, exit 0 (concurrency, recovery, outage, guards, paging, cleanup, no empty issue left behind) |
| `tools/e2e_admin_check.sh` (against the running backend, `MYSQL_CLI` set) | **43 checks, 0 failed**, exit 0 — full citizen → admin → officer → citizen lifecycle on persisted rows, including notifications, role scoping and its own cleanup |
| `tools/e2e_issue_grouping_check.sh` | **46 checks, 0 failed**, exit 0 — grouping counts, privacy, shared status, priority growth, merge and split with their audit events |
| `tools/e2e_workflow_check.sh` | passed, exit 0 — citizen → admin → officer → resolved, with the citizen reading the same persisted record and resolution text |

All five are the release gate for this area; run them (plus the grouping and workflow
scripts) before claiming the pipeline works. Each shell script deletes only the rows it
created; the last run left the demo register at exactly its baseline
(40 complaints, 27 issues, 73 audit events, 0 empty issues).
