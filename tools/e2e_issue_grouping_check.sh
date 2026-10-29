#!/usr/bin/env bash
# =============================================================================
# Live end-to-end verification of duplicate complaint grouping.
# =============================================================================
# Exercises the running backend against a real MariaDB/MySQL and asserts the
# acceptance criteria of the shared-issue feature:
#
#   1. one report -> one issue, count 1
#   2. an identical report joins the same issue, count 2
#   3. three matching reports -> ONE admin issue row, count 3
#   4. two different incidents in the SAME category stay separate issues
#   5. a citizen sees their own complaint and the exact group report count
#   6. a citizen cannot read another citizen's complaint or private data
#   7. one shared status update is visible to every linked citizen
#   8. an internal admin note never reaches a citizen
#   9. concurrent identical reports create ONE group with the right count
#  10. priority is recalculated as reports are added, is monotonic and bounded
#  11. merge/split keep counts, membership and status consistent
#
# The script removes ONLY its own previous rows (every description it writes
# carries the marker below), so it never touches real data and can be re-run.
#
# Prereqs: backend on $API_BASE_URL (default http://localhost:8080/api) and the
# MySQL client (set MYSQL_CLI on WAMP: e.g. /c/wamp64/bin/mysql/mysql8.4.3/bin/mysql.exe).
set -uo pipefail

API="${API_BASE_URL:-http://localhost:8080/api}"
MYSQL_CLI="${MYSQL_CLI:-mysql}"
DB="${DB_NAME:-app_data}"
MARKER="PCGROUPINGE2E"

if command -v "$MYSQL_CLI" >/dev/null 2>&1; then :;
elif [[ -x "$MYSQL_CLI" ]]; then :;
else
  echo "ERROR: MySQL client not found. Set MYSQL_CLI to your mysql.exe path." >&2
  exit 1
fi

PASS=0; FAIL=0
ok()   { PASS=$((PASS+1)); printf '  PASS  %s\n' "$1"; }
bad()  { FAIL=$((FAIL+1)); printf '  FAIL  %s\n' "$1"; }
check(){ if [[ "$2" == "$3" ]]; then ok "$1 ($2)"; else bad "$1 (expected '$3', got '$2')"; fi; }

jq() { python -c "import sys,json;d=json.load(sys.stdin);print($1)"; }
# One scalar from the application database, no headers, tab-separated.
sql() { "$MYSQL_CLI" -u root -N -B "$DB" -e "$1"; }

login() {
  curl -fsS -X POST "$API/auth/login" -H 'Content-Type: application/json' \
    -d "{\"identity\":\"$1\",\"password\":\"$2\"}" | jq "d['token']"
}
submit() { # token description location
  curl -fsS -X POST "$API/complaints" -H "Authorization: Bearer $1" \
    -H 'Content-Type: application/json' \
    -d "$(python -c "import json,sys;print(json.dumps({'description':sys.argv[1],'location':sys.argv[2]}))" "$2" "$3")"
}
group_of() { curl -fsS "$API/complaints/$1" -H "Authorization: Bearer $2" | jq "d['complaints'][0]['issueGroupId']"; }
issue_status_of() { curl -fsS "$API/complaints/$1" -H "Authorization: Bearer $2" | jq "d['complaints'][0]['issueStatus']"; }
db_group_count() { sql "SELECT COUNT(*) FROM $DB.complaints WHERE issue_group_id='$1';"; }
db_issue_rows() { sql "SELECT COUNT(*) FROM $DB.issue_groups WHERE id='$1';"; }
db_score() { sql "SELECT COALESCE(priority_score,-1) FROM $DB.issue_groups WHERE id='$1';"; }

STAMP="$MARKER-$(date +%s)-$RANDOM"

echo "=== Cleaning up previous e2e rows (marker $MARKER) ==="
# Both this run's marker and the older "e2e-<digits>" suffix used by earlier
# versions of this script, so old rows cannot be matched by the new run's text.
sql "DELETE FROM $DB.complaints WHERE description LIKE '%$MARKER%' OR description REGEXP 'e2e-[0-9]+$';"
# An issue with no reports left is not an issue (the service dissolves them too).
sql "DELETE FROM $DB.issue_groups WHERE id NOT IN (SELECT DISTINCT issue_group_id FROM $DB.complaints WHERE issue_group_id IS NOT NULL);" > /dev/null
echo "  remaining complaints: $(sql "SELECT COUNT(*) FROM $DB.complaints;")"

