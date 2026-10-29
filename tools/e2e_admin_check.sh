#!/usr/bin/env bash
# ============================================================================
# e2e_admin_check.sh — live end-to-end check of the integrated workflow.
#
# Exercises the real backend against the real MySQL/MariaDB database:
#
#   admin management  : department + staff CRUD, role guards, deactivation guards
#   complaint workflow: citizen submits -> admin routes/assigns -> officer works
#                       -> citizen tracks, with notifications at every hop
#   password recovery : token issue -> reset -> old password rejected
#
# Every step writes to the database and is verified through the REST API; the
# rows this script creates are removed again at the end (it only ever deletes
# what it created).
#
# Usage (Git Bash / WSL, backend running on :8080):
#   bash tools/e2e_admin_check.sh
#   API=http://localhost:8080/api bash tools/e2e_admin_check.sh
#   MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root" bash tools/e2e_admin_check.sh
# ============================================================================
set -u

API="${API:-http://localhost:8080/api}"
MYSQL_CLI="${MYSQL_CLI:-}"
SUFFIX="$$"
DEPT_CODE="E2E_TEST_DEPARTMENT"
OFFICER_EMAIL="e2e.officer.${SUFFIX}@e2etest.example.com"
OFFICER_EMAIL_2="e2e.officer2.${SUFFIX}@e2etest.example.com"
OFFICER_PASSWORD="Officer@123"
OFFICER_NEW_PASSWORD="Officer@456"
COMPLAINT_ID=""
OFFICER_ID=""
OFFICER_ID_2=""

PASS=0
FAIL=0

ok()   { PASS=$((PASS+1)); printf '  PASS  %s\n' "$1"; }
bad()  { FAIL=$((FAIL+1)); printf '  FAIL  %s\n' "$1"; }
step() { printf '\n== %s ==\n' "$1"; }

