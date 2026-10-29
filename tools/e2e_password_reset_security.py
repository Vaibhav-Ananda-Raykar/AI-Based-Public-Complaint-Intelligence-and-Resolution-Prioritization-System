"""Issue 1 — live verification of the password-reset security boundary.

Runs against two instances of the freshly built jar:
  :8080  shipped default  (app.reset.expose-token=false, no SMTP, no OTP)
  :8081  local dev opt-in (APP_EXPOSE_RESET_TOKEN=true)

Covers the brief's list: registered email, unregistered email, no token in
public responses, no usable credential for unknown accounts (SQL), successful
recovery, invalid/expired/reused tokens, rate limits, no secrets in logs, and
the generic-response requirement. Leaves no test account behind.

Two measurement notes, both consequences of the guards working:
  * identities carry a per-run suffix, because a repeat request for the SAME
    identity inside app.reset.min-interval-seconds is throttled by design;
  * the expiry scenario waits out one window, because the non-recovery guards
    (per-caller request budget, per-identity throttle) are minute-scale and a
    scenario must not be judged while a guard is legitimately firing.
"""
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

MYSQL = r"C:\xampp\mysql\bin\mysql.exe"
API_DEFAULT = "http://localhost:8080/api"
API_DEV = "http://localhost:8081/api"
LOG_DEV = ".tmp_verify/backend_8081.log"
TEST_PREFIX = "repair-check-"

results = []


def check(name, ok, detail=""):
    results.append((name, bool(ok)))
    print(("PASS  " if ok else "FAIL  ") + name + ((" — " + str(detail)) if detail else ""), flush=True)