echo; echo "=== Acquiring tokens ==="
CIT_A=$(login arjun.mehta@example.com  Citizen@123)
CIT_B=$(login priya.nair@example.com   Citizen@123)
CIT_C=$(login rohan.deshpande@example.com Citizen@123)
ADM=$(login s.verma@portal.example.com Admin@123)
OFF=$(login k.sharma@roaddept.example.com Officer@123)
[[ -n "$CIT_A" && -n "$ADM" && -n "$OFF" ]] || { echo "ERROR: login failed"; exit 1; }
echo "tokens ok (citizenA=${#CIT_A} citizenB=${#CIT_B} citizenC=${#CIT_C} admin=${#ADM} officer=${#OFF})"

LEAK="There is a leaking water pipeline next to the school gate and the footpath is flooded $STAMP"
LOC="E2E Pipeline Lane, Ward 9"

echo; echo "===== 1. One report -> one issue, count 1 ====="
RA=$(submit "$CIT_A" "$LEAK" "$LOC")
CA=$(echo "$RA" | jq "d['complaints'][0]['id']")
GA=$(echo "$RA" | jq "d['complaints'][0]['issueGroupId']")
CNTA=$(echo "$RA" | jq "d['complaints'][0]['reportCount']")
echo "citizen A complaint=$CA issue=$GA count=$CNTA"
check "A: new report opens an issue" "$(db_issue_rows "$GA")" "1"
check "A: report count is 1" "$CNTA" "1"
check "A: DB count matches" "$(db_group_count "$GA")" "1"

echo; echo "===== 2. Identical report joins the SAME issue, count 2 ====="
RB=$(submit "$CIT_B" "$LEAK" "$LOC")
CB=$(echo "$RB" | jq "d['complaints'][0]['id']")
GB=$(echo "$RB" | jq "d['complaints'][0]['issueGroupId']")
CNTB=$(echo "$RB" | jq "d['complaints'][0]['reportCount']")
echo "citizen B complaint=$CB issue=$GB count=$CNTB"
check "B: distinct complaint id" "$([[ "$CB" != "$CA" ]] && echo yes)" "yes"
check "B: same issue as A" "$GB" "$GA"
check "B: report count is 2" "$CNTB" "2"
check "B: DB has 2 reports" "$(db_group_count "$GA")" "2"

echo; echo "===== 3. A third, differently-worded matching report -> count 3 ====="
LEAK_C="The water pipeline near the school gate is leaking and the footpath is flooded $STAMP"
RC=$(submit "$CIT_C" "$LEAK_C" "$LOC")
CC=$(echo "$RC" | jq "d['complaints'][0]['id']")
echo "citizen C complaint=$CC (awaiting analysis for the paraphrase match)"
DEADLINE=$((SECONDS+45))
while [[ $SECONDS -lt $DEADLINE ]]; do
  [[ "$(db_group_count "$GA")" -ge 3 ]] && break
  sleep 3
done
check "C: paraphrase joined the issue (count 3)" "$(db_group_count "$GA")" "3"
check "C: citizen C's complaint resolves to the shared issue" "$(group_of "$CC" "$CIT_C")" "$GA"

