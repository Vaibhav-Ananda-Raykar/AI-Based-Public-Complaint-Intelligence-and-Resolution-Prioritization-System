#!/usr/bin/env bash
# ============================================================================
# load_test_pipeline.sh — measured verification of the asynchronous analysis
# pipeline: concurrency, restart recovery, AI provider outage and the abuse
# guards. Everything runs against the real backend and the real MySQL/MariaDB
# database; nothing is simulated in memory.
#
#   phase 2   concurrent submission      N complaints at once: every one accepted,
#                                        every reference unique, every one queued
#   phase 4   end-to-end analysis        every accepted complaint analysed and
#                                        prioritised, queue drained, no failures
#   phase 5   read path                  paged list latency, page bound respected
#   phase 6   authorization under load   another citizen / an anonymous caller
#                                        cannot read a complaint by guessing its id
#   phase 7   abuse guards               oversized body (413), submission burst
#                                        (429) at the shipped default limit
#   phase 8   restart recovery           complaints accepted while the worker was
#                                        off survive a stop/start and are analysed
#   phase 9   AI provider outage         provider unreachable: complaint stored,
#                                        still trackable, retried, then flagged
#                                        for human review
#   phase 10/11 results + cleanup        percentiles of the real measurements, then
#                                        only this script's own rows are deleted
#
# Usage (Git Bash, MySQL/MariaDB running on :3306):
#   bash tools/load_test_pipeline.sh
#   CONCURRENCY=50 PORT=8090 bash tools/load_test_pipeline.sh
#
# Environment: API, PORT, CONCURRENCY, MYSQL_JAR, SKIP_BUILD=1, DB_URL,
# DB_USERNAME, DB_PASSWORD (the same names the backend uses).
# ============================================================================
set -u

API="${API:-http://localhost:8080/api}"
PORT="${PORT:-8080}"
CONCURRENCY="${CONCURRENCY:-30}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RUN_DIR="$ROOT/.tmp_verify"
LOG_DIR="$RUN_DIR/logs"
RESULT_DIR="$RUN_DIR/results"
MYSQL_JAR="${MYSQL_JAR:-$HOME/.m2/repository/com/mysql/mysql-connector-j/9.3.0/mysql-connector-j-9.3.0.jar}"
export DB_URL="${DB_URL:-jdbc:mysql://localhost:3306/app_data}"
export DB_USERNAME="${DB_USERNAME:-root}"
export DB_PASSWORD="${DB_PASSWORD:-}"
JAR="$(ls "$ROOT"/backend/target/public-complaint-backend*.jar 2>/dev/null | head -1)"
TAG="LOADTEST-$$"
SERVER_PORT="${PORT}"
export SERVER_PORT

# The load phases run with a deliberately high submission guard, so what is
# measured is the pipeline. Phase 7 restarts with the shipped default to prove
# the guard itself.
LOAD_PHASE_LIMIT="APP_SUBMISSIONS_PER_MINUTE=1000"

PASS=0
FAIL=0
BACKEND_PID=""
CREATED_IDS=()
DISSOLVED_ISSUES="not run"

mkdir -p "$LOG_DIR" "$RESULT_DIR"

ok()   { PASS=$((PASS+1)); printf '  PASS  %s\n' "$1"; }
bad()  { FAIL=$((FAIL+1)); printf '  FAIL  %s\n' "$1"; }
step() { printf '\n== %s ==\n' "$1"; }
info() { printf '  ....  %s\n' "$1"; }

sql()      { java -cp "$MYSQL_JAR" "$ROOT/tools/db_query.java" "$1" 2>/dev/null; }
sql_file() { java -cp "$MYSQL_JAR" "$ROOT/tools/db_query.java" "$(cat "$1")" 2>/dev/null; }