def req(method, url, payload=None, timeout=20):
    data = json.dumps(payload).encode() if payload is not None else None
    r = urllib.request.Request(url, data=data, method=method,
                               headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            return resp.status, resp.read().decode(errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode(errors="replace")
    except Exception as e:  # noqa: BLE001
        return 0, str(e)


def post(url, payload):
    return req("POST", url, payload)


def get(url):
    return req("GET", url)


def sql(query):
    """A default schema is required: a multi-table DELETE alias cannot resolve
    its tables without one (mysql answers 'No database selected')."""
    p = subprocess.run([MYSQL, "-u", "root", "-N", "-B", "app_data", "-e", query],
                       capture_output=True, text=True)
    if p.returncode != 0:
        print("   [sql] " + (p.stderr or "").strip().splitlines()[0][:160], flush=True)
    return (p.stdout or "").strip()


def j(body):
    try:
        return json.loads(body)
    except Exception:  # noqa: BLE001
        return {}


def purge_test_accounts():
    """Removes only accounts this script creates (its own e-mail prefix)."""
    sql(f"""
      DELETE t FROM staff_portal.password_reset_tokens t
        WHERE t.account_role='CITIZEN' AND t.account_id IN
              (SELECT u.id FROM citizen_portal.citizen_users u
               WHERE u.email LIKE '{TEST_PREFIX}%');
      DELETE s FROM staff_portal.auth_sessions s
        WHERE s.account_role='CITIZEN' AND s.account_id IN
              (SELECT u.id FROM citizen_portal.citizen_users u
               WHERE u.email LIKE '{TEST_PREFIX}%');
      DELETE FROM citizen_portal.citizen_users WHERE email LIKE '{TEST_PREFIX}%';""")


def token_rows_for(email):
    return sql("SELECT COUNT(*) FROM staff_portal.password_reset_tokens t "
               "JOIN citizen_portal.citizen_users u ON u.id=t.account_id "
               "AND t.account_role='CITIZEN' WHERE u.email='%s';" % email)


def register(api, email, mobile, password="RepairPass123"):
    return post(api + "/auth/register", {
        "fullName": "Recovery Check", "email": email,
        "mobile": mobile, "password": password})


RUN = time.strftime("%H%M%S")
KNOWN = TEST_PREFIX + "citizen-" + RUN + "@example.com"
UNKNOWN = TEST_PREFIX + "nobody-" + RUN + "@example.com"
EMAIL2 = TEST_PREFIX + "dev-" + RUN + "@example.com"
EMAIL3 = TEST_PREFIX + "expired-" + RUN + "@example.com"

print("=== ISSUE 1: password-reset security boundary (run %s) ===\n" % RUN, flush=True)
purge_test_accounts()

# ---------------------------------------------------------------- A. mode ---
st, body = get(API_DEFAULT + "/auth/password/recovery-mode")
mode = j(body)
check("default instance reports token exposure OFF (recovery-mode)",
      st == 200 and mode.get("tokenExposed") is False and mode.get("mode") == "TOKEN",
      f"status={st} tokenExposed={mode.get('tokenExposed')} mode={mode.get('mode')}")

st, body = get(API_DEV + "/auth/password/recovery-mode")
mode_dev = j(body)
check("dev opt-in instance reports token exposure ON",
      st == 200 and mode_dev.get("tokenExposed") is True,
      f"status={st} tokenExposed={mode_dev.get('tokenExposed')}")

# ------------------------------------------------------ B. unknown address ---
tokens_before = int(sql("SELECT COUNT(*) FROM staff_portal.password_reset_tokens;") or "0")
st, body_unknown = post(API_DEFAULT + "/auth/password/forgot", {"identity": UNKNOWN})
unknown = j(body_unknown)
check("unknown address: HTTP 200 generic success", st == 200 and unknown.get("success") is True,
      f"status={st}")
check("unknown address: no reset token in the response",
      unknown.get("resetToken") in (None, ""), f"resetToken={unknown.get('resetToken')!r}")
check("unknown address: no enumeration wording",
      not any(w in (unknown.get("message") or "").lower()
              for w in ("not found", "does not exist", "no such", "unknown")),
      repr(unknown.get("message"))[:90])
tokens_after_unknown = int(sql("SELECT COUNT(*) FROM staff_portal.password_reset_tokens;") or "0")
check("unknown address: no credential persisted (token rows unchanged)",
      tokens_after_unknown == tokens_before,
      f"rows {tokens_before} -> {tokens_after_unknown}")
check("unknown address: no recovery credential for that identity at all",
      token_rows_for(UNKNOWN) == "0", "0 rows")

# -------------------------------------------------------- C. registered flow --
st, _reg = register(API_DEFAULT, KNOWN, "9876000111")
check("throwaway citizen registered for the test", st == 201, f"status={st}")

st, body_known = post(API_DEFAULT + "/auth/password/forgot", {"identity": KNOWN})
known = j(body_known)
check("registered address: HTTP 200 generic success", st == 200 and known.get("success") is True,
      f"status={st}")
check("registered address: no reset token in the response",
      known.get("resetToken") in (None, ""), f"resetToken={known.get('resetToken')!r}")
check("registered address: no credential material anywhere in the body",
      '"resetToken":null' in body_known
      and not re.search(r"[A-Za-z0-9_\-]{30,}", body_known),
      body_known[:110])

tokens_after_known = int(sql("SELECT COUNT(*) FROM staff_portal.password_reset_tokens;") or "0")
check("registered address: recovery credential created (row +1)",
      tokens_after_known == tokens_before + 1,
      f"rows {tokens_before} -> {tokens_after_known}")

row = sql("""SELECT t.token_hash, TIMESTAMPDIFF(MINUTE, NOW(), t.expires_at)
             FROM staff_portal.password_reset_tokens t
             JOIN citizen_portal.citizen_users u ON u.id=t.account_id AND t.account_role='CITIZEN'
             WHERE u.email='%s' ORDER BY t.id DESC LIMIT 1;""" % KNOWN)
hash_val = row.split("\t")[0] if row else ""
check("stored credential is a hash, not the raw token (64 hex chars)",
      len(hash_val) == 64 and all(c in "0123456789abcdef" for c in hash_val),
      f"hash={hash_val[:16]}… len={len(hash_val)}")
if row and "\t" in row:
    check("credential carries a short expiry (<= 15 min by default)",
          0 < int(row.split("\t")[1]) <= 15, "expires in %s min" % row.split("\t")[1])

check("identical public answer for registered and unregistered address",
      body_known == body_unknown,
      "bodies equal" if body_known == body_unknown
      else f"known={body_known[:80]!r} unknown={body_unknown[:80]!r}")

# ---------------------------------------------------- D. repeat is throttled --
st, body = post(API_DEFAULT + "/auth/password/forgot", {"identity": KNOWN})
d = j(body)
check("immediate repeat for the same identity issues no second credential",
      st == 200 and d.get("resetToken") in (None, "")
      and token_rows_for(KNOWN) == "1",
      f"status={st} rows={token_rows_for(KNOWN)}")

# ------------------------------------------- E. full recovery (dev opt-in) ---
st, _ = register(API_DEV, EMAIL2, "9876000222", "OriginalPass123")
check("dev instance: throwaway citizen registered", st == 201, f"status={st}")

st, body = post(API_DEV + "/auth/password/forgot", {"identity": EMAIL2})
dev = j(body)
token = dev.get("resetToken") or ""
check("dev opt-in: token returned for the local flow", st == 200 and len(token) > 30,
      f"status={st} tokenLen={len(token)}")

log_dev = open(LOG_DEV, encoding="utf-8", errors="replace").read() if os.path.exists(LOG_DEV) else ""
check("plaintext recovery token never appears in the application log",
      bool(token) and token not in log_dev,
      "absent from backend_8081.log" if token and token not in log_dev else "FOUND IN LOG")

st, body = post(API_DEV + "/auth/password/reset",
                {"token": token, "newPassword": "ChangedPass456"})
check("password change accepted with the valid token (204)", st == 204, f"status={st} {body[:60]}")

st, body = post(API_DEV + "/auth/password/reset",
                {"token": token, "newPassword": "ReusedPass789"})
check("same token cannot be reused (400)", st == 400, f"status={st}")

st, body = post(API_DEV + "/auth/login", {"identity": EMAIL2, "password": "OriginalPass123"})
check("old password rejected after the reset", st in (400, 401), f"status={st}")

st, body = post(API_DEV + "/auth/login", {"identity": EMAIL2, "password": "ChangedPass456"})
check("new password signs in", st == 200, f"status={st}")

st, body = post(API_DEV + "/auth/password/reset",
                {"token": "totally-made-up-token", "newPassword": "Whatever123"})
check("forged/unknown token rejected (400)", st == 400, f"status={st}")

st, body = post(API_DEV + "/auth/password/reset",
                {"token": token, "newPassword": "weak"})
check("weak new password refused even with a valid token (400)", st == 400, f"status={st}")

missing = token_rows_for(EMAIL2)
check("the spent credential is gone once the password changed", missing == "0",
      f"rows for that account={missing}")

# ------------------------------------- F. verification cannot be bypassed ----
st, body = post(API_DEFAULT + "/auth/password/otp/verify",
                {"identity": UNKNOWN, "otp": "123456"})
d = j(body)
check("code verification without a real code: rejected with generic 400",
      st == 400 and not any(w in (d.get("message") or "").lower()
                            for w in ("not found", "does not exist", "no such")),
      f"status={st} {str(d.get('message'))[:70]}")

# ------------------------------------------------- G. expired credential -----
print("\n-- waiting out one guard window (%ds) so the expiry scenario is measured clean --" % 62, flush=True)
time.sleep(62)

st, _ = register(API_DEV, EMAIL3, "9876000333", "ExpiryPass123")
check("expiry scenario: citizen registered", st == 201, f"status={st}")
st, body = post(API_DEV + "/auth/password/forgot", {"identity": EMAIL3})
tok_exp = j(body).get("resetToken") or ""
check("expiry scenario obtained a token", bool(tok_exp), f"tokenLen={len(tok_exp)}")
if tok_exp:
    sql("UPDATE staff_portal.password_reset_tokens t "
        "JOIN citizen_portal.citizen_users u ON u.id=t.account_id AND t.account_role='CITIZEN' "
        "SET t.expires_at=DATE_SUB(NOW(), INTERVAL 1 MINUTE) "
        "WHERE u.email='%s';" % EMAIL3)
    expired_rows = sql("SELECT COUNT(*) FROM staff_portal.password_reset_tokens t "
                       "JOIN citizen_portal.citizen_users u ON u.id=t.account_id "
                       "WHERE u.email='%s' AND t.expires_at < NOW();" % EMAIL3)
    check("expiry scenario aged the stored credential in SQL", expired_rows == "1",
          f"expired rows={expired_rows}")
    st, body = post(API_DEV + "/auth/password/reset",
                    {"token": tok_exp, "newPassword": "ExpiredPass321"})
    check("expired token rejected (400)", st == 400, f"status={st}")
    st, body = post(API_DEV + "/auth/login", {"identity": EMAIL3, "password": "ExpiredPass321"})
    check("expired token changed no password", st in (400, 401), f"status={st}")
else:
    check("expired token rejected (400)", False, "no token issued for the expiry account")
    check("expired token changed no password", False, "no token issued")

# ------------------------------------------------------- H. rate limiting ----
statuses = []
for i in range(14):
    st, _b = post(API_DEFAULT + "/auth/password/forgot",
                  {"identity": "ratelimit-%s-%d@example.com" % (RUN, i)})
    statuses.append(st)
    if st == 429:
        break
check("repeated recovery requests are rate-limited (429 observed)",
      429 in statuses, "status sequence=%s" % statuses)
if 429 in statuses:
    st, body = post(API_DEFAULT + "/auth/password/forgot", {"identity": KNOWN})
    d = j(body)
    check("rate limit does not leak account existence (same generic answer)",
          st == 429 and d.get("success") is False, f"status={st}")

# -------------------------------------------------------------- cleanup ------
purge_test_accounts()
leftover = sql("SELECT COUNT(*) FROM citizen_portal.citizen_users "
               "WHERE email LIKE '%s%%';" % TEST_PREFIX)
check("no test account left behind", leftover == "0", f"leftover={leftover}")
orphans = sql("""SELECT COUNT(*) FROM staff_portal.password_reset_tokens t
                 WHERE t.account_role='CITIZEN' AND NOT EXISTS
                 (SELECT 1 FROM citizen_portal.citizen_users u WHERE u.id=t.account_id);""")
check("no orphaned recovery credential left in the database", orphans == "0",
      f"orphaned token rows={orphans}")

passed = sum(1 for _, ok in results if ok)
failed = len(results) - passed
print("\nRESULT: %d/%d checks passed, %d failed" % (passed, len(results), failed), flush=True)
sys.exit(1 if failed else 0)