echo; echo "===== 4. Admin sees ONE issue row with the report count ====="
ISSUES=$(curl -fsS "$API/issues?limit=200" -H "Authorization: Bearer $ADM")
ROW=$(echo "$ISSUES" | python -c "
import sys,json
rows=[r for r in json.load(sys.stdin)['issues'] if r['id']=='$GA']
print(json.dumps(rows[0]) if rows else 'NONE')
")
echo "admin issue row: $ROW"
check "admin: exactly one row for the issue" \
  "$(echo "$ISSUES" | python -c "import sys,json;print(sum(1 for r in json.load(sys.stdin)['issues'] if r['id']=='$GA'))")" "1"
check "admin: row reportCount==3" "$(echo "$ROW" | jq "d['reportCount']")" "3"
check "admin: row reporterCount==3" "$(echo "$ROW" | jq "d['reporterCount']")" "3"

echo; echo "===== 5. A different incident in the SAME category stays separate ====="
OTHER="Streetlight pole has fallen on the road near the market and blocks traffic $STAMP"
RD=$(submit "$CIT_A" "$OTHER" "$LOC")
GD=$(echo "$RD" | jq "d['complaints'][0]['issueGroupId']")
check "different incident -> its own issue" "$([[ "$GD" != "$GA" ]] && echo yes)" "yes"

echo; echo "===== 6. Privacy: citizen B cannot read citizen A's complaint ====="
CODE=$(curl -s -o /tmp/pc_leak.json -w '%{http_code}' "$API/complaints/$CA" -H "Authorization: Bearer $CIT_B")
echo "GET /complaints/$CA as citizen B -> HTTP $CODE"
check "cross-citizen read is refused" "$([[ "$CODE" == "401" || "$CODE" == "403" || "$CODE" == "404" ]] && echo refused)" "refused"
LEAK_JSON=$(cat /tmp/pc_leak.json)
check "response leaks neither A's text nor A's name" \
  "$([[ "$LEAK_JSON" != *"$LEAK"* && "$LEAK_JSON" != *"arjun.mehta"* && "$LEAK_JSON" != *"9820011234"* ]] && echo clean)" "clean"
OWN_B=$(curl -fsS "$API/complaints/$CB" -H "Authorization: Bearer $CIT_B")
check "B's own payload names no other citizen" \
  "$([[ "$OWN_B" != *"arjun.mehta"* && "$OWN_B" != *"9820011234"* && "$OWN_B" != *"rohan.deshpande"* ]] && echo clean)" "clean"
check "B: citizen view carries the shared count" "$(echo "$OWN_B" | jq "d['complaints'][0]['reportCount']")" "3"

echo; echo "===== 7. One shared status + remark reaches every linked citizen ====="
curl -fsS -X PATCH "$API/issues/$GA" -H "Authorization: Bearer $ADM" -H 'Content-Type: application/json' \
  -d '{"status":"IN_PROGRESS","remark":"E2E: crew dispatched to the leaking joint.","internalNote":"E2E internal-only note DEBUG-XYZ"}' > /dev/null
check "citizen A sees the shared status" "$(issue_status_of "$CA" "$CIT_A")" "IN_PROGRESS"
check "citizen B sees the shared status" "$(issue_status_of "$CB" "$CIT_B")" "IN_PROGRESS"
check "citizen C sees the shared status" "$(issue_status_of "$CC" "$CIT_C")" "IN_PROGRESS"
# A report still waiting for its analysis keeps PENDING_ANALYSIS by design; every
# other member must have followed the shared status.
check "DB: no member lags the shared status" \
  "$(sql "SELECT COUNT(*) FROM $DB.complaints WHERE issue_group_id='$GA' AND status NOT IN ('IN_PROGRESS','PENDING_ANALYSIS');")" "0"
A_VIEW=$(curl -fsS "$API/complaints/$CA" -H "Authorization: Bearer $CIT_A")
check "citizen A sees the citizen-visible remark" "$([[ "$A_VIEW" == *"crew dispatched"* ]] && echo seen)" "seen"
check "citizen A does NOT see the internal note" "$([[ "$A_VIEW" != *"DEBUG-XYZ"* ]] && echo hidden)" "hidden"

echo; echo "===== 8. Concurrent identical reports -> ONE group, correct count ====="
BURST=8
CONC_DESC="Concurrent duplicate report for the burst test $STAMP"
CONC_LOC="E2E Burst Road, Ward 9"
for i in $(seq 1 $BURST); do
  submit "$CIT_A" "$CONC_DESC" "$CONC_LOC" > "/tmp/pc_conc_$i.json" &
done
wait
CONC_IDS=$(for i in $(seq 1 $BURST); do jq "d['complaints'][0]['id']" < "/tmp/pc_conc_$i.json"; done)
echo "concurrent complaint ids: $(echo $CONC_IDS | tr '\n' ' ')  (and their HTTP errors above, if any)"
CONC_GROUPS=$(echo "$CONC_IDS" | while read -r id; do sql "SELECT issue_group_id FROM $DB.complaints WHERE id='$id';"; done | sort -u)
check "burst: exactly one group" "$(echo "$CONC_GROUPS" | grep -c .)" "1"
CG=$(echo "$CONC_GROUPS" | head -1)
check "burst: count equals the $BURST submissions" "$(db_group_count "$CG")" "$BURST"
check "burst: DB has exactly one group row" "$(db_issue_rows "$CG")" "1"

echo; echo "===== 9. Priority is recalculated as reports arrive, monotonic and bounded ====="
PRIO_TXT="A burst water main has flooded the vegetable market lane $STAMP"
PRIO_LOC="E2E Priority Lane"
GP=$(echo "$(submit "$CIT_A" "$PRIO_TXT" "$PRIO_LOC")" | jq "d['complaints'][0]['issueGroupId']")
DEADLINE=$((SECONDS+45))
while [[ $SECONDS -lt $DEADLINE ]]; do
  S1=$(db_score "$GP"); [[ -n "$S1" && "$S1" -gt 0 ]] && break; sleep 3
done
S1=$(db_score "$GP"); C1=$(db_group_count "$GP")
echo "after 1 report : issue $GP count=$C1 score=$S1"
submit "$CIT_B" "$PRIO_TXT" "$PRIO_LOC" > /dev/null
submit "$CIT_C" "$PRIO_TXT" "$PRIO_LOC" > /dev/null
DEADLINE=$((SECONDS+45))
while [[ $SECONDS -lt $DEADLINE ]]; do
  C2=$(db_group_count "$GP"); [[ "$C2" -eq 3 ]] && break; sleep 2
done
sleep 2
S2=$(db_score "$GP"); C2=$(db_group_count "$GP")
echo "after 3 reports: issue $GP count=$C2 score=$S2"
check "priority test: starts as one report" "$C1" "1"
check "priority test: three reports on one issue" "$C2" "3"
check "adding reports does not lower priority" "$([[ "$S2" -ge "$S1" ]] && echo monotonic)" "monotonic"
check "adding reports raises priority" "$([[ "$S2" -gt "$S1" ]] && echo higher)" "higher"
check "score stays within the documented 0..100 range" "$([[ "$S2" -ge 0 && "$S2" -le 100 ]] && echo bounded)" "bounded"

echo; echo "===== 10. Merge keeps counts + membership consistent ====="
# The pair is deliberately two DIFFERENT incidents (a water leak and a fallen
# streetlight pole, in their own locations) so the analysis never links them by
# itself and the merge is the only thing that can join them. Two similar texts
# would race the worker: if it auto-linked them first, the source issue would
# dissolve and the merge request would be rejected with 400 while the count
# checks still passed - a silent false pass. The API status is asserted below,
# so a rejected merge can never be mistaken for a successful one.
ME="A broken valve beside the E2E merge kerb is spraying water across the service lane $STAMP"
MF="A streetlight pole is lying across the E2E merge carriageway after a collision $STAMP"
MLOC="E2E Merge Junction, Ward 11"
RE=$(submit "$CIT_B" "$ME" "$MLOC"); CE=$(echo "$RE" | jq "d['complaints'][0]['id']")
RF=$(submit "$CIT_C" "$MF" "$MLOC"); CF=$(echo "$RF" | jq "d['complaints'][0]['id']")
# Let the worker finish first, so the merge acts on each report's FINAL issue
# instead of racing a relink that could move a report between the request and
# the audit check.
DEADLINE=$((SECONDS+45))
while [[ $SECONDS -lt $DEADLINE ]]; do
  SE=$(sql "SELECT status FROM $DB.complaints WHERE id='$CE';")
  SF=$(sql "SELECT status FROM $DB.complaints WHERE id='$CF';")
  [[ "$SE" != "PENDING_ANALYSIS" && "$SF" != "PENDING_ANALYSIS" ]] && break
  sleep 2
done
GE=$(sql "SELECT issue_group_id FROM $DB.complaints WHERE id='$CE';")
GF=$(sql "SELECT issue_group_id FROM $DB.complaints WHERE id='$CF';")
check "merge: the two incidents start on separate issues" "$([[ -n "$GE" && -n "$GF" && "$GE" != "$GF" ]] && echo separate)" "separate"
MCODE=$(curl -s -o /tmp/pc_merge.json -w '%{http_code}' -X POST "$API/issues/merge" \
  -H "Authorization: Bearer $ADM" -H 'Content-Type: application/json' \
  -d "{\"sourceIssueId\":\"$GF\",\"targetIssueId\":\"$GE\",\"reason\":\"E2E merge: the same crew handles both reports.\"}")
echo "POST /issues/merge -> HTTP $MCODE"
check "merge: the API accepted the merge" "$MCODE" "200"
check "merge: target keeps both reports" "$(db_group_count "$GE")" "2"
check "merge: source issue is gone" "$(db_issue_rows "$GF")" "0"
check "merge: no report is orphaned" "$(sql "SELECT COUNT(*) FROM $DB.complaints WHERE id IN ('$CE','$CF') AND issue_group_id='$GE';")" "2"
check "merge: audit event recorded" "$(sql "SELECT COUNT(*) FROM $DB.issue_group_events WHERE group_id='$GE' AND event_type='MERGED';")" "1"

echo; echo "===== 11. Split restores two valid issues ====="
SCODE=$(curl -s -o /tmp/pc_split.json -w '%{http_code}' -X POST "$API/issues/$GE/split" \
  -H "Authorization: Bearer $ADM" -H 'Content-Type: application/json' \
  -d "{\"complaintIds\":[\"$CF\"],\"reason\":\"E2E split: these are in fact two separate incidents.\"}")
echo "POST /issues/$GE/split -> HTTP $SCODE"
check "split: the API accepted the split" "$SCODE" "200"
NEW_G=$(sql "SELECT issue_group_id FROM $DB.complaints WHERE id='$CF';")
check "split: the separated report gets its OWN issue" "$([[ -n "$NEW_G" && "$NEW_G" != "$GE" ]] && echo new)" "new"
check "split: original issue keeps one report" "$(db_group_count "$GE")" "1"
check "split: new issue holds one report" "$(db_group_count "$NEW_G")" "1"
check "split: original issue audited" "$(sql "SELECT COUNT(*) FROM $DB.issue_group_events WHERE group_id='$GE' AND event_type='SPLIT';")" "1"
check "split: new issue audited" "$(sql "SELECT COUNT(*) FROM $DB.issue_group_events WHERE group_id='$NEW_G' AND event_type='SPLIT';")" "1"

echo; echo "===== 12. Officer sees one entry per issue, scoped to their department ====="
curl -fsS -X PATCH "$API/issues/$GA" -H "Authorization: Bearer $ADM" -H 'Content-Type: application/json' \
  -d '{"department":"ROAD_DEPARTMENT"}' > /dev/null
OFF_ISSUES=$(curl -fsS "$API/issues?limit=200" -H "Authorization: Bearer $OFF")
check "officer: one row for the shared issue" \
  "$(echo "$OFF_ISSUES" | python -c "import sys,json;print(sum(1 for r in json.load(sys.stdin)['issues'] if r['id']=='$GA'))")" "1"
check "officer: the row shows the report count" \
  "$(echo "$OFF_ISSUES" | python -c "import sys,json;print([r['reportCount'] for r in json.load(sys.stdin)['issues'] if r['id']=='$GA'][0])")" "3"
check "officer: cannot see another department's issue" \
  "$(echo "$OFF_ISSUES" | python -c "import sys,json;print(sum(1 for r in json.load(sys.stdin)['issues'] if r['department'] and r['department']!='ROAD_DEPARTMENT'))")" "0"

echo; echo "=================================================================="
echo "RESULT: $PASS passed, $FAIL failed"
echo "=================================================================="
[[ "$FAIL" -eq 0 ]] || exit 1
