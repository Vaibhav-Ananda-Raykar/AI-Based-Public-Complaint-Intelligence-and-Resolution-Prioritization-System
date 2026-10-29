"""Issue 1 — end-to-end verification WITH A REAL MAIL TRANSPORT.

Instance :8082 runs with APP_SMTP_HOST pointing at tools/smtp_sink.py, i.e. a real
SMTP conversation, while the deployment keeps its SHIPPED settings (OTP off).
This is the configuration the brief's requirement 12 is about: recovery must stay
the token flow, not switch to codes, and the credential has to reach the mailbox.

Checks:
  1. recovery mode still reports TOKEN even though mail IS configured
  2. an eligible address produces exactly one real SMTP message
  3. the response (and the message body's link) carries no credential
  4. the raw token exists only in the message text, and only its SHA-256 hash is
     stored in the database
  5. the emailed token really completes recovery (change, then sign in)
"""
import glob
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

MYSQL = r"C:\xampp\mysql\bin\mysql.exe"
API = "http://localhost:8082/api"
MAILBOX = ".tmp_verify/mail_smtp"
TEST_PREFIX = "repair-smtp-"
RUN = time.strftime("%H%M%S")
EMAIL = TEST_PREFIX + RUN + "@example.com"

results = []


def check(name, ok, detail=""):
    results.append((name, bool(ok)))
    print(("PASS  " if ok else "FAIL  ") + name + ((" — " + str(detail)) if detail else ""), flush=True)


def req(method, url, payload=None, timeout=25):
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


def sql(query):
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


print("=== ISSUE 1: mail-configured end-to-end (run %s) ===\n" % RUN, flush=True)

# wait for the mail-configured instance
ready = False
for _ in range(30):
    st, _b = req("GET", API + "/auth/password/recovery-mode")
    if st == 200:
        ready = True
        break
    time.sleep(3)
check("mail-configured instance (8082) is answering", ready, "GET /recovery-mode")
if not ready:
    sys.exit(1)

# purge any leftover from an earlier run (test data only)
sql(f"""
  DELETE t FROM staff_portal.password_reset_tokens t
    WHERE t.account_role='CITIZEN' AND t.account_id IN
          (SELECT u.id FROM citizen_portal.citizen_users u WHERE u.email LIKE '{TEST_PREFIX}%');
  DELETE s FROM staff_portal.auth_sessions s
    WHERE s.account_role='CITIZEN' AND s.account_id IN
          (SELECT u.id FROM citizen_portal.citizen_users u WHERE u.email LIKE '{TEST_PREFIX}%');
  DELETE FROM citizen_portal.citizen_users WHERE email LIKE '{TEST_PREFIX}%';""")

# ------------------------------------------------------------- 1. mode -------
st, body = req("GET", API + "/auth/password/recovery-mode")
mode = j(body)
check("mail IS configured on this instance", mode.get("emailDeliveryConfigured") is True,
      "emailDeliveryConfigured=%s" % mode.get("emailDeliveryConfigured"))
check("recovery mode stays TOKEN (no switch to codes with mail configured)",
      mode.get("mode") == "TOKEN" and mode.get("tokenExposed") is False,
      "mode=%s tokenExposed=%s" % (mode.get("mode"), mode.get("tokenExposed")))

# --------------------------------------------------------- 2. request --------
st, _b = req("POST", API + "/auth/register", {
    "fullName": "SMTP Check", "email": EMAIL, "mobile": "9876000777",
    "password": "MailCheck123"})
check("throwaway citizen registered", st == 201, "status=%s" % st)

before = set(glob.glob(os.path.join(MAILBOX, "*.eml")))
st, body = req("POST", API + "/auth/password/forgot", {"identity": EMAIL})
resp = j(body)
check("request is accepted (200) and reports the transport confirmed it",
      st == 200 and resp.get("delivered") is True, "status=%s delivered=%s" % (st, resp.get("delivered")))
check("no credential in the response", resp.get("resetToken") in (None, ""),
      "resetToken=%r" % resp.get("resetToken"))
check("response mode is TOKEN", resp.get("mode") == "TOKEN", "mode=%s" % resp.get("mode"))

