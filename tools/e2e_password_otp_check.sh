#!/usr/bin/env bash
# =============================================================================
# Live end-to-end verification of email-OTP password recovery.
# =============================================================================
# Proves the recovery-code feature against a real backend, a real MariaDB and a
# REAL SMTP conversation — not a mock. The script starts its own backend because
# the feature is only active when a mail transport is configured, and it starts
# tools/smtp_sink.py as that transport, so no external credentials and no mail
# leaves the machine.
#
# What it asserts:
#
#   1. recovery mode reports the code flow once delivery is configured
#   2. an unknown address and a real address get the SAME request answer
#   3. the code is emailed, is 6 digits, and is addressed to the account
#   4. only a PBKDF2 hash of the code is stored (never the code)
#   5. a wrong code is refused; the right one returns a one-time ticket
#   6. the code never appears in any response body
#   7. a code cannot be redeemed twice
#   8. a new request invalidates the previous code
#   9. an expired code is refused
#  10. an exhausted failure budget answers 429
#  11. a code cannot be used as the reset token itself
#  12. a weak new password is refused
#  13. the password change succeeds and rejects the old password
#  14. login with the new password works, the old one no longer does
#  15. the recovery rows are cleared once the password changed
#
# The test account is registered by this script and deleted in cleanup, so no
# existing account or complaint is touched: it removes only rows it created.
#
# Prereqs: MySQL on 127.0.0.1:3306 with the migrated schemas, a built backend jar
# (mvn -f backend/pom.xml package -DskipTests) and Python 3. Set MYSQL_CLI on
# WAMP, e.g. MYSQL_CLI=/c/wamp64/bin/mysql/mysql8.4.3/bin/mysql.exe
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
# APP_PORT, not PORT: PORT is commonly exported by other tooling, and an
# inherited value would silently send the backend to a different (or random)
# port than the one this script polls.
APP_PORT="${APP_PORT:-8092}"
SMTP_PORT="${SMTP_PORT:-2525}"
API="http://localhost:${APP_PORT}/api"
MYSQL_CLI="${MYSQL_CLI:-mysql}"
JAR="${JAR:-$ROOT/backend/target/public-complaint-backend-0.1.0-SNAPSHOT.jar}"
WORK="$ROOT/.tmp_verify/otp_e2e"
MAILDIR="$WORK/mail"
LOG="$WORK/backend.log"

if command -v "$MYSQL_CLI" >/dev/null 2>&1; then :;
elif [[ -x "$MYSQL_CLI" ]]; then :;
else
  echo "ERROR: MySQL client not found. Set MYSQL_CLI to your mysql.exe path." >&2
  exit 1
fi
if [[ ! -f "$JAR" ]]; then
  echo "ERROR: backend jar not found at $JAR (build it first)." >&2
  exit 1
fi

PASS=0; FAIL=0
ok()   { PASS=$((PASS+1)); printf '  PASS  %s\n' "$1"; }
bad()  { FAIL=$((FAIL+1)); printf '  FAIL  %s\n' "$1"; }
check(){ if [[ "$2" == "$3" ]]; then ok "$1 ($2)"; else bad "$1 (expected '$3', got '$2')"; fi; }

rm -rf "$WORK"; mkdir -p "$MAILDIR"

sql() { "$MYSQL_CLI" -u root -N -B -e "$1"; }
field() { python -c "import json,sys;d=json.load(open(sys.argv[1]));v=$1;print('' if v is None else v)" "$WORK/body.json"; }

post() { # path json-body  -> prints HTTP status, body in $WORK/body.json
  curl -s -o "$WORK/body.json" -w '%{http_code}' -X POST "$API$1" \
    -H 'Content-Type: application/json' -d "$2"
}
get() { curl -s -o "$WORK/body.json" -w '%{http_code}' "$API$1"; }