# json <json> <python-expression-on-`d`>. A None/missing value prints as an
# empty string so shell comparisons see "absent" rather than the text "None".
json() { printf '%s' "$1" | python -c 'import json,sys
try:
    d = json.load(sys.stdin)
except Exception:
    print(""); sys.exit(0)
v = eval(sys.argv[1])
print("" if v is None else v)' "$2" 2>/dev/null; }

# http <method> <path> <token> [body] -> writes body to $BODY, code to $CODE
http() {
  local method="$1" path="$2" token="${3:-}" body="${4:-}"
  local args=(-s -o /tmp/e2e_body.json -w '%{http_code}' -X "$method" "${API}${path}")
  [ -n "$token" ] && args+=(-H "Authorization: Bearer ${token}")
  [ -n "$body" ] && args+=(-H 'Content-Type: application/json' -d "$body")
  CODE=$(curl "${args[@]}")
  BODY=$(cat /tmp/e2e_body.json 2>/dev/null || echo '{}')
}

login() {
  http POST /auth/login '' "{\"identity\":\"$1\",\"password\":\"$2\"}"
  json "$BODY" 'd.get("token","")'
}

# The submission call stores the report immediately at PENDING_ANALYSIS and the
# classification happens on the asynchronous worker, and a report whose
# analysis is still queued deliberately keeps that token in its own `status`
# field (only the shared `issueStatus` moves on without it - see
# IssueGroupingService.propagateStatus and the ComplaintDto contract). A staff
# action therefore cannot be asserted until the analysis has landed, so wait for
# the worker instead of racing it. The wait is bounded and a timeout is reported
# as a failure: a pipeline that never finishes is a real defect, not a flake.
wait_for_analysis() { # <complaint-id> <token>
  local id="$1" token="$2" i status
  for i in $(seq 1 60); do
    http GET "/complaints/$id" "$token"
    status=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
    [ -n "$status" ] && [ "$status" != "PENDING_ANALYSIS" ] && return 0
    sleep 1
  done
  return 1
}

step "1. Sign in as the three seeded demo accounts"
ADMIN_TOKEN=$(login "s.verma@portal.example.com" "Admin@123")
CITIZEN_TOKEN=$(login "arjun.mehta@example.com" "Citizen@123")
OFFICER_TOKEN=$(login "r.menon@waterdept.example.com" "Officer@123")
[ -n "$ADMIN_TOKEN" ]   && ok "admin signed in"   || bad "admin sign-in failed"
[ -n "$CITIZEN_TOKEN" ] && ok "citizen signed in" || bad "citizen sign-in failed"
[ -n "$OFFICER_TOKEN" ] && ok "officer signed in" || bad "officer sign-in failed"

step "2. Authorization boundaries on /api/admin"
http GET /admin/departments "$CITIZEN_TOKEN"
[ "$CODE" = "401" ] && ok "citizen denied (401)" || bad "citizen got $CODE, expected 401"
http GET /admin/departments "$OFFICER_TOKEN"
[ "$CODE" = "401" ] && ok "officer denied (401)" || bad "officer got $CODE, expected 401"
http GET /admin/departments ""
[ "$CODE" = "401" ] && ok "anonymous denied (401)" || bad "anonymous got $CODE, expected 401"
http GET /admin/departments "$ADMIN_TOKEN"
BEFORE_DEPTS=$(json "$BODY" 'len(d.get("departments",[]))')
[ "$CODE" = "200" ] && ok "admin listed departments ($BEFORE_DEPTS rows)" || bad "admin list got $CODE"

step "3. Department create / edit / deactivate"
http POST /admin/departments "$ADMIN_TOKEN" "{\"code\":\"$DEPT_CODE\",\"displayName\":\"E2E Test Department\",\"description\":\"Created by tools/e2e_admin_check.sh\"}"
[ "$CODE" = "201" ] && ok "department created (201)" || bad "create got $CODE: $(json "$BODY" 'd.get("message","")')"
http POST /admin/departments "$ADMIN_TOKEN" "{\"code\":\"$DEPT_CODE\",\"displayName\":\"E2E Duplicate\"}"
[ "$CODE" = "400" ] && ok "duplicate code rejected (400)" || bad "duplicate code got $CODE, expected 400"
http POST /admin/departments "$ADMIN_TOKEN" '{"code":"bad code!!","displayName":"Bad"}'
[ "$CODE" = "400" ] && ok "invalid code rejected (400)" || bad "invalid code got $CODE, expected 400"
http PATCH "/admin/departments/$DEPT_CODE" "$ADMIN_TOKEN" '{"displayName":"E2E Test Department (edited)"}'
[ "$CODE" = "200" ] && ok "department edited (200)" || bad "edit got $CODE"

step "4. Staff create / role guards / deactivation"
http POST /admin/staff "$ADMIN_TOKEN" "{\"fullName\":\"E2E Water Officer\",\"email\":\"$OFFICER_EMAIL\",\"password\":\"$OFFICER_PASSWORD\",\"role\":\"OFFICER\",\"department\":\"WATER_DEPARTMENT\",\"designation\":\"Field Officer\"}"
OFFICER_ID=$(json "$BODY" 'd.get("staff",{}).get("id","")')
[ "$CODE" = "201" ] && [ -n "$OFFICER_ID" ] && ok "officer created (id $OFFICER_ID)" || bad "officer create got $CODE"
http POST /admin/staff "$ADMIN_TOKEN" "{\"fullName\":\"Weak\",\"email\":\"weak.${SUFFIX}@e2etest.example.com\",\"password\":\"weakpass\",\"role\":\"OFFICER\",\"department\":\"WATER_DEPARTMENT\"}"
[ "$CODE" = "400" ] && ok "weak password rejected (400)" || bad "weak password got $CODE, expected 400"
http POST /admin/staff "$ADMIN_TOKEN" "{\"fullName\":\"No Dept\",\"email\":\"nodept.${SUFFIX}@e2etest.example.com\",\"password\":\"Officer@123\",\"role\":\"OFFICER\"}"
[ "$CODE" = "400" ] && ok "officer without department rejected (400)" || bad "missing department got $CODE"
http POST /admin/staff "$ADMIN_TOKEN" "{\"fullName\":\"Clash\",\"email\":\"arjun.mehta@example.com\",\"password\":\"Officer@123\",\"role\":\"OFFICER\",\"department\":\"WATER_DEPARTMENT\"}"
[ "$CODE" = "400" ] && ok "duplicate email rejected (400)" || bad "duplicate email got $CODE"
NEW_OFFICER_TOKEN=$(login "$OFFICER_EMAIL" "$OFFICER_PASSWORD")
[ -n "$NEW_OFFICER_TOKEN" ] && ok "new officer can sign in with the created password" || bad "new officer sign-in failed"
http PATCH "/admin/staff/1" "$ADMIN_TOKEN" '{"status":"INACTIVE"}'
[ "$CODE" = "400" ] && ok "last active admin cannot be deactivated (400)" || bad "last-admin guard got $CODE"
http PATCH "/admin/staff/$OFFICER_ID" "$ADMIN_TOKEN" '{"status":"INACTIVE"}'
[ "$CODE" = "200" ] && ok "officer deactivated (200)" || bad "deactivate got $CODE"
login "$OFFICER_EMAIL" "$OFFICER_PASSWORD" > /dev/null
# Bad/inactive credentials answer 400 ("Invalid credentials.") by design: the
# shared handler reserves 401 for a missing/invalid session on a protected call.
[ "$CODE" = "400" ] && ok "deactivated officer can no longer sign in (400)" || bad "deactivated sign-in got $CODE"
http PATCH "/admin/staff/$OFFICER_ID" "$ADMIN_TOKEN" '{"status":"ACTIVE","designation":"Senior Field Officer"}'
[ "$CODE" = "200" ] && ok "officer reactivated and edited (200)" || bad "reactivate got $CODE"

step "5. Citizen submits a complaint"
http POST /complaints "$CITIZEN_TOKEN" '{"description":"A water pipeline near the main market has been leaking for three days and the supply has become contaminated.","location":"Main Market, Ward 3"}'
COMPLAINT_ID=$(json "$BODY" 'd.get("complaints",[{}])[0].get("id","")')
[ "$CODE" = "201" ] && [ -n "$COMPLAINT_ID" ] && ok "complaint stored as $COMPLAINT_ID" || bad "submit got $CODE"

step "6. Admin sees it and routes + assigns it to the officer"
http GET "/complaints/$COMPLAINT_ID" "$ADMIN_TOKEN"
[ "$CODE" = "200" ] && ok "admin can read the complaint" || bad "admin read got $CODE"
http PATCH "/complaints/$COMPLAINT_ID" "$ADMIN_TOKEN" "{\"department\":\"WATER_DEPARTMENT\",\"assignedOfficerId\":$OFFICER_ID}"
ASSIGNED_STATUS=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
ASSIGNED_TO=$(json "$BODY" 'd.get("complaints",[{}])[0].get("assignedOfficerName","")')
[ "$CODE" = "200" ] && ok "assigned (status=$ASSIGNED_STATUS, officer=$ASSIGNED_TO)" || bad "assign got $CODE: $(json "$BODY" 'd.get("message","")')"

step "7. Officer sees only their department and can work the complaint"
http GET "/complaints/$COMPLAINT_ID" "$OFFICER_TOKEN"
[ "$CODE" = "200" ] && ok "water officer sees it" || bad "officer read got $CODE"
wait_for_analysis "$COMPLAINT_ID" "$ADMIN_TOKEN" \
  && ok "analysis finished before the officer step (status left PENDING_ANALYSIS)" \
  || bad "analysis did not finish within 60s - the queue is stuck at PENDING_ANALYSIS"
http PATCH "/complaints/$COMPLAINT_ID" "$OFFICER_TOKEN" '{"status":"IN_PROGRESS","remark":"Repair crew dispatched; pipeline section scheduled for replacement tomorrow."}'
WORKED_STATUS=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
[ "$CODE" = "200" ] && [ "$WORKED_STATUS" = "IN_PROGRESS" ] && ok "officer set IN_PROGRESS + remark" || bad "officer update got $CODE ($WORKED_STATUS)"
http PATCH "/complaints/$COMPLAINT_ID" "$OFFICER_TOKEN" '{"category":"ROAD"}'
[ "$CODE" = "401" ] && ok "officer cannot reclassify (401)" || bad "officer reclassify got $CODE, expected 401"
http GET "/complaints/$COMPLAINT_ID" "$ADMIN_TOKEN" > /dev/null
ROAD_TOKEN=$(login "k.sharma@roaddept.example.com" "Officer@123")
http GET "/complaints/$COMPLAINT_ID" "$ROAD_TOKEN"
[ "$CODE" = "401" ] && ok "road officer blocked from a water complaint (401)" || bad "cross-department read got $CODE, expected 401"

step "8. Citizen tracks the same persisted record"
http GET "/complaints/$COMPLAINT_ID" "$CITIZEN_TOKEN"
CITIZEN_STATUS=$(json "$BODY" 'd.get("complaints",[{}])[0].get("status","")')
[ "$CITIZEN_STATUS" = "IN_PROGRESS" ] && ok "citizen sees IN_PROGRESS" || bad "citizen saw '$CITIZEN_STATUS'"

step "9. Notifications reach the right roles"
http GET /notifications "$CITIZEN_TOKEN"
CITIZEN_NOTIF=$(json "$BODY" "len([n for n in d.get('notifications',[]) if '$COMPLAINT_ID' in n.get('body','')])")
[ "${CITIZEN_NOTIF:-0}" -gt 0 ] 2>/dev/null && ok "citizen has $CITIZEN_NOTIF notification(s) for the complaint" || bad "citizen notifications missing"
http GET /notifications "$OFFICER_TOKEN"
OFFICER_NOTIF=$(json "$BODY" 'len(d.get("notifications",[]))')
[ "$OFFICER_NOTIF" -gt 0 ] 2>/dev/null && ok "officer feed has $OFFICER_NOTIF item(s)" || bad "officer feed empty"
http GET /notifications "$ADMIN_TOKEN"
ADMIN_NOTIF=$(json "$BODY" 'len(d.get("notifications",[]))')
[ "$ADMIN_NOTIF" -gt 0 ] 2>/dev/null && ok "admin feed has $ADMIN_NOTIF item(s)" || bad "admin feed empty"
http POST /notifications/read "$OFFICER_TOKEN" '{"ids":"__ALL__","read":true}'
UNREAD_AFTER=$(json "$BODY" "len([n for n in d.get('notifications',[]) if n.get('unread')])")
[ "${UNREAD_AFTER:-x}" = "0" ] && ok "officer marked all read, unread=0" || bad "unread after mark-all = $UNREAD_AFTER"

step "10. Officer notification scoping"
http POST /admin/staff "$ADMIN_TOKEN" "{\"fullName\":\"E2E Water Officer 2\",\"email\":\"$OFFICER_EMAIL_2\",\"password\":\"$OFFICER_PASSWORD\",\"role\":\"OFFICER\",\"department\":\"ROAD_DEPARTMENT\"}"
OFFICER_ID_2=$(json "$BODY" 'd.get("staff",{}).get("id","")')
ROAD2_TOKEN=$(login "$OFFICER_EMAIL_2" "$OFFICER_PASSWORD")
http GET /notifications "$ROAD2_TOKEN"
ROAD_NOTIF_FOR_WATER=$(json "$BODY" "len([n for n in d.get('notifications',[]) if '$COMPLAINT_ID' in n.get('body','')])")
[ "${ROAD_NOTIF_FOR_WATER:-0}" = "0" ] && ok "road officer sees no water-department alerts" || bad "road officer leaked $ROAD_NOTIF_FOR_WATER water alert(s)"

step "11. Password recovery (shipped token flow)"
# The response must never carry a credential: the one-time token travels by
# email, and this deployment (no SMTP) leaves the local token flow in place
# without exposing it. A credential in the answer is the defect, not a feature —
# the token's own end-to-end flow is exercised below against an instance that
# explicitly opts into local exposure (API_DEV).
http POST /auth/password/forgot '' '{"identity":"nobody.at.all@e2etest.example.com"}'
UNKNOWN_BODY="$BODY"
UNKNOWN_TOKEN=$(json "$BODY" 'd.get("resetToken","")')
[ "$CODE" = "200" ] && [ -z "$UNKNOWN_TOKEN" ] \
  && ok "unknown identity: generic 200, no credential returned" \
  || bad "unknown identity response (code=$CODE, token=${UNKNOWN_TOKEN:0:6})"
UNKNOWN_OK=$(json "$BODY" 'd.get("success")')
[ "$UNKNOWN_OK" = "True" ] && ok "unknown identity is answered as a success (no enumeration)" \
  || bad "unknown identity leaked success=$UNKNOWN_OK"
http POST /auth/password/reset '' '{"token":"forged-recovery-token","newPassword":"Forged@1234"}'
[ "$CODE" = "400" ] && ok "a forged token cannot change a password (400)" || bad "forged token got $CODE"
WHICH=$(json "$BODY" 'd.get("message","")')
case "$WHICH" in *"invalid or expired"*) ok "refusal uses the shared non-enumerating message" ;;
  *) bad "refusal message was '$WHICH'" ;; esac