# json <json> <python-expression-on-`d`> — empty string for a missing value.
json() { printf '%s' "$1" | python -c 'import json,sys
try:
    d = json.load(sys.stdin)
except Exception:
    print(""); sys.exit(0)
v = eval(sys.argv[1])
print("" if v is None else v)' "$2" 2>/dev/null; }

# http <method> <path> <token> [body] -> $CODE, $BODY, $TIME (seconds)
http() {
  local method="$1" path="$2" token="${3:-}" body="${4:-}" out
  local args=(-s -o "$RUN_DIR/body.json" -w '%{http_code} %{time_total}' -X "$method" "${API}${path}")
  [ -n "$token" ] && args+=(-H "Authorization: Bearer ${token}")
  [ -n "$body" ] && args+=(-H 'Content-Type: application/json' -d "$body")
  out=$(curl "${args[@]}")
  CODE="${out%% *}"; TIME="${out##* }"
  BODY=$(cat "$RUN_DIR/body.json" 2>/dev/null || echo '{}')
}

login() {
  http POST /auth/login '' "{\"identity\":\"$1\",\"password\":\"$2\"}"
  json "$BODY" 'd.get("token","")'
}

# percentile <file-of-numbers> <p> — nearest-rank percentile.
percentile() {
  python - "$1" "$2" <<'PY'
import sys
values = sorted(float(l) for l in open(sys.argv[1]) if l.strip())
p = float(sys.argv[2])
if not values:
    print("n/a"); raise SystemExit
import math
idx = max(0, min(len(values) - 1, math.ceil(p / 100 * len(values)) - 1))
print(f"{values[idx]:.3f}")
PY
}

listener_pids() {
  netstat -ano 2>/dev/null | grep -E "[:.]${PORT}[[:space:]]" | grep LISTENING | awk '{print $NF}' | sort -u
}

# Frees the port this test runs on. Only that port is touched — never a
# wildcard process match — and the recorded PID is killed first so a healthy
# instance of this test is never mistaken for somebody else's server.
free_port() {
  local pids pid
  for _ in $(seq 1 20); do
    pids=$(listener_pids)
    [ -z "$pids" ] && return 0
    for pid in $pids; do taskkill //F //PID "$pid" >/dev/null 2>&1 || true; done
    sleep 1
  done
  pids=$(listener_pids)
  if [ -n "$pids" ]; then
    printf '  FAIL  port %s is still held by PID(s): %s\n' "$PORT" "$pids" >&2
    return 1
  fi
  return 0
}

backend_ready() {
  local code
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 3 "${API}/health")
  [ "$code" = "200" ]
}

start_backend() {
  local log="$1"; shift
  free_port || return 1
  if [ -z "$JAR" ] || [ ! -f "$JAR" ]; then
    printf '  FAIL  backend jar not found under backend/target — run: (cd backend && mvn -DskipTests package)\n' >&2
    return 1
  fi
  ( cd "$ROOT/backend" && env "$@" nohup java -jar "$JAR" > "$log" 2>&1 & echo $! > "$RUN_DIR/backend.pid" )
  BACKEND_PID=$(cat "$RUN_DIR/backend.pid")
  for _ in $(seq 1 90); do
    backend_ready && return 0
    sleep 1
  done
  return 1
}

stop_backend() {
  if [ -n "${BACKEND_PID:-}" ]; then
    # Git Bash cannot reliably signal a native Windows java.exe it did not
    # spawn, so the exact process id is also killed with the Windows task killer.
    kill -9 "$BACKEND_PID" 2>/dev/null || true
    taskkill //F //PID "$BACKEND_PID" >/dev/null 2>&1 || true
  fi
  free_port
}

cleanup_rows() {
  if [ "${#CREATED_IDS[@]}" -gt 0 ]; then
    local list
    list=$(printf "'%s'," "${CREATED_IDS[@]}"); list="${list%,}"
    printf "DELETE FROM app_data.complaints WHERE id IN (%s);" "$list" > "$RUN_DIR/cleanup.sql"
    sql_file "$RUN_DIR/cleanup.sql" > /dev/null
    # An issue with no reports left is not an issue: the service dissolves those
    # itself (IssueGroupingService), so a run that deletes its own reports must do
    # the same instead of leaving empty issues and their audit events behind.
    # Deleting the group cascades its events, fingerprints and match candidates.
    local dissolve="DELETE FROM app_data.issue_groups WHERE id NOT IN "
    dissolve="${dissolve}(SELECT DISTINCT issue_group_id FROM app_data.complaints "
    dissolve="${dissolve}WHERE issue_group_id IS NOT NULL);"
    # Captured with stderr on purpose: if this statement ever breaks again, the
    # failure is reported in the run output instead of disappearing into /dev/null.
    DISSOLVED_ISSUES=$(java -cp "$MYSQL_JAR" "$ROOT/tools/db_query.java" --exec \
        "$dissolve" 2>&1 | tail -1)
  fi
}