# --- lifecycle ---------------------------------------------------------------
SINK_PID=""; APP_PID=""; TEST_EMAILS=""
cleanup() {
  echo
  echo "=== Cleanup ==="
  for email in ${TEST_EMAILS:-}; do
    account=$(sql "SELECT COALESCE((SELECT id FROM citizen_portal.citizen_users WHERE email='$email'),0);")
    if [[ -n "$account" && "$account" != "0" ]]; then
      sql "DELETE FROM staff_portal.password_reset_otps WHERE account_id=$account AND account_role='CITIZEN';"
      sql "DELETE FROM staff_portal.password_reset_tokens WHERE account_id=$account AND account_role='CITIZEN';"
      sql "DELETE FROM staff_portal.auth_sessions WHERE account_id=$account AND account_role='CITIZEN';"
      sql "DELETE FROM citizen_portal.citizen_users WHERE id=$account;"
      echo "  removed test account $email (id $account) and its recovery rows"
    fi
  done
  # Every account this script creates is named otp-e2e-*, so one query proves
  # that nothing of its own is left behind.
  leftover=$(sql "SELECT COUNT(*) FROM citizen_portal.citizen_users WHERE email LIKE 'otp-e2e-%';")
  check "no test account left behind" "$leftover" "0"
  codes=$(sql "SELECT COUNT(*) FROM staff_portal.password_reset_otps o JOIN citizen_portal.citizen_users u ON u.id = o.account_id WHERE u.email LIKE 'otp-e2e-%';")
  check "no recovery code left behind" "$codes" "0"
  [[ -n "$APP_PID"  ]] && kill "$APP_PID"  2>/dev/null
  [[ -n "$SINK_PID" ]] && kill "$SINK_PID" 2>/dev/null
  sleep 1
  echo "  stopped backend${APP_PID:+ (pid $APP_PID)} and SMTP sink${SINK_PID:+ (pid $SINK_PID)}"
}
trap cleanup EXIT

echo "=== Starting the SMTP sink on 127.0.0.1:$SMTP_PORT ==="
python "$HERE/smtp_sink.py" --port "$SMTP_PORT" --outdir "$MAILDIR" > "$WORK/sink.log" 2>&1 &
SINK_PID=$!
for _ in $(seq 1 30); do grep -q "LISTENING" "$WORK/sink.log" 2>/dev/null && break; sleep 0.2; done
if grep -q "LISTENING" "$WORK/sink.log"; then
  ok "SMTP sink is listening ($(grep -o 'LISTENING [0-9]*' "$WORK/sink.log"))"
else
  bad "SMTP sink did not start"; cat "$WORK/sink.log"; exit 1
fi

echo "=== Starting the backend on :$APP_PORT with email delivery enabled ==="
# APP_RESET_MIN_INTERVAL_SECONDS=0: this script requests several codes for the
# same address on purpose; the cooldown itself is covered by the unit tests.
# APP_RATE_LIMIT_RECOVERY_PER_MINUTE is raised so the per-caller guard does not
# cut the functional flow short (the guard has its own test).
SERVER_PORT="$APP_PORT" \
# APP_RESET_OTP_ENABLED=true: the emailed-code flow this script verifies is an
# OPT-IN. The shipped default serves the one-time TOKEN flow and leaves codes
# off, so the instance under test has to enable them explicitly — exactly as a
# deployment that wants codes must.
# SERVER_PORT, not APP_PORT: the backend binds server.port=${SERVER_PORT:8080},
# so passing only APP_PORT (which this script uses for its own URLs) left the
# instance on 8080 and collided with anything already there.
SERVER_PORT="$APP_PORT" \
APP_SMTP_HOST=127.0.0.1 APP_SMTP_PORT="$SMTP_PORT" APP_SMTP_STARTTLS=false \
APP_MAIL_FROM=no-reply@localhost APP_EXPOSE_RESET_TOKEN=false \
APP_RESET_OTP_ENABLED=true \
APP_RESET_MIN_INTERVAL_SECONDS=0 APP_RATE_LIMIT_RECOVERY_PER_MINUTE=1000 \
APP_RESET_OTP_VERIFY_MAX_FAILURES=5 \
java -jar "$JAR" > "$LOG" 2>&1 &
APP_PID=$!
ready=""
for _ in $(seq 1 90); do
  if curl -fsS "http://localhost:$APP_PORT/api/health" >/dev/null 2>&1; then ready="yes"; break; fi
  sleep 1
