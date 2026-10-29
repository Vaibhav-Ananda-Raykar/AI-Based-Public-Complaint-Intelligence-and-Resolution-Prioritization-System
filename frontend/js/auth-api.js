(function () {
  "use strict";

  /* ------------------------------------------------------------------
     SESSION STORAGE — ONE SLOT PER PORTAL

     A browser visiting this project legitimately holds a citizen session, an
     officer session and an admin session at the same time (the three portals
     are demonstrated side by side in different tabs). A single shared key
     would mean "last login wins": signing in to another portal in another tab
     silently replaced the first portal's token, and returning to the first tab
     bounced the user to its login page as if the session had expired
     ("switching tabs logged me out"). Each portal therefore owns its own slot:

         pc.auth.citizen / pc.auth.officer / pc.auth.admin

     The stored shape is unchanged: {token, user}. The bearer token, the server
     session (12 h, staff_portal.auth_sessions) and every /api/auth check are
     untouched — only the local bookkeeping became per-portal.
  ------------------------------------------------------------------ */
  var STORAGE_KEY = "pc.auth";
  var API_BASE_URL = "http://localhost:8080/api";
  var KNOWN_ROLES = { CITIZEN: true, OFFICER: true, ADMIN: true };

  /* Which portal the CURRENT page belongs to. Protected pages declare it on
     <body data-role="citizen|officer|admin">; login, register and password
     pages are recognised by their file name (citizen-*.html, officer-*.html,
     admin-*.html), which is the naming convention every page already follows. */
  function detectPageRole() {
    var declaredRole = "";
    try {
      declaredRole = String((document.body && document.body.getAttribute("data-role")) || "").toUpperCase();
    } catch (error) {
      declaredRole = "";
    }
    if (KNOWN_ROLES[declaredRole]) {
      return declaredRole;
    }
    var fileName = String((location.pathname || "").split("/").pop() || "");
    var match = fileName.match(/^(citizen|officer|admin)-/i);
    return match ? match[1].toUpperCase() : "";
  }

  function storageKeyFor(role) {
    return STORAGE_KEY + "." + String(role || "").toLowerCase();
  }

  function parseJson(raw) {
    try {
      return JSON.parse(raw || "null");
    } catch (error) {
      return null;
    }
  }

  function readSession(role) {
    if (!KNOWN_ROLES[role]) {
      return null;
    }
    var session = parseJson(localStorage.getItem(storageKeyFor(role)));
    return session && session.token && session.user ? session : null;
  }

  function writeSession(role, session) {
    if (KNOWN_ROLES[role]) {
      localStorage.setItem(storageKeyFor(role), JSON.stringify(session));
    }
  }

  function clearSession(role) {
    try {
      localStorage.removeItem(storageKeyFor(role));
    } catch (error) {
      /* storage unavailable (private mode): staying signed out is correct */
    }
  }

  function currentSession() {
    return readSession(detectPageRole());
  }

  /* One-time migration from the old single-key layout ("pc.auth"): move that
     session into the slot of the portal it actually belongs to, so an
     already-signed-in user stays signed in and the legacy key stops leaking one
     portal's identity into another portal's page. */
  (function migrateLegacySession() {
    try {
      var legacySession = parseJson(localStorage.getItem(STORAGE_KEY));
      var legacyRole = legacySession && legacySession.user
        ? String(legacySession.user.role || "").toUpperCase()
        : "";
      if (legacySession && legacySession.token && KNOWN_ROLES[legacyRole] && !readSession(legacyRole)) {
        writeSession(legacyRole, legacySession);
      }
      if (legacySession) {
        localStorage.removeItem(STORAGE_KEY);
      }
    } catch (error) {
      /* private mode / disabled storage: behave as signed out */
    }
  })();

  /* ------------------------------------------------------------------
     HTTP HELPERS
  ------------------------------------------------------------------ */

  /* Sends one API request. The caller never has to think about the bearer
     token, the JSON content type or how a failed response is reported:
     the returned promise resolves with the parsed body and rejects with an
     Error that carries the HTTP status in `error.status`. */
  async function request(path, options) {
    var requestOptions = options || {};
    requestOptions.headers = Object.assign(
      { "Content-Type": "application/json" },
      requestOptions.headers || {}
    );

    var session = currentSession();
    if (session && session.token && !requestOptions.headers.Authorization) {
      requestOptions.headers.Authorization = "Bearer " + session.token;
    }

    var response;
    try {
      response = await fetch(API_BASE_URL + path, requestOptions);
    } catch (networkError) {
      console.error("Network error contacting " + API_BASE_URL + path + ":", networkError);
      throw new Error("Cannot reach the server. Please check that the backend is running.");
    }

    var body = {};
    try {
      body = await response.json();
    } catch (error) {
      /* an empty body (204) or a non-JSON error page: keep the HTTP status */
      body = {};
    }

    if (!response.ok) {
      var failure = new Error(body.message || body.error || "Request failed.");
      failure.status = response.status;
      throw failure;
    }
    return body;
  }

  function sendJson(method, path, payload) {
    return request(path, { method: method, body: JSON.stringify(payload || {}) });
  }

  function postJson(path, payload) {
    return sendJson("POST", path, payload);
  }

  function patchJson(path, payload) {
    return sendJson("PATCH", path, payload);
  }

  /* Revoke one specific server session (used when a login turns out to belong
     to a different portal, so that session is not left alive server-side). */
  async function revokeSession(token) {
    if (!token) {
      return;
    }
    try {
      await request("/auth/logout", {
        method: "POST",
        headers: { Authorization: "Bearer " + token }
      });
    } catch (error) {
      /* best effort: the local slot is cleared either way */
    }
  }

  /* Builds "?a=1&b=2" from a filter object.
     - default: only truthy values are sent (the complaint filters use "0"/""
       to mean "no filter"), matching the original query builders;
     - { includeEmpty: true }: skips only undefined / null / "". */
  function buildQueryString(params, options) {
    var includeEmptyValues = options && options.includeEmpty;
    var query = new URLSearchParams();
    Object.keys(params || {}).forEach(function (key) {
      var value = params[key];
      var wanted = includeEmptyValues
        ? (value !== undefined && value !== null && value !== "")
        : value;
      if (wanted) {
        query.set(key, value);
      }
    });
    var text = query.toString();
    return text ? "?" + text : "";
  }

  /* ------------------------------------------------------------------
     PUBLIC API — window.pcApi
     Every page talks to the backend through this object; the method names are
     part of the interface, so they are kept exactly as the pages call them.
  ------------------------------------------------------------------ */
  window.pcApi = {
    /* The session of the portal THIS page belongs to (null when that portal is
       not signed in). Other portals' sessions are never touched. */
    session: currentSession,

    /* Which portal this page belongs to ("CITIZEN"/"OFFICER"/"ADMIN"). The
       guard uses the very same rule, so both always address the same slot. */
    portal: detectPageRole,

    /* Which other portals this browser is currently signed in to, so a portal
       can explain why it asks for a sign-in instead of silently revoking them. */
    otherSessions: function () {
      var here = detectPageRole();
      var otherUsers = [];
      Object.keys(KNOWN_ROLES).forEach(function (role) {
        if (role === here) {
          return;
        }
        var session = readSession(role);
        if (session) {
          otherUsers.push(session.user);
        }
      });
      return otherUsers;
    },

    /* Signs in and stores the session in the slot of the account's own portal.
       Credentials of a different portal are refused: the session just created
       is revoked and nothing is stored for this page, so the login page can
       report the mismatch without leaving a stray session behind. */
    login: async function (identity, password) {
      var body = await postJson("/auth/login", { identity: identity, password: password });
      var role = String((body.user && body.user.role) || "").toUpperCase();
      var here = detectPageRole();
      if (here && KNOWN_ROLES[role] && role !== here) {
        await revokeSession(body.token);
      } else {
        writeSession(role, { token: body.token, user: body.user });
      }
      return body.user;
    },

    register: async function (registration) {
      var body = await postJson("/auth/register", registration);
      var role = String((body.user && body.user.role) || "CITIZEN").toUpperCase();
      writeSession(role, { token: body.token, user: body.user });
      return body.user;
    },

    logout: async function () {
      var role = detectPageRole();
      var session = readSession(role);
      try {
        await revokeSession(session && session.token);
      } finally {
        clearSession(role);
      }
    },

    me: async function () {
      var body = await request("/auth/me");
      return body.user;
    },

    requestPasswordReset: function (identity) {
      return postJson("/auth/password/forgot", { identity: identity });
    },

    /* Which password-recovery mechanism this deployment actually serves ("OTP"
       when a mail transport is configured, otherwise "TOKEN"). Public
       deployment facts only, so the interface never offers a step that cannot
       be completed. */
    recoveryMode: function () {
      return request("/auth/password/recovery-mode");
    },

    /* Verifies a recovery code and returns a single-use reset TICKET — never
       the code. The caller keeps the ticket in memory and passes it to
       resetPassword; the code itself never reaches the URL or browser storage. */
    verifyRecoveryCode: function (identity, otp) {
      return postJson("/auth/password/otp/verify", { identity: identity, otp: otp });
    },

    resetPassword: function (token, newPassword) {
      return postJson("/auth/password/reset", { token: token, newPassword: newPassword });
    },

    /* ---- Complaints (/api/complaints) ---- */
    complaints: async function (filters) {
      var body = await request("/complaints" + buildQueryString(filters));
      return body.complaints || [];
    },

    complaint: async function (id) {
      var body = await request("/complaints/" + encodeURIComponent(id));
      return body.complaints[0];
    },

    similar: async function (id) {
      var body = await request("/complaints/" + encodeURIComponent(id) + "/similar");
      return body.complaints || [];
    },

    comments: async function (id) {
      var body = await request("/complaints/" + encodeURIComponent(id) + "/comments");
      return body.comments || [];
    },

    addComment: async function (id, text) {
      var body = await postJson(
        "/complaints/" + encodeURIComponent(id) + "/comments",
        { body: text }
      );
      return body.comments[0];
    },

    updateComplaint: async function (id, changes) {
      var body = await patchJson("/complaints/" + encodeURIComponent(id), changes);
      return body.complaints[0];
    },

    submitComplaint: async function (description, location) {
      var body = await postJson("/complaints", {
        description: description,
        location: location || ""
      });
      return body.complaints[0];
    },

    stats: function () {
      return request("/complaints/stats");
    },

    /* ---- Shared-issue API (/api/issues): staff only, enforced server-side ----
       One row is ONE public issue carrying reportCount citizen reports, so a
       duplicated problem is neither shown nor counted several times. Merging,
       splitting and reviewing uncertain matches are administrator-only on the
       backend regardless of what the interface offers. */
    issues: function (filters) {
      return request("/issues" + buildQueryString(filters, { includeEmpty: true }));
    },

    issue: async function (id) {
      var body = await request("/issues/" + encodeURIComponent(id));
      return body.issue;
    },

    updateIssue: async function (id, changes) {
      var body = await patchJson("/issues/" + encodeURIComponent(id), changes);
      return body.issue;
    },

    mergeIssues: async function (payload) {
      var body = await postJson("/issues/merge", payload);
      return body.issue;
    },

    splitIssue: async function (id, payload) {
      var body = await postJson("/issues/" + encodeURIComponent(id) + "/split", payload);
      return body.issue;
    },

    issueReview: async function () {
      var body = await request("/issues/review");
      return body.candidates || [];
    },

    confirmIssueCandidate: async function (id, reason) {
      var body = await postJson(
        "/issues/candidates/" + encodeURIComponent(id) + "/confirm",
        { reason: reason || null }
      );
      return body.candidates || [];
    },

    rejectIssueCandidate: async function (id, reason) {
      var body = await postJson(
        "/issues/candidates/" + encodeURIComponent(id) + "/reject",
        { reason: reason || null }
      );
      return body.candidates || [];
    },

    /* Assignable officers of one department (staff directory, used by the admin
       assignment picker). Real ACTIVE rows from staff_portal.staff_users. */
    officers: async function (department) {
      var query = department ? "?" + new URLSearchParams({ department: department }) : "";
      var body = await request("/staff/officers" + query);
      return body.officers || [];
    },

    /* Notifications for the signed-in portal (citizen/officer/admin), derived
       from real complaint events and scoped server-side to this account's role.
       Read state persists per account+role in app_data.notification_reads. */
    notifications: async function () {
      var body = await request("/notifications");
      return body.notifications || [];
    },

    notificationsMarkRead: async function (ids, read) {
      var body = await postJson("/notifications/read", { ids: ids, read: read !== false });
      return body.notifications || [];
    },

    /* Super Admin management (admin sessions only; the backend enforces the
       role and returns 401 for anyone else). Every call reads/writes real rows
       in staff_portal.departments and staff_portal.staff_users. */
    adminDepartments: async function () {
      var body = await request("/admin/departments");
      return body.departments || [];
    },

    adminCreateDepartment: async function (payload) {
      var body = await postJson("/admin/departments", payload);
      return body.department;
    },

    adminUpdateDepartment: async function (code, changes) {
      var body = await patchJson("/admin/departments/" + encodeURIComponent(code), changes);
      return body.department;
    },

    adminStaff: async function (filters) {
      var body = await request("/admin/staff" + buildQueryString(filters));
      return body.staff || [];
    },

    adminCreateStaff: async function (payload) {
      var body = await postJson("/admin/staff", payload);
      return body.staff;
    },

    adminUpdateStaff: async function (id, changes) {
      var body = await patchJson("/admin/staff/" + encodeURIComponent(id), changes);
      return body.staff;
    }
  };
})();