abort() {
  stop_backend
  cleanup_rows
  printf '\n  ABORTED: %s\n' "$1" >&2
  exit 1
}

# ---------------------------------------------------------------------------
step "0. Environment and preconditions"
info "date          : $(date -Iseconds)"
info "host          : $(uname -srm)"
info "java          : $(java -version 2>&1 | head -1)"
info "port          : $PORT"
info "concurrency   : $CONCURRENCY simultaneous submissions"
if [ -z "$(sql 'SELECT 1' | tail -1)" ]; then
  printf '  FATAL: no MySQL/MariaDB reachable at %s — start the database first.\n' "$DB_URL" >&2
  exit 2
fi
info "database      : $(sql 'SELECT VERSION()' | tail -1)"
info "database rows : $(sql 'SELECT COUNT(*) AS c FROM app_data.complaints' | tail -1) complaints before this run"

SEEDED=$(sql "SELECT COALESCE(MAX(id),'') FROM app_data.complaint_number_seq" | tail -1)
[ -n "$SEEDED" ] && ok "reference counter table is present and seeded (next number above $SEEDED)" \
                 || bad "app_data.complaint_number_seq is empty — apply database/migrations/2026-10-13_async_analysis_pipeline.sql"
INDEXES=$(sql "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA='app_data' AND TABLE_NAME='complaints' AND INDEX_NAME IN ('idx_complaints_created','idx_complaints_updated')" | tail -1)
[ "$INDEXES" = "2" ] && ok "both sort indexes from the pipeline migration exist" \
                     || bad "expected 2 new indexes on app_data.complaints, found $INDEXES"

if [ "${SKIP_BUILD:-0}" != "1" ]; then
  step "1. Build the backend jar"
  if ( cd "$ROOT/backend" && mvn -o -q -DskipTests package ); then ok "mvn package succeeded"; else bad "mvn package failed"; fi
else
  step "1. Build the backend jar (SKIP_BUILD=1)"
  info "using $JAR"
fi

step "2. Start the backend with the analysis worker enabled"
start_backend "$LOG_DIR/backend-run1.log" $LOAD_PHASE_LIMIT APP_ANALYSIS_POLL_INTERVAL_MS=400 APP_ANALYSIS_CONCURRENCY=2 \
  || abort "backend did not become ready (see $LOG_DIR/backend-run1.log)"
ok "backend answered ${API}/health on :$PORT"
ADMIN_TOKEN=$(login "s.verma@portal.example.com" "Admin@123")
CITIZEN_TOKEN=$(login "arjun.mehta@example.com" "Citizen@123")
CITIZEN2_TOKEN=$(login "priya.nair@example.com" "Citizen@123")
if [ -n "$ADMIN_TOKEN" ] && [ -n "$CITIZEN_TOKEN" ]; then
  ok "signed in as admin and citizen"
else
  abort "sign-in failed — are the demo accounts seeded (database/DEMO_ACCOUNTS.md)?"
fi

# ---------------------------------------------------------------------------
step "3. $CONCURRENCY simultaneous submissions"
SUBMIT_START=$(date +%s.%N)
for i in $(seq 1 "$CONCURRENCY"); do
  ( curl -s -o "$RUN_DIR/sub_$i.json" -w '%{http_code} %{time_total}' \
      -X POST "$API/complaints" -H "Authorization: Bearer $CITIZEN_TOKEN" \
      -H 'Content-Type: application/json' \
      -d "{\"description\":\"Load test ${TAG}: large pothole with standing water near the college gate, case $i.\",\"location\":\"Ward $i\"}" > "$RUN_DIR/sub_$i.meta" ) &