done
if [[ "$ready" == "yes" ]]; then ok "backend is answering /api/health"; else
  bad "backend did not become ready"; tail -30 "$LOG"; exit 1
fi
grep -q "email delivery is configured" "$LOG" && ok "backend reports configured email delivery" \
  || bad "backend did not report configured email delivery"

echo
echo "=== 1. Which recovery mechanism is offered ==="
check "recovery-mode is reachable" "$(get /auth/password/recovery-mode)" "200"
check "recovery mode" "$(field "d['mode']")" "OTP"
check "email delivery is reported as configured" "$(field "d['emailDeliveryConfigured']")" "True"
check "code length" "$(field "d['otpDigits']")" "6"
check "code lifetime in seconds" "$(field "d['otpExpiresInSeconds']")" "300"

echo
echo "=== 2. Registering a throwaway citizen account ==="
EMAIL="otp-e2e-$(date +%s)-$RANDOM@example.com"
OLD_PASSWORD="OldPass123"
NEW_PASSWORD="NewPass456"
check "registration" "$(post /auth/register "{\"fullName\":\"OTP Test Citizen\",\"email\":\"$EMAIL\",\"password\":\"$OLD_PASSWORD\"}")" "201"
TEST_EMAILS="$EMAIL"
ACCOUNT_ID=$(sql "SELECT id FROM citizen_portal.citizen_users WHERE email='$EMAIL';")
if [[ -n "$ACCOUNT_ID" ]]; then ok "test account created (id $ACCOUNT_ID)"; else bad "test account was not created"; exit 1; fi

echo
echo "=== 3. Unknown and real addresses get the same request answer ==="
UNKNOWN_STATUS=$(post /auth/password/forgot '{"identity":"nobody-otp-e2e@example.com"}')
UNKNOWN_BODY=$(cat "$WORK/body.json")
check "unknown address: request accepted" "$UNKNOWN_STATUS" "200"
check "unknown address: no token leaked" "$(field "d['resetToken']")" ""

REAL_STATUS=$(post /auth/password/forgot "{\"identity\":\"$EMAIL\"}")
REAL_BODY=$(cat "$WORK/body.json")
check "real address: request accepted" "$REAL_STATUS" "200"
check "real address: no code or token in the response" "$(field "d['resetToken']")" ""
check "real address: delivery reported" "$(field "d['delivered']")" "True"
if [[ "$UNKNOWN_BODY" == "$REAL_BODY" ]]; then
  ok "the two answers are byte-identical (no account-existence oracle)"
else
  bad "answers differ: unknown='$UNKNOWN_BODY' real='$REAL_BODY'"
fi

echo
echo "=== 4. The code really was emailed ==="
MAIL_FILE=$(ls -1t "$MAILDIR"/message-*.eml 2>/dev/null | head -1)
if [[ -n "$MAIL_FILE" ]]; then ok "an SMTP conversation produced $(basename "$MAIL_FILE")"; else bad "no message was captured"; exit 1; fi
grep -qi "^To:.*$EMAIL" "$MAIL_FILE" && ok "the message is addressed to the account" || bad "wrong recipient in the message"
grep -qi "^Subject:.*password reset code" "$MAIL_FILE" && ok "the subject names the code" || bad "unexpected subject line"
# The code sits on its own line in the body; take the body after the first blank line.
CODE=$(awk 'body{print} /^$/{body=1}' "$MAIL_FILE" | grep -oE '(^|[^0-9])[0-9]{6}([^0-9]|$)' | grep -oE '[0-9]{6}' | head -1)
if [[ -n "$CODE" ]]; then ok "the emailed code is 6 digits ($CODE)"; else bad "no 6-digit code found in the message"; cat "$MAIL_FILE"; exit 1; fi