mail = []
for _ in range(20):
    mail = [p for p in glob.glob(os.path.join(MAILBOX, "*.eml")) if p not in before]
    if mail:
        break
    time.sleep(1)
check("exactly one real SMTP message was delivered", len(mail) == 1,
      "messages=%s" % [os.path.basename(p) for p in mail])

raw = open(mail[0], encoding="utf-8", errors="replace").read() if mail else ""
check("the message is addressed to the account", EMAIL in raw, "RCPT/To contains the address")

# ------------------------------------------------- 3/4. credential handling --
# No \b anchors: a base64url token may itself begin with '-' or '_', which are
# non-word characters, so a word boundary before it does not exist and the
# token is missed (observed on a token starting with '-').
tokens_found = re.findall(r"(?<![A-Za-z0-9_\-])[A-Za-z0-9_\-]{43}(?![A-Za-z0-9_\-])", raw)
check("the message carries exactly one one-time token", len(tokens_found) == 1,
      "candidates=%d" % len(tokens_found))
link_line = [ln for ln in raw.splitlines() if "citizen-reset-password.html" in ln]
check("the reset link exists in the message", bool(link_line), link_line[0][:90] if link_line else "")
if tokens_found:
    tok = tokens_found[0]
    check("no credential appears anywhere in the link/URL",
          all(tok not in ln for ln in link_line), "link carries the token: %s" % any(tok in ln for ln in link_line))
    stored = sql("""SELECT t.token_hash FROM staff_portal.password_reset_tokens t
                    JOIN citizen_portal.citizen_users u ON u.id=t.account_id AND t.account_role='CITIZEN'
                    WHERE u.email='%s';""" % EMAIL)
    check("only the SHA-256 hash of that token is stored",
          stored == hashlib.sha256(tok.encode()).hexdigest(),
          "stored=%s…" % stored[:20])
    check("the raw token is not stored anywhere in the row",
          tok not in sql("SELECT * FROM staff_portal.password_reset_tokens;"),
          "raw token absent from the table dump")

    # --------------------------------------------- 5. complete the recovery --
    st, body = req("POST", API + "/auth/password/reset",
                   {"token": tok, "newPassword": "FromEmail456"})
    check("the emailed token completes the password change (204)", st == 204, "status=%s" % st)
    st, _b = req("POST", API + "/auth/login", {"identity": EMAIL, "password": "FromEmail456"})
    check("the new password signs in", st == 200, "status=%s" % st)
    st, _b = req("POST", API + "/auth/login", {"identity": EMAIL, "password": "MailCheck123"})
    check("the old password no longer works", st in (400, 401), "status=%s" % st)
else:
    for name in ("no credential appears anywhere in the link/URL",
                 "only the SHA-256 hash of that token is stored",
                 "the raw token is not stored anywhere in the row",
                 "the emailed token completes the password change (204)",
                 "the new password signs in", "the old password no longer works"):
        check(name, False, "no token found in the message")

# ------------------------------------------------------------- cleanup -------
sql(f"""
  DELETE t FROM staff_portal.password_reset_tokens t
    WHERE t.account_role='CITIZEN' AND t.account_id IN
          (SELECT u.id FROM citizen_portal.citizen_users u WHERE u.email LIKE '{TEST_PREFIX}%');
  DELETE s FROM staff_portal.auth_sessions s
    WHERE s.account_role='CITIZEN' AND s.account_id IN
          (SELECT u.id FROM citizen_portal.citizen_users u WHERE u.email LIKE '{TEST_PREFIX}%');
  DELETE FROM citizen_portal.citizen_users WHERE email LIKE '{TEST_PREFIX}%';""")
left = sql("SELECT COUNT(*) FROM citizen_portal.citizen_users WHERE email LIKE '%s%%';" % TEST_PREFIX)
check("no test account left behind", left == "0", "leftover=%s" % left)

passed = sum(1 for _, ok in results if ok)
failed = len(results) - passed
print("\nRESULT: %d/%d checks passed, %d failed" % (passed, len(results), failed), flush=True)
sys.exit(1 if failed else 0)