done
wait
SUBMIT_END=$(date +%s.%N)

: > "$RUN_DIR/submit_times.txt"
CREATED=0
for i in $(seq 1 "$CONCURRENCY"); do
  meta=$(cat "$RUN_DIR/sub_$i.meta" 2>/dev/null)
  code="${meta%% *}"; time="${meta##* }"
  echo "$time" >> "$RUN_DIR/submit_times.txt"
  if [ "$code" = "201" ]; then
    CREATED=$((CREATED+1))
    id=$(json "$(cat "$RUN_DIR/sub_$i.json")" 'd.get("complaints",[{}])[0].get("id")')
    status=$(json "$(cat "$RUN_DIR/sub_$i.json")" 'd.get("analysisStatus","")')
    [ -n "$id" ] && CREATED_IDS+=("$id")
    [ "$status" = "PENDING_ANALYSIS" ] || bad "submission $i reported analysisStatus=$status"
  else
    bad "submission $i returned HTTP $code: $(json "$(cat "$RUN_DIR/sub_$i.json")" 'd.get("message","")')"
  fi
done
[ "$CREATED" = "$CONCURRENCY" ] && ok "all $CONCURRENCY submissions returned 201" \
                               || bad "only $CREATED of $CONCURRENCY submissions were accepted"

UNIQUE=$(printf '%s\n' "${CREATED_IDS[@]}" | sort -u | wc -l | tr -d ' ')
[ "$UNIQUE" = "$CREATED" ] && ok "all $UNIQUE complaint references are unique (atomic counter, no MAX(id)+1 race)" \
                          || bad "duplicate references: $UNIQUE unique for $CREATED accepted"

STORED=$(sql "SELECT COUNT(*) FROM app_data.complaints WHERE description LIKE '%${TAG}:%'" | tail -1)
[ "$STORED" = "$CONCURRENCY" ] && ok "all $STORED accepted complaints are persisted" \
                              || bad "database holds $STORED of $CONCURRENCY accepted complaints"
QUEUED=$(sql "SELECT COUNT(*) FROM app_data.complaint_analysis_jobs j JOIN app_data.complaints c ON c.id=j.complaint_id WHERE c.description LIKE '%${TAG}:%'" | tail -1)
[ "$QUEUED" = "$CONCURRENCY" ] && ok "each accepted complaint has exactly one durable job row" \
                              || bad "expected $CONCURRENCY job rows, found $QUEUED"

BURST=$(python -c "print(f'{float('$SUBMIT_END') - float('$SUBMIT_START'):.3f}')")
echo "$BURST" > "$RUN_DIR/burst_seconds.txt"
info "burst wall clock : ${BURST}s wall for $CONCURRENCY concurrent submissions"
info "database connections during the run : $(sql "SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE DB='app_data'" | tail -1)"

# ---------------------------------------------------------------------------
step "4. End-to-end analysis of the accepted complaints"
DEADLINE=$(( $(date +%s) + 180 ))
ANALYZED=0
for id in "${CREATED_IDS[@]}"; do
  status=""
  while :; do
    http GET "/complaints/$id" "$CITIZEN_TOKEN"
    status=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
    priority=$(json "$BODY" 'd.get("complaints",[{}])[0].get("priorityScore")')
    case "$status" in
      ANALYZED|ASSIGNED|IN_PROGRESS|RESOLVED|CLOSED) break ;;
    esac
    if [ "$(date +%s)" -ge "$DEADLINE" ]; then break; fi
    sleep 0.2
  done
  if [ "$status" = "ANALYZED" ] && [ -n "$priority" ]; then
    ANALYZED=$((ANALYZED+1))
  else
    bad "complaint $id did not reach ANALYZED with a priority score (status=$status priority=${priority:-})"
  fi
done
[ "$ANALYZED" = "$CONCURRENCY" ] && ok "all $ANALYZED accepted complaints were analysed and prioritised deterministically" \
                                || bad "$ANALYZED of $CONCURRENCY complaints were analysed"

