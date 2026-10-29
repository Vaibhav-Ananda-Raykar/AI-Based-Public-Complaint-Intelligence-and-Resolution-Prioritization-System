(function () {
  "use strict";

  /* ------------------------------------------------------------------
     PORTAL GUARD

     Every protected page declares its portal with
     <body data-role="citizen|officer|admin">. This script:

       1. sends anonymous visitors to that portal's login page;
       2. validates the stored session (role snapshot + server /me check);
       3. on a role mismatch it does NOT move the user into another portal:
          it sends the user to the CURRENT page's login screen.

     Session storage: auth-api.js keeps one localStorage slot per portal
     (pc.auth.citizen / pc.auth.officer / pc.auth.admin), so a valid session
     survives tab switches, navigation and refreshes, and a sign-in to another
     portal in another tab cannot replace this portal's session. This page
     reads only its own portal's slot.

     The guard must also not log the user out for TRANSIENT problems: while a
     backend restart or a network blip makes /me unreachable, the stored
     session is still valid. Only the server's DEFINITIVE answers (401/403)
     revoke the session.
  ------------------------------------------------------------------ */

  if (!window.pcApi) {
    return;
  }

  /* Localized strings for the guard's own notices. Falls back to the English
     text when the i18n engine is not loaded (pc.i18n is defined by js/i18n.js). */
  function translate(key, params, fallbackText) {
    if (window.pc && pc.i18n && pc.i18n.t) {
      return pc.i18n.t(key, params, fallbackText);
    }
    return fallbackText;
  }

  /* Which portal this page belongs to. Uses the same rule as auth-api.js, so
     the guard and the session lookup can never disagree about the slot. */
  var pageRole = pcApi.portal
    ? pcApi.portal()
    : String((document.body && document.body.getAttribute("data-role")) || "").toUpperCase();

  var session = pcApi.session();

  var LOGIN_PAGE = pageRole === "ADMIN"
    ? "admin-login.html"
    : pageRole === "OFFICER"
      ? "officer-login.html"
      : "citizen-login.html";

  /* ------------------------------------------------------------------
     USER DETAILS IN THE PAGE HEADER
  ------------------------------------------------------------------ */

  /* Role and department names are catalog labels, never raw tokens: the
     backend stores ADMIN / ROAD_DEPARTMENT, the header shows the label in the
     active language ("सुपर एडमिन" / "रस्ता विभाग"). pc.deptLabel is defined by
     js/design-system.js, which is loaded before this script. */
  function departmentOrRoleLabel(user) {
    if (user.role === "ADMIN") {
      return translate("role.admin", null, "Super Admin");
    }
    if (user.role !== "OFFICER" || !user.department) {
      return "";
    }
    if (window.pc && pc.deptLabel) {
      return pc.deptLabel(user.department);
    }
    /* Fallback for a page that does not load design-system.js:
       "ROAD_DEPARTMENT" -> "Road Department". */
    return String(user.department)
      .replace(/_DEPARTMENT$/i, "")
      .replace(/_/g, " ")
      .toLowerCase()
      .replace(/\b\w/g, function (firstLetter) {
        return firstLetter.toUpperCase();
      }) + " Department";
  }

  function initialsOf(fullName) {
    var nameParts = fullName.trim().split(/\s+/);
    if (nameParts.length > 1) {
      return (nameParts[0].charAt(0) + nameParts[nameParts.length - 1].charAt(0)).toUpperCase();
    }
    return nameParts[0].slice(0, 2).toUpperCase();
  }

  function setTextEverywhere(id, selector, text) {
    var elementById = document.getElementById(id);
    if (elementById) {
      elementById.textContent = text;
    }
    document.querySelectorAll(selector).forEach(function (element) {
      element.textContent = text;
    });
  }

  /* Shows the signed-in user's name and initials wherever the page has slots
     for them (by id: #pc-user-name / #pc-user-initials, and by class:
     .pc-user-name / .pc-user-initials). Staff pages show "Name · Department",
     admins show "Name · Super Admin". */
  function fillUserSlots(user) {
    if (!user) {
      return;
    }

    var label = departmentOrRoleLabel(user);

    if (user.fullName) {
      var displayName = label ? user.fullName + " \u00b7 " + label : user.fullName;
      setTextEverywhere("pc-user-name", ".pc-user-name", displayName);
    }

    /* Department slots: sidebar labels and copy that mention the department by
       name. Static markup stays role-neutral ("your department") so a Water
       officer, a Waste officer and an admin all see correct text. */
    if (label) {
      document.querySelectorAll(".pc-user-dept").forEach(function (element) {
        element.textContent = label;
      });
      document.querySelectorAll(".pc-dept-text").forEach(function (element) {
        element.textContent = element.textContent.replace(/your department('s)?/i, label);
      });
    }

    if (user.fullName) {
      setTextEverywhere("pc-user-initials", ".pc-user-initials", initialsOf(user.fullName));
    }
  }

  /* ------------------------------------------------------------------
     STEP 1 — IS THIS PORTAL SIGNED IN?
  ------------------------------------------------------------------ */

  if (!session || !session.token) {
    /* Any session held for the OTHER portals is deliberately left untouched:
       one browser may keep all three portals signed in at once, so this is a
       sign-in here, not a logout there. Explain that instead of staying silent. */
    var otherSessions = pcApi.otherSessions ? pcApi.otherSessions() : [];
    if (otherSessions.length) {
      var otherNames = otherSessions.map(function (otherUser) {
        if (otherUser.role === "ADMIN") {
          return translate("role.admin", null, "admin");
        }
        if (otherUser.role === "OFFICER") {
          return translate("role.officer", null, "officer");
        }
        return translate("role.citizen", null, "citizen");
      }).join(" / ");

      var stillSignedInNotice = translate("messages.stillSignedInOther", { names: otherNames },
        "You are still signed in to the " + otherNames + " portal in another tab. Please sign in here as well — your other session stays active.");
      try {
        sessionStorage.setItem("pc.auth_notice", stillSignedInNotice);
      } catch (error) {
        /* storage disabled: the redirect below is still correct */
      }
    }
    window.location.href = LOGIN_PAGE;
    return;
  }

  /* ------------------------------------------------------------------
     STEP 2 — ROLE SNAPSHOT
  ------------------------------------------------------------------ */

  var storedUser = session.user;

  /* Safety net only: the session always belongs to THIS portal's slot, so a
     contradicting role means an inconsistent stored value. */
  if (storedUser && storedUser.role && storedUser.role !== pageRole) {
    pcApi.logout().finally(function () {
      var pageRoleName = pageRole.toLowerCase();
      var mismatchNotice;
      if (storedUser.role === "ADMIN") {
        mismatchNotice = translate(
          "messages.signedInAsAdmin",
          null,
          "You were signed in as an administrator. Please sign in with your department-officer account on this page."
        );
      } else if (storedUser.role === "OFFICER") {
        mismatchNotice = translate(
          "messages.previousSessionOfficer",
          { role: pageRoleName },
          "Your previous session belonged to a department officer. Please sign in with your " + pageRoleName +
            " account on this page."
        );
      } else {
        mismatchNotice = translate(
          "messages.previousSessionCitizen",
          { role: pageRoleName },
          "Your previous session belonged to a citizen account. Please sign in with your " + pageRoleName +
            " account on this page."
        );
      }
      try {
        sessionStorage.setItem("pc.auth_notice", mismatchNotice);
      } catch (error) {
        /* storage disabled: the redirect below is still correct */
      }
      window.location.href = LOGIN_PAGE;
    });
    return;
  }

  fillUserSlots(storedUser);

  /* The role/department labels are catalog lookups, so fill the slots again
     once the catalogs are ready and on every language change: a first pass
     before they load would leave the English fallback in place. */
  if (window.pc && pc.i18n && pc.i18n.onLangChange) {
    pc.i18n.onLangChange(function () {
      fillUserSlots(storedUser);
    });
  }

  /* ------------------------------------------------------------------
     STEP 3 — SERVER-SIDE VALIDATION
     An authoritative 401/403 means the session truly expired or was revoked,
     so it is revoked locally too. Any other failure (backend restarting,
     Wi-Fi blip, timeout) keeps the session: the user keeps navigating and the
     next successful API call revalidates silently. This is what stops
     "tab switch => login page".
  ------------------------------------------------------------------ */
  pcApi.me().then(function (serverUser) {
    if (serverUser && serverUser.role && serverUser.role !== pageRole) {
      /* The role changed server-side: require a fresh sign-in on this portal. */
      pcApi.logout().finally(function () {
        window.location.href = LOGIN_PAGE;
      });
      return;
    }
    fillUserSlots(serverUser);
  }).catch(function (error) {
    var status = error && error.status;
    if (status === 401 || status === 403) {
      pcApi.logout().finally(function () {
        window.location.href = LOGIN_PAGE;
      });
    }
    /* Transient failure: stay on the page with the stored identity. */
  });

  /* ------------------------------------------------------------------
     NOTIFICATIONS — one shared, database-backed wiring for ALL THREE portals
     Every portal page ships the standard bell markup, and the guard wires it
     here from the real backend (/api/notifications, derived from real complaint
     events and scoped server-side to this account's role) so the bell, its
     unread badge and its read state are identical on every page and every tab.
     Citizens see events on their own complaints, officers the work routed to
     their department (plus what is assigned to them), admins the system-wide
     queue. Read state is persisted through POST /api/notifications/read and
     therefore survives navigation, restarts and other tabs.
  ------------------------------------------------------------------ */
  var bellList = document.getElementById("nav-notification-list");
  if (pageRole && bellList) {
    var lastKnownNotifications = [];

    function applyBellData(notifications) {
      lastKnownNotifications = notifications || [];
      pc.renderNotificationDropdown(bellList, {
        source: lastKnownNotifications,
        userId: storedUser.id,
        onMark: function (notification, read) {
          persistReadState(notification.id, read);
        },
        onChange: refreshBell
      });
      pc.syncNotificationBadges(lastKnownNotifications);
      /* Page scripts (dashboard, notifications page) listen for this to keep
         their own lists and summaries in sync with the same server data. */
      try {
        window.dispatchEvent(new CustomEvent("pc:notifications-updated", {
          detail: { source: lastKnownNotifications }
        }));
      } catch (error) {
        /* very old browsers: the bell itself is still correct */
      }
    }

    function persistReadState(notificationId, read) {
      if (!notificationId) {
        return;
      }
      pcApi.notificationsMarkRead(notificationId, read)
        .then(function (notifications) {
          applyBellData(notifications);
        })
        .catch(function () {
          /* transient: the local flag has already been applied */
        });
    }

    function refreshBell() {
      pcApi.notifications()
        .then(applyBellData)
        .catch(function () {
          /* keep the last known data on a transient error */
        });
    }

    /* Notification sentences arrive from the server with the complaint data
       already embedded ("Work on CMP-0001 (...) is now in progress with the
       Road department."), so they can never match a catalog entry. They are
       re-built in the active language from their structured parts instead:
       once the catalogs arrive and again on every language change. */
    if (pc.i18n && pc.i18n.onLangChange) {
      pc.i18n.onLangChange(function () {
        applyBellData(lastKnownNotifications);
      });
    }

    refreshBell();

    /* Refresh when the tab becomes visible again, so officer/admin actions
       taken in another tab show up without a manual reload. */
    document.addEventListener("visibilitychange", function () {
      if (!document.hidden) {
        refreshBell();
      }
    });

    /* Shared "Mark all as read" control in the bell dropdown. */
    var markAllButton = document.getElementById("nav-mark-all-read");
    if (markAllButton && !markAllButton.hasAttribute("data-pc-guard-wired")) {
      markAllButton.setAttribute("data-pc-guard-wired", "1");
      markAllButton.addEventListener("click", function () {
        pcApi.notificationsMarkRead("__ALL__", true)
          .then(function (notifications) {
            applyBellData(notifications);
            var confirmation = window.pc && pc.i18n && pc.i18n.txt
              ? pc.i18n.txt("All notifications marked as read.")
              : "All notifications marked as read.";
            if (window.pc && pc.toast) {
              pc.toast(confirmation, { type: "success" });
            }
          })
          .catch(function () {
            /* transient: the next refresh retries */
          });
      });
    }
  }

  /* ------------------------------------------------------------------
     SIGN OUT
     The link is matched by destination as well as by label: after a language
     switch the label is translated, so an English-only text match would stop
     intercepting the click and leave the session open.
  ------------------------------------------------------------------ */
  document.addEventListener("click", function (event) {
    var link = event.target.closest && event.target.closest("a");
    if (!link) {
      return;
    }
    var href = link.getAttribute("href") || "";
    var linkPath = href.split("?")[0];
    var isSignOutLink =
      link.hasAttribute("data-pc-signout") ||
      /sign out|logout/i.test(link.textContent || "") ||
      linkPath === LOGIN_PAGE;

    if (!isSignOutLink) {
      return;
    }

    event.preventDefault();
    var destination = href || LOGIN_PAGE;
    pcApi.logout().finally(function () {
      window.location.href = destination;
    });
  });
})();