if [ -n "${API_DEV:-}" ]; then
  # An instance started with APP_EXPOSE_RESET_TOKEN=true is the documented local
  # flow; only there can the token itself be exercised end to end.
  RECOVERY_EMAIL="e2e.recovery.${SUFFIX}@e2etest.example.com"
  RECOVERY_MOBILE="9876$(printf '%06d' $((SUFFIX % 1000000)))"
  API_PREV="$API"; API="$API_DEV"
  http POST /auth/register '' "{\"fullName\":\"E2E Recovery\",\"email\":\"$RECOVERY_EMAIL\",\"mobile\":\"$RECOVERY_MOBILE\",\"password\":\"Recovery@123\"}"
  [ "$CODE" = "201" ] && ok "throwaway account for the recovery flow" || bad "recovery account got $CODE"
  http POST /auth/password/forgot '' "{\"identity\":\"$RECOVERY_EMAIL\"}"
  RESET_TOKEN=$(json "$BODY" 'd.get("resetToken","")')
  [ -n "$RESET_TOKEN" ] && ok "local opt-in instance issues the one-time token" || bad "local opt-in returned no token"
  http POST /auth/password/reset '' "{\"token\":\"$RESET_TOKEN\",\"newPassword\":\"Recovered@456\"}"
  [ "$CODE" = "204" ] && ok "password reset accepted (204)" || bad "reset got $CODE"
  [ -z "$(login "$RECOVERY_EMAIL" "Recovery@123")" ] && ok "old password no longer works" || bad "old password still works"
  [ -n "$(login "$RECOVERY_EMAIL" "Recovered@456")" ] && ok "new password works" || bad "new password rejected"
  http POST /auth/password/reset '' "{\"token\":\"$RESET_TOKEN\",\"newPassword\":\"Recovered@456\"}"
  [ "$CODE" = "400" ] && ok "reset token is single-use (400 on replay)" || bad "token replay got $CODE"
  API="$API_PREV"