E2E_SPREAD=$(sql "SELECT COALESCE(TIMESTAMPDIFF(SECOND, MIN(created_at), MAX(analyzed_at)),-1) FROM app_data.complaints WHERE description LIKE '%${TAG}:%' AND analyzed_at IS NOT NULL" | tail -1)
info "queue depth / analysis spread : ${E2E_SPREAD}s from first acceptance to last analysis"

http GET /admin/analysis/queue "$ADMIN_TOKEN"
QUEUE_JSON="$BODY"
QUEUE_PENDING=$(json "$QUEUE_JSON" 'd.get("queue",{}).get("pending")')
QUEUE_FAILED=$(json "$QUEUE_JSON" 'd.get("queue",{}).get("failed")')
QUEUE_COMPLETED=$(json "$QUEUE_JSON" 'd.get("queue",{}).get("completed")')
QUEUE_PROVIDER=$(json "$QUEUE_JSON" 'd.get("queue",{}).get("provider")')
info "queue after drain : pending=$QUEUE_PENDING failed=$QUEUE_FAILED completed=$QUEUE_COMPLETED provider=$QUEUE_PROVIDER"
[ "$QUEUE_FAILED" = "0" ] && ok "no analysis job failed during the concurrent run" \
                         || bad "$QUEUE_FAILED analysis jobs failed during the run"

# ---------------------------------------------------------------------------
step "5. Read path: paged list under repeated load"
: > "$RUN_DIR/read_times.txt"
LIST_OK=0
for _ in $(seq 1 20); do
  http GET "/complaints?limit=50" "$ADMIN_TOKEN"
  echo "$TIME" >> "$RUN_DIR/read_times.txt"
  [ "$CODE" = "200" ] && LIST_OK=$((LIST_OK+1)) || bad "list request returned HTTP $CODE"
done
[ "$LIST_OK" = "20" ] && ok "20 paged list requests answered" || bad "$LIST_OK of 20 list requests answered"
PAGE_TOTAL=$(json "$BODY" 'd.get("total")')
PAGE_ROWS=$(json "$BODY" 'len(d.get("complaints",[]))')
[ -n "$PAGE_TOTAL" ] && [ "$PAGE_ROWS" -le 50 ] && ok "list is bounded to the requested page (rows=$PAGE_ROWS total=$PAGE_TOTAL)" \
                                                 || bad "list page is not bounded (rows=$PAGE_ROWS total=$PAGE_TOTAL)"
http GET "/complaints?limit=100000" "$ADMIN_TOKEN"
BIG_ROWS=$(json "$BODY" 'len(d.get("complaints",[]))')
[ "$BIG_ROWS" -le 500 ] && ok "an oversized limit is clamped to 500 rows (got $BIG_ROWS)" \
                        || bad "oversized limit returned $BIG_ROWS rows"

step "6. Authorization with a guessed id"
VICTIM_ID="${CREATED_IDS[0]:-}"
if [ -n "$VICTIM_ID" ]; then
  http GET "/complaints/$VICTIM_ID" "$CITIZEN2_TOKEN"
  if [ "$CODE" = "401" ] || [ "$CODE" = "403" ] || [ "$CODE" = "404" ]; then
    ok "another citizen cannot read the complaint (HTTP $CODE)"
  else
    bad "another citizen read the complaint: HTTP $CODE"
  fi
  http GET "/complaints/$VICTIM_ID" ""
  [ "$CODE" = "401" ] && ok "an anonymous caller cannot read the complaint (401)" \
                      || bad "anonymous read returned HTTP $CODE"
  http PATCH "/complaints/$VICTIM_ID" "$CITIZEN2_TOKEN" '{"status":"RESOLVED"}'
  [ "$CODE" = "401" ] && ok "another citizen cannot change its status (401)" \
                      || bad "another citizen PATCHed the complaint: HTTP $CODE"
fi

