#!/usr/bin/env bash
# Step-by-step API verification of the Citizen -> Admin -> Officer -> Citizen chain.
set -euo pipefail
API="${API_BASE_URL:-http://localhost:8080/api}"
# On WAMP, set MYSQL_CLI to the full client path when mysql.exe is not on PATH,
# e.g. /c/wamp64/bin/mysql/mysql8.4.3/bin/mysql.exe.
MYSQL_CLI="${MYSQL_CLI:-mysql}"
if [[ "$MYSQL_CLI" == */* ]]; then
  if [[ ! -x "$MYSQL_CLI" ]]; then
    echo "ERROR: MySQL client not executable: $MYSQL_CLI" >&2
    echo "Set MYSQL_CLI to the mysql.exe shipped with your active WAMP installation." >&2
    exit 1
  fi
elif ! command -v "$MYSQL_CLI" >/dev/null 2>&1; then
  echo "ERROR: mysql client not found. Set MYSQL_CLI to your WAMP mysql.exe path." >&2
  exit 1
fi

DESC="TEST COMPLAINT - WATER PIPE LEAK - INTEGRATION TEST 001"

jq() { python -c "import sys,json;d=json.load(sys.stdin);print($1)"; }
login() {
  curl -fsS -X POST "$API/auth/login" -H 'Content-Type: application/json' \
    -d "{\"identity\":\"$1\",\"password\":\"$2\"}" | jq "d['token']"
}

CIT=$(login arjun.mehta@example.com Citizen@123)
ADM=$(login s.verma@portal.example.com Admin@123)
OFF=$(login r.menon@waterdept.example.com Officer@123)
OFFICER_ID=$("$MYSQL_CLI" -u root -N -B -e "SELECT id FROM staff_portal.staff_users WHERE email='r.menon@waterdept.example.com' AND role='OFFICER' AND status='ACTIVE' LIMIT 1;")
if [[ -z "$OFFICER_ID" ]]; then echo "ERROR: demo water officer not found in staff_portal.staff_users" >&2; exit 1; fi
echo "tokens: citizen=${#CIT} admin=${#ADM} officer=${#OFF}; officer_id=$OFFICER_ID"

echo; echo "===== STEP 1: citizen submits ====="
SUB=$(curl -fsS -X POST "$API/complaints" -H "Authorization: Bearer $CIT" -H 'Content-Type: application/json' \
  -d "{\"description\":\"$DESC The pipe has been leaking for two days and the footpath is eroding.\",\"location\":\"Integration Test Lane, Ward 4\"}")
echo "$SUB" | python -m json.tool
CID=$(echo "$SUB" | jq "d['complaints'][0]['id']")
echo "NEW COMPLAINT ID = $CID"
echo "$CID" > /tmp/cid.txt

echo; echo "===== STEP 2: database persistence ====="
"$MYSQL_CLI" -u root -e "SELECT id,user_id,status,department,priority_level,priority_score,assigned_officer_id,assigned_officer_name,LEFT(description,80) AS description FROM app_data.complaints WHERE id='$CID'\\G"

echo; echo "===== STEP 3: admin sees the same record ====="
curl -fsS "$API/complaints?search=$CID" -H "Authorization: Bearer $ADM" | python -m json.tool
ADMIN_DESC=$(curl -fsS "$API/complaints/$CID" -H "Authorization: Bearer $ADM" | jq "d['complaints'][0]['description']")
echo "admin description == citizen description ? $([ "$ADMIN_DESC" = "$DESC The pipe has been leaking for two days and the footpath is eroding." ] && echo YES || echo NO)"

echo; echo "===== STEP 4: admin assigns department + officer ====="
ASSIGN_JSON=$(printf '{"department":"WATER_DEPARTMENT","assignedOfficerId":%s}' "$OFFICER_ID")
curl -fsS -X PATCH "$API/complaints/$CID" -H "Authorization: Bearer $ADM" -H 'Content-Type: application/json' -d "$ASSIGN_JSON" | python -m json.tool
echo "--- DB after assignment ---"
"$MYSQL_CLI" -u root -e "SELECT id,status,department,assigned_officer_id,assigned_officer_name,assigned_at FROM app_data.complaints WHERE id='$CID'\\G"

echo; echo "===== STEP 5: officer sees the complaint ====="
curl -fsS "$API/complaints" -H "Authorization: Bearer $OFF" | python -c "
import sys,json
rows=json.load(sys.stdin)['complaints']
print('officer sees',len(rows),'rows')
for r in rows:
    if r['id']=='$CID': print('FOUND $CID:',r['status'],r['department'],'assignedTo=',r['assignedOfficerName'])
"
curl -fsS "$API/complaints/$CID" -H "Authorization: Bearer $OFF" | python -m json.tool

echo; echo "===== STEP 6: officer sets IN_PROGRESS + remark ====="
curl -fsS -X PATCH "$API/complaints/$CID" -H "Authorization: Bearer $OFF" -H 'Content-Type: application/json' \
  -d '{"status":"IN_PROGRESS","remark":"Integration test: crew dispatched, excavation started at the leaking joint."}' | python -m json.tool
echo "--- DB after officer update ---"
"$MYSQL_CLI" -u root -e "SELECT id,status,updated_at FROM app_data.complaints WHERE id='$CID'; SELECT complaint_id,author_name,LEFT(body,60),created_at FROM app_data.complaint_remarks WHERE complaint_id='$CID';"

echo; echo "===== STEP 7: citizen sees IN_PROGRESS ====="
curl -fsS "$API/complaints/$CID" -H "Authorization: Bearer $CIT" | python -c "
import sys,json
c=json.load(sys.stdin)['complaints'][0]
print('citizen view -> status:',c['status'],'| remarks:',len(c['remarks'] or []),'| assigned:',c['assignedOfficerName'])
for r in c['remarks'] or []: print('   remark by',r['by'],':',r['text'][:60])
"

echo; echo "===== STEP 8: officer resolves ====="
curl -fsS -X PATCH "$API/complaints/$CID" -H "Authorization: Bearer $OFF" -H 'Content-Type: application/json' \
  -d '{"status":"RESOLVED","resolution":"Integration test: leaking joint replaced and footpath re-concreted."}' | python -m json.tool
echo "--- DB after resolution ---"
"$MYSQL_CLI" -u root -e "SELECT id,status,resolution_by,resolution_at,LEFT(resolution_text,60) FROM app_data.complaints WHERE id='$CID'\\G"
echo "--- citizen final view ---"
curl -fsS "$API/complaints/$CID" -H "Authorization: Bearer $CIT" | python -c "
import sys,json
c=json.load(sys.stdin)['complaints'][0]
print('citizen final -> status:',c['status'],'| resolution:',(c['resolution'] or {}).get('text'))
"