else
  printf '  SKIP  the token end-to-end flow needs API_DEV (an instance started with APP_EXPOSE_RESET_TOKEN=true)\n'
fi

step "12. Department deactivation is guarded by active officers"
http PATCH "/admin/departments/$DEPT_CODE" "$ADMIN_TOKEN" '{"status":"INACTIVE"}'
[ "$CODE" = "200" ] && ok "unused test department deactivated (200)" || bad "deactivate department got $CODE"
http PATCH "/admin/departments/WATER_DEPARTMENT" "$ADMIN_TOKEN" '{"status":"INACTIVE"}'
[ "$CODE" = "400" ] && ok "department with active officers refused (400)" || bad "guarded deactivation got $CODE"

step "Cleanup (only rows this script created)"
if [ -n "$MYSQL_CLI" ]; then
  $MYSQL_CLI -e "
    DELETE FROM app_data.complaint_remarks WHERE complaint_id = '$COMPLAINT_ID';
    DELETE FROM app_data.complaint_comments WHERE complaint_id = '$COMPLAINT_ID';
    DELETE FROM app_data.complaints WHERE id = '$COMPLAINT_ID';
    /* Deleting the complaint directly (below the service layer) would leave its issue
       group behind with zero reports, which the service's own rule forbids and the
       grouping tooling already enforces. Dissolve any issue left with no reports, and
       the fingerprints/events/candidates that pointed at it. */
    DELETE FROM app_data.issue_group_fingerprints WHERE group_id NOT IN
      (SELECT DISTINCT issue_group_id FROM app_data.complaints WHERE issue_group_id IS NOT NULL);
    DELETE FROM app_data.issue_group_events WHERE group_id NOT IN
      (SELECT DISTINCT issue_group_id FROM app_data.complaints WHERE issue_group_id IS NOT NULL);
    DELETE FROM app_data.issue_match_candidates WHERE candidate_group_id NOT IN
      (SELECT DISTINCT issue_group_id FROM app_data.complaints WHERE issue_group_id IS NOT NULL);
    DELETE FROM app_data.issue_groups WHERE id NOT IN
      (SELECT DISTINCT issue_group_id FROM app_data.complaints WHERE issue_group_id IS NOT NULL);
    DELETE FROM staff_portal.auth_sessions WHERE account_email LIKE '%@e2etest.example.com';
    DELETE FROM staff_portal.password_reset_tokens WHERE account_id IN ($OFFICER_ID, $OFFICER_ID_2);
    DELETE FROM staff_portal.password_reset_tokens WHERE account_id IN
      (SELECT id FROM citizen_portal.citizen_users WHERE email LIKE '%@e2etest.example.com');
    DELETE FROM citizen_portal.citizen_users WHERE email LIKE '%@e2etest.example.com';
    DELETE FROM staff_portal.demo_password_overrides WHERE account_email LIKE '%@e2etest.example.com';
    DELETE FROM staff_portal.staff_users WHERE email LIKE '%@e2etest.example.com';
    DELETE FROM staff_portal.departments WHERE code = '$DEPT_CODE';
  " && ok "test rows removed" || bad "cleanup failed"
else
  printf '  SKIP  cleanup needs MYSQL_CLI (set MYSQL_CLI="/c/xampp/mysql/bin/mysql -u root")\n'
  printf '        rows created: complaint %s, staff ids %s/%s, department %s\n' "$COMPLAINT_ID" "$OFFICER_ID" "$OFFICER_ID_2" "$DEPT_CODE"
fi

printf '\n===== %d passed, %d failed =====\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ]