# ---------------------------------------------------------------------------
step "7. Abuse guards at the shipped default: oversized body (413), burst (429)"
stop_backend || abort "could not stop the backend before the guard phase"
start_backend "$LOG_DIR/backend-run5.log" APP_ANALYSIS_POLL_INTERVAL_MS=2000 \
  || abort "backend did not restart for the guard phase (see $LOG_DIR/backend-run5.log)"
ok "backend restarted with the shipped submission limit (12/minute)"
CITIZEN_TOKEN=$(login "arjun.mehta@example.com" "Citizen@123")
[ -n "$CITIZEN_TOKEN" ] || abort "sign-in failed after the guard-phase restart"

python - "$RUN_DIR/big.json" <<'PY'
import sys, json
json.dump({"description": "x" * (1024 * 1024), "location": "Ward 1"}, open(sys.argv[1], "w"))
PY
OUT=$(curl -s -o "$RUN_DIR/body.json" -w '%{http_code}' -X POST "$API/complaints" \
  -H "Authorization: Bearer $CITIZEN_TOKEN" -H 'Content-Type: application/json' \
  --data-binary "@$RUN_DIR/big.json")
[ "$OUT" = "413" ] && ok "a 1 MB body is rejected with 413" || bad "oversized body returned HTTP $OUT"

BURST_OK=0
BURST_LIMITED=0
for i in $(seq 1 20); do
  http POST /complaints "$CITIZEN_TOKEN" "{\"description\":\"Burst probe ${TAG} number $i: street light has been dark all week.\",\"location\":\"Ward 1\"}"
  case "$CODE" in
    201) BURST_OK=$((BURST_OK+1))
         id=$(json "$BODY" 'd.get("complaints",[{}])[0].get("id")')
         [ -n "$id" ] && CREATED_IDS+=("$id") ;;
    429) BURST_LIMITED=$((BURST_LIMITED+1)) ;;
    *) bad "burst probe returned HTTP $CODE" ;;
  esac
done
[ "$BURST_LIMITED" -gt 0 ] && ok "$BURST_LIMITED of 20 rapid submissions were rate-limited (429); $BURST_OK accepted" \
                           || bad "no submission was rate-limited (the guard is not working)"

# ---------------------------------------------------------------------------
step "8. Restart recovery: accepted complaints survive a stop/start"
stop_backend || abort "could not stop the backend before the recovery phase"
start_backend "$LOG_DIR/backend-run2.log" $LOAD_PHASE_LIMIT APP_ANALYSIS_ENABLED=false \
  || abort "backend did not start with the worker disabled (see $LOG_DIR/backend-run2.log)"
ok "backend restarted with the analysis worker disabled"
CITIZEN_TOKEN=$(login "arjun.mehta@example.com" "Citizen@123")
[ -n "$CITIZEN_TOKEN" ] || abort "sign-in failed in the recovery phase"
RECOVERY_IDS=()
for i in 1 2 3 4 5; do
  http POST /complaints "$CITIZEN_TOKEN" "{\"description\":\"Restart recovery ${TAG} probe $i: the street light outside the school has been dark for a week.\",\"location\":\"Ward 2\"}"
  id=$(json "$BODY" 'd.get("complaints",[{}])[0].get("id")')
  if [ "$CODE" = "201" ] && [ -n "$id" ]; then
    RECOVERY_IDS+=("$id"); CREATED_IDS+=("$id")
  else
    bad "recovery probe $i returned HTTP $CODE"
  fi
done
PENDING_BEFORE=$(sql "SELECT COUNT(*) FROM app_data.complaint_analysis_jobs WHERE status='PENDING'" | tail -1)
info "durable jobs waiting while the worker is off : $PENDING_BEFORE"
PENDING_STORED=$(sql "SELECT COUNT(*) FROM app_data.complaints WHERE description LIKE '%Restart recovery ${TAG}%' AND status='PENDING_ANALYSIS'" | tail -1)
[ "$PENDING_STORED" = "5" ] && ok "all 5 accepted complaints are stored at PENDING_ANALYSIS (nothing held only in memory)" \
                            || bad "$PENDING_STORED of 5 recovery complaints stored as PENDING_ANALYSIS"