echo
echo "=== 5. Only a hash of the code is stored ==="
DB_HASH=$(sql "SELECT otp_hash FROM staff_portal.password_reset_otps WHERE account_id=$ACCOUNT_ID ORDER BY id DESC LIMIT 1;")
check "the stored value is not the code" "$([[ "$DB_HASH" != "$CODE" ]] && echo different)" "different"
check "the stored value is a PBKDF2 hash" "$([[ "$DB_HASH" == *'$'* ]] && echo hashed)" "hashed"
check "exactly one live code exists" "$(sql "SELECT COUNT(*) FROM staff_portal.password_reset_otps WHERE account_id=$ACCOUNT_ID;")" "1"
check "the code is not stored in plain text anywhere" \
  "$(sql "SELECT COUNT(*) FROM staff_portal.password_reset_otps WHERE otp_hash='$CODE' OR otp_hash LIKE '%$CODE%';")" "0"

echo
echo "=== 6. Verification ==="
check "a wrong code is refused" "$(post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"000000\"}")" "400"
check "the refusal is the generic one" "$([[ "$(field "d['message']")" == *"not valid or has expired"* ]] && echo generic)" "generic"
check "a malformed code is refused" "$(post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"12\"}")" "400"

VERIFY_STATUS=$(post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"$CODE\"}")
TICKET=$(field "d['resetTicket']")
check "the correct code is accepted" "$VERIFY_STATUS" "200"
check "a reset ticket is returned" "$([[ -n "$TICKET" && "$TICKET" != "None" ]] && echo present)" "present"
check "the code itself is not echoed back" \
  "$([[ "$(cat "$WORK/body.json")" != *"$CODE"* ]] && echo clean)" "clean"

check "the same code cannot be used twice" "$(post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"$CODE\"}")" "400"

echo
echo "=== 7. A new request invalidates the previous code ==="
post /auth/password/forgot "{\"identity\":\"$EMAIL\"}" > /dev/null
SECOND_MAIL=$(ls -1t "$MAILDIR"/message-*.eml | head -1)
SECOND_CODE=$(awk 'body{print} /^$/{body=1}' "$SECOND_MAIL" | grep -oE '(^|[^0-9])[0-9]{6}([^0-9]|$)' | grep -oE '[0-9]{6}' | head -1)
check "a second code was issued" "$([[ -n "$SECOND_CODE" ]] && echo yes)" "yes"
check "only one code is live after the new request" \
  "$(sql "SELECT COUNT(*) FROM staff_portal.password_reset_otps WHERE account_id=$ACCOUNT_ID;")" "1"
check "the superseded code is refused" "$(post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"$CODE\"}")" "400"

echo
echo "=== 8. An expired code is refused ==="
sql "UPDATE staff_portal.password_reset_otps SET expires_at = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE account_id=$ACCOUNT_ID;" > /dev/null
check "the expired code is refused" "$(post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"$SECOND_CODE\"}")" "400"

echo
echo "=== 9. An exhausted failure budget answers 429 ==="
# A SECOND account is used here because the failure budget is per identity: the
# first account's flow must not be left blocked by this check.
LIMIT_EMAIL="otp-e2e-limit-$(date +%s)-$RANDOM@example.com"
check "the second test account registers" \
  "$(post /auth/register "{\"fullName\":\"OTP Limit Citizen\",\"email\":\"$LIMIT_EMAIL\",\"password\":\"$OLD_PASSWORD\"}")" "201"
