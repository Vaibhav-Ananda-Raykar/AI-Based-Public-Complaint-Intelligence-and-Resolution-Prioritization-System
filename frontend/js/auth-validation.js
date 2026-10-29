/* =====================================================================
   Citizen authentication pages — shared validation + demo helpers.
   Vanilla JS, no backend. Reuses window.pc (design-system.js).
   Loads AFTER design-system.js on every auth page.
   ===================================================================== */
(function () {
  "use strict";

  var auth = {};

  /* ------------------------------------------------------------------
     Validators (return null when valid, otherwise an error message)
  ------------------------------------------------------------------ */
  var EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
  var MOBILE_RE = /^[6-9]\d{9}$/;          // 10 digits, starts 6-9
  // 8+ chars, one uppercase, one lowercase, one digit
  var PASSWORD_RE = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,}$/;

  auth.required = function (value) {
    return String(value == null ? "" : value).trim() ? null : "This field is required.";
  };

  auth.email = function (value) {
    if (!String(value || "").trim()) { return "Email is required."; }
    return EMAIL_RE.test(String(value).trim()) ? null : "Enter a valid email address (e.g. name@example.com).";
  };

  auth.mobile = function (value) {
    var digits = String(value || "").replace(/[\s-]/g, "");
    if (!digits) { return "Mobile number is required."; }
    if (!/^\d+$/.test(digits)) { return "Mobile number must contain digits only."; }
    if (!MOBILE_RE.test(digits)) { return "Enter a valid 10-digit mobile number (starts with 6–9)."; }
    return null;
  };

  auth.password = function (value) {
    if (!String(value || "")) { return "Password is required."; }
    return PASSWORD_RE.test(value) ? null : "Password must be at least 8 characters and include an uppercase letter, a lowercase letter and a digit.";
  };

  auth.confirmPassword = function (password, confirm) {
    if (!String(confirm || "")) { return "Please confirm your password."; }
    return password === confirm ? null : "Passwords do not match.";
  };

  auth.checked = function (element, message) {
    return element.checked ? null : (message || "This checkbox is required.");
  };

  /* ------------------------------------------------------------------
     Error display
     <div class="pc-field"> <input data-pc-validate> <div class="pc-error"></div> </div>
  ------------------------------------------------------------------ */
  auth.setError = function (input, message) {
    var field = input.closest(".pc-field") || input.parentElement;
    var error = field.querySelector(".pc-error");
    if (message) {
      input.classList.add("pc-field-invalid");
      input.setAttribute("aria-invalid", "true");
      if (error) {
        error.textContent = message;
        error.hidden = false;
        error.setAttribute("role", "alert");
      }
      return false;
    }
    input.classList.remove("pc-field-invalid");
    input.removeAttribute("aria-invalid");
    if (error) {
      error.textContent = "";
      error.hidden = true;
    }
    return true;
  };

  /** Validates one input against its data-pc-validate rule. */
  auth.validateField = function (input) {
    var rule = input.getAttribute("data-pc-validate");
    var value = input.type === "checkbox" ? input : input.value;
    var message = null;

    switch (rule) {
      case "required":
        message = auth.required(value);
        break;
      case "email":
        message = auth.email(input.value);
        break;
      case "mobile":
        message = auth.mobile(input.value);
        break;
      case "password":
        message = auth.password(input.value);
        break;
      case "confirm":
        var password = document.getElementById(input.getAttribute("data-pc-match"));
        message = auth.confirmPassword(password ? password.value : "", input.value);
        break;
      case "terms":
        message = auth.checked(input, "You must accept the Terms of Use to register.");
        break;
      default:
        break;
    }
    return auth.setError(input, message);
  };

  /** Validates every [data-pc-validate] inside a form. Returns true if all pass. */
  auth.validateForm = function (form) {
    var allValid = true;
    var firstInvalid = null;
    form.querySelectorAll("[data-pc-validate]").forEach(function (input) {
      var ok = auth.validateField(input);
      if (!ok && !firstInvalid) { firstInvalid = input; }
      allValid = allValid && ok;
    });
    if (firstInvalid) { firstInvalid.focus(); }
    return allValid;
  };

  /** Live re-validation on blur/change after the first submit attempt. */
  auth.attachLiveValidation = function (form) {
    form.querySelectorAll("[data-pc-validate]").forEach(function (input) {
      var eventName = input.type === "checkbox" || input.tagName === "SELECT" ? "change" : "blur";
      input.addEventListener(eventName, function () {
        if (form.getAttribute("data-pc-attempted") === "true" || input.value) {
          auth.validateField(input);
        }
      });
      input.addEventListener("input", function () {
        if (input.classList.contains("pc-field-invalid")) {
          auth.validateField(input);
        }
      });
    });
  };

  /* ------------------------------------------------------------------
     Button loading state
  ------------------------------------------------------------------ */
  auth.setLoading = function (button, loading, loadingText) {
    if (loading) {
      button.dataset.pcLabel = button.innerHTML;
      button.disabled = true;
      button.innerHTML = '<span class="pc-spinner" aria-hidden="true" style="width:.9rem;height:.9rem;border-width:2px"></span> ' +
        (loadingText || "Please wait…");
    } else {
      button.disabled = false;
      if (button.dataset.pcLabel) { button.innerHTML = button.dataset.pcLabel; }
    }
  };

  /* ------------------------------------------------------------------
     Demo credentials (UI demonstration only — no real authentication)
  ------------------------------------------------------------------ */
  auth.DEMO = {
    email: "aarav.sharma@example.com",
    mobile: "9876543210",
    password: "Demo@1234"
  };

  auth.identityMatches = function (emailValue, mobileValue) {
    var email = String(emailValue || "").trim().toLowerCase();
    var mobile = String(mobileValue || "").replace(/[\s-]/g, "");
    var emailOk = email === auth.DEMO.email;
    var mobileOk = mobile === auth.DEMO.mobile;
    return emailOk || mobileOk;
  };

  window.pcAuth = auth;
})();