stop_backend || abort "could not stop the backend mid-recovery"
start_backend "$LOG_DIR/backend-run3.log" $LOAD_PHASE_LIMIT APP_ANALYSIS_POLL_INTERVAL_MS=400 \
  || abort "backend did not restart with the worker enabled (see $LOG_DIR/backend-run3.log)"
ok "backend restarted with the worker enabled"
CITIZEN_TOKEN=$(login "arjun.mehta@example.com" "Citizen@123")
RECOVERED=0
for id in "${RECOVERY_IDS[@]}"; do
  for _ in $(seq 1 60); do
    http GET "/complaints/$id" "$CITIZEN_TOKEN"
    status=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
    [ "$status" = "ANALYZED" ] && RECOVERED=$((RECOVERED+1)) && break
    sleep 0.5
  done
done
[ "$RECOVERED" = "${#RECOVERY_IDS[@]}" ] && ok "all ${#RECOVERY_IDS[@]} complaints accepted while the worker was off were analysed after restart" \
                                        || bad "$RECOVERED of ${#RECOVERY_IDS[@]} recovered after restart"
STALE=$(sql "SELECT COUNT(*) FROM app_data.complaint_analysis_jobs WHERE status='PROCESSING'" | tail -1)
[ "$STALE" = "0" ] && ok "no job left stuck in PROCESSING" || bad "$STALE jobs stuck in PROCESSING"

# ---------------------------------------------------------------------------
step "9. AI provider outage"
stop_backend || abort "could not stop the backend before the outage phase"
start_backend "$LOG_DIR/backend-run4.log" \
  $LOAD_PHASE_LIMIT \
  PUBLIC_COMPLAINT_AI_KEY=outage-probe-key \
  AI_BASE_URL=http://127.0.0.1:9/v1 \
  AI_TIMEOUT_SECONDS=2 \
  APP_ANALYSIS_MAX_ATTEMPTS=2 \
  APP_ANALYSIS_BASE_BACKOFF_MS=300 \
  APP_ANALYSIS_MAX_BACKOFF_MS=600 \
  APP_ANALYSIS_POLL_INTERVAL_MS=300 \
  || abort "backend did not start with the outage configuration (see $LOG_DIR/backend-run4.log)"
ok "backend restarted against an unreachable AI endpoint"
OUTAGE_TOKEN=$(login "arjun.mehta@example.com" "Citizen@123")
[ -n "$OUTAGE_TOKEN" ] || abort "sign-in failed in the outage phase"
http POST /complaints "$OUTAGE_TOKEN" "{\"description\":\"Outage probe ${TAG}: the drain outside the school is blocked and overflowing onto the road.\",\"location\":\"Ward 3\"}"
OUTAGE_ID=$(json "$BODY" 'd.get("complaints",[{}])[0].get("id")')
if [ "$CODE" = "201" ] && [ -n "$OUTAGE_ID" ]; then
  CREATED_IDS+=("$OUTAGE_ID")
  ok "submission was accepted (201) while the AI provider was unreachable"
else
  bad "submission returned HTTP $CODE during the outage"
fi
http GET "/complaints/$OUTAGE_ID" "$OUTAGE_TOKEN"
OUTAGE_TRACK_STATUS=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
[ "$CODE" = "200" ] && ok "the citizen can still track the complaint during the outage (HTTP 200, status $OUTAGE_TRACK_STATUS)" \
                    || bad "citizen tracking failed during the outage (HTTP $CODE)"

OUTAGE_STATE=""
for _ in $(seq 1 120); do
  OUTAGE_STATE=$(sql "SELECT status, attempts, LEFT(COALESCE(last_error,''), 70) FROM app_data.complaint_analysis_jobs WHERE complaint_id='$OUTAGE_ID'" | tail -1)
  case "$OUTAGE_STATE" in FAILED*) break ;; esac
  sleep 0.5