TEST_EMAILS="$TEST_EMAILS $LIMIT_EMAIL"
post /auth/password/forgot "{\"identity\":\"$LIMIT_EMAIL\"}" > /dev/null
THIRD_MAIL=$(ls -1t "$MAILDIR"/message-*.eml | head -1)
THIRD_CODE=$(awk 'body{print} /^$/{body=1}' "$THIRD_MAIL" | grep -oE '(^|[^0-9])[0-9]{6}([^0-9]|$)' | grep -oE '[0-9]{6}' | head -1)
for _ in 1 2 3 4 5; do post /auth/password/otp/verify "{\"identity\":\"$LIMIT_EMAIL\",\"otp\":\"000001\"}" > /dev/null; done
LIMIT_STATUS=$(post /auth/password/otp/verify "{\"identity\":\"$LIMIT_EMAIL\",\"otp\":\"$THIRD_CODE\"}")
check "the budget is enforced with 429" "$LIMIT_STATUS" "429"
check "the 429 carries a clear message" "$([[ "$(field "d['message']")" == *"Too many incorrect codes"* ]] && echo clear)" "clear"
check "the budget is per identity, so the first account still verifies" \
  "$(post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"000000\"}")" "400"

echo
echo "=== 10. Only a verified code can change the password ==="
check "a code cannot be used as the reset ticket" \
  "$(post /auth/password/reset "{\"token\":\"$THIRD_CODE\",\"newPassword\":\"$NEW_PASSWORD\"}")" "400"
check "a weak new password is refused" \
  "$(post /auth/password/reset "{\"token\":\"$TICKET\",\"newPassword\":\"short\"}")" "400"

# A fresh code and a fresh ticket, because the code above is burned.
sql "DELETE FROM staff_portal.password_reset_otps WHERE account_id=$ACCOUNT_ID;" > /dev/null
post /auth/password/forgot "{\"identity\":\"$EMAIL\"}" > /dev/null
FOURTH_MAIL=$(ls -1t "$MAILDIR"/message-*.eml | head -1)
check "a fresh code was emailed" "$(awk 'body{print} /^$/{body=1}' "$FOURTH_MAIL" | grep -oE '[0-9]{6}' | head -1 | grep -cE '^[0-9]{6}$')" "1"
FOURTH_CODE=$(awk 'body{print} /^$/{body=1}' "$FOURTH_MAIL" | grep -oE '(^|[^0-9])[0-9]{6}([^0-9]|$)' | grep -oE '[0-9]{6}' | head -1)
post /auth/password/otp/verify "{\"identity\":\"$EMAIL\",\"otp\":\"$FOURTH_CODE\"}" > /dev/null
TICKET2=$(field "d['resetTicket']")
check "a verified code yields a ticket" "$([[ -n "$TICKET2" && "$TICKET2" != "None" ]] && echo present)" "present"

echo
echo "=== 11. The password change and what it invalidates ==="
check "the reset is accepted" "$(post /auth/password/reset "{\"token\":\"$TICKET2\",\"newPassword\":\"$NEW_PASSWORD\"}")" "204"
check "the ticket cannot be reused" \
  "$(post /auth/password/reset "{\"token\":\"$TICKET2\",\"newPassword\":\"$NEW_PASSWORD\"}")" "400"
check "login with the NEW password works" "$(post /auth/login "{\"identity\":\"$EMAIL\",\"password\":\"$NEW_PASSWORD\"}")" "200"
check "login with the OLD password is refused" "$(post /auth/login "{\"identity\":\"$EMAIL\",\"password\":\"$OLD_PASSWORD\"}")" "400"
check "the recovery rows are cleared after the change" \
  "$(sql "SELECT COUNT(*) FROM staff_portal.password_reset_otps WHERE account_id=$ACCOUNT_ID;")" "0"
check "no reset token survives the change" \
  "$(sql "SELECT COUNT(*) FROM staff_portal.password_reset_tokens WHERE account_id=$ACCOUNT_ID;")" "0"

echo
echo "=== SMTP transcript (sink) ==="
sed -n '1,6p' "$WORK/sink.log"

echo
echo "=============================================="
printf 'OTP recovery checks: %d passed, %d failed\n' "$PASS" "$FAIL"
echo "=============================================="
[[ "$FAIL" -eq 0 ]] || exit 1