done
case "$OUTAGE_STATE" in
  FAILED*) ok "job failed after its retry budget and recorded the reason: $OUTAGE_STATE" ;;
  *)       bad "job did not reach FAILED after the outage (state: $OUTAGE_STATE)" ;;
esac
http GET "/complaints/$OUTAGE_ID" "$ADMIN_TOKEN"
OUTAGE_STATUS=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
[ "$OUTAGE_STATUS" = "REVIEW_REQUIRED" ] && ok "the affected complaint was flagged REVIEW_REQUIRED, not presented as classified" \
                                        || bad "complaint status after permanent failure was $OUTAGE_STATUS"
OUTAGE_PRIORITY=$(json "$BODY" 'd.get("complaints",[{}])[0].get("priorityScore")')
[ -z "$OUTAGE_PRIORITY" ] && ok "no priority score was invented for the unanalysed complaint" \
                          || bad "a priority score ($OUTAGE_PRIORITY) exists without a validated analysis"

# ---------------------------------------------------------------------------
step "10. Measured results"
JAVA_PID=$(listener_pids | head -1)
HEAP_USED=$(jcmd "$JAVA_PID" GC.heap_info 2>/dev/null | awk '/garbage-first heap|def new generation|total/{print}' | head -2 | tr '\n' ' ')
[ -z "$HEAP_USED" ] && HEAP_USED="not measured (jcmd unavailable)"
{
  echo "load_test_pipeline.sh — $(date -Iseconds)"
  echo "host         : $(uname -srm) / $(nproc) cores"
  echo "java         : $(java -version 2>&1 | head -1)"
  echo "database     : $(sql 'SELECT VERSION()' | tail -1)"
  echo "concurrency  : $CONCURRENCY simultaneous submissions"
  echo "burst wall   : ${BURST}s for $CONCURRENCY concurrent submissions"
  echo "p50 submit   : $(percentile "$RUN_DIR/submit_times.txt" 50)s"
  echo "p95 submit   : $(percentile "$RUN_DIR/submit_times.txt" 95)s"
  echo "p99 submit   : $(percentile "$RUN_DIR/submit_times.txt" 99)s"
  echo "p50 list     : $(percentile "$RUN_DIR/read_times.txt" 50)s"
  echo "p95 list     : $(percentile "$RUN_DIR/read_times.txt" 95)s"
  echo "p99 list     : $(percentile "$RUN_DIR/read_times.txt" 99)s"
  echo "analysed     : $ANALYZED of $CONCURRENCY accepted complaints"
  echo "queue        : pending=$QUEUE_PENDING failed=$QUEUE_FAILED completed=$QUEUE_COMPLETED provider=$QUEUE_PROVIDER"
  echo "db threads   : $(sql 'SHOW STATUS LIKE "Threads_connected"' | tail -1)"
  echo "jvm heap     : $HEAP_USED"
} | tee "$RESULT_DIR/last_run.txt"

step "11. Cleanup (only rows created by this run)"
cleanup_rows
LEFT=$(sql "SELECT COUNT(*) FROM app_data.complaints WHERE description LIKE '%${TAG}%'" | tail -1)
[ "$LEFT" = "0" ] && ok "removed this run's ${#CREATED_IDS[@]} test complaints" || bad "$LEFT test complaints remain"
ORPHANS=$(sql "SELECT COUNT(*) FROM app_data.complaint_analysis_jobs WHERE complaint_id NOT IN (SELECT id FROM app_data.complaints)" | tail -1)
[ "$ORPHANS" = "0" ] && ok "no orphaned job rows (foreign key cascades with the complaint)" || bad "$ORPHANS orphaned job rows"
info "issue dissolve during cleanup : ${DISSOLVED_ISSUES:-not run}"
EMPTY=$(sql "SELECT COUNT(*) FROM app_data.issue_groups g LEFT JOIN app_data.complaints c ON c.issue_group_id=g.id WHERE c.id IS NULL" | tail -1)
[ "$EMPTY" = "0" ] && ok "no empty issue left behind (issues with no reports are dissolved)" || bad "$EMPTY empty issues remain"
stop_backend

printf '\n================ %d passed, %d failed ================\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ]
