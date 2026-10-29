package com.publiccomplaint.auth;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * SMTP-backed password-reset delivery, configured entirely from the environment
 * so no credential ever lives in the repository (docs/07_PROJECT_RULES.md
 * rule 15).
 *
 * <p>Environment variables:
 * <ul>
 *   <li>{@code APP_SMTP_HOST} — SMTP host; delivery stays disabled when unset.</li>
 *   <li>{@code APP_SMTP_PORT} — port, default {@code 587}.</li>
 *   <li>{@code APP_SMTP_USERNAME} / {@code APP_SMTP_PASSWORD} — credentials, if the server needs them.</li>
 *   <li>{@code APP_SMTP_STARTTLS} — {@code true} (default) to require STARTTLS on the connection.</li>
 *   <li>{@code APP_MAIL_FROM} — From address, default {@code no-reply@localhost}.</li>
 * </ul>
 *
 * <p>The reset link is built from {@code app.reset.base-url}
 * ({@code APP_RESET_BASE_URL}) and points at the citizen reset page. Sending is
 * best-effort: a failure is logged as a warning without the token, and the
 * local token flow remains available to the operator.</p>
 */
@Component
public class SmtpPasswordResetNotifier implements PasswordResetNotifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(SmtpPasswordResetNotifier.class);

    private final String baseUrl;
    private final String from;
    private final long otpTtlSeconds;
    private final JavaMailSenderImpl sender;

    /**
     * Constructor used by tests, with the documented defaults for the code
     * lifetime (the same 5 minutes the service and the interface text use).
     */
    public SmtpPasswordResetNotifier(String baseUrl, String from) {
        this(baseUrl, from, 300);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SmtpPasswordResetNotifier(
            @Value("${app.reset.base-url:http://localhost:50062}") String baseUrl,
            @Value("${app.mail.from:no-reply@localhost}") String from,
            @Value("${app.reset.otp.ttl-seconds:300}") long otpTtlSeconds) {
        this.baseUrl = baseUrl;
        this.from = from;
        this.otpTtlSeconds = otpTtlSeconds;
        this.sender = buildSender();
    }

    private static JavaMailSenderImpl buildSender() {
        String host = env("APP_SMTP_HOST");
        if (host == null) {
            return null;
        }
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost(host);
        mail.setPort(parseInt(env("APP_SMTP_PORT"), 587));
        String username = env("APP_SMTP_USERNAME");
        if (username != null) {
            mail.setUsername(username);
            mail.setPassword(envOrEmpty("APP_SMTP_PASSWORD"));
        }
        mail.setDefaultEncoding("UTF-8");
        Properties props = mail.getJavaMailProperties();
        props.put("mail.smtp.auth", username != null ? "true" : "false");
        if (isTrue(env("APP_SMTP_STARTTLS"), true)) {
            props.put("mail.smtp.starttls.enable", "true");
            props.put("mail.smtp.starttls.required", "true");
        }
        /* Bounded timeouts: a slow mail server must not hold a request open. */
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        return mail;
    }

    @PostConstruct
    void logConfiguration() {
        LOGGER.info("Password-reset email delivery is {}.", isConfigured()
                ? "configured (host " + sender.getHost() + ":" + sender.getPort() + ")"
                : "not configured — the local one-time reset token flow is in use");
    }

    @Override
    public boolean isConfigured() {
        return sender != null;
    }

    @Override
    public boolean sendResetToken(String email, String resetToken) {
        if (!isConfigured() || email == null || email.isBlank() || resetToken == null) {
            return false;
        }
        try {
            /* The link carries NO credential: the token is delivered as text to
               paste into the reset form (the page has a paste field and never
               reads a query parameter), so no URL — email link, address bar or
               browser history — ever contains a reset token. */
            String link = baseUrl.replaceAll("/+$", "") + "/citizen-reset-password.html";
            var message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(email);
            helper.setSubject("Reset your Public Complaint Portal password");
            helper.setText("A password reset was requested for this address.\n\n"
                    + "Your one-time reset token (single use, valid for 15 minutes):\n\n    "
                    + resetToken + "\n\n"
                    + "Open the reset page and paste it there:\n" + link
                    + "\n\nIf you did not request this, you can ignore this email.");
            sender.send(message);
            LOGGER.info("Password-reset email sent to the account holder.");
            /* Only the provider's acceptance counts as a delivery. */
            return true;
        } catch (Exception e) {
            /* Never log or echo the token; never fail the caller. The caller
               reports the failure to every requester during its window rather
               than claiming a link was sent. */
            LOGGER.warn("Password-reset email could not be sent ({}). The reset token remains valid for 15 minutes.",
                    e.getMessage());
            return false;
        }
    }

    /**
     * Sends the short numeric recovery code. Returns {@code false} (never
     * throws) when no transport is configured or the send failed, so the caller
     * can avoid claiming a delivery that did not happen.
     */
    @Override
    public boolean sendResetOtp(String email, String otp) {
        if (!isConfigured() || email == null || email.isBlank() || otp == null || otp.isBlank()) {
            return false;
        }
        try {
            var message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(email);
            helper.setSubject("Your Public Complaint Portal password reset code");
            helper.setText("Your password reset code is:\n\n    " + otp + "\n\n"
                    + "Enter it on the reset page. It expires in " + (otpTtlSeconds / 60)
                    + " minutes and can be used once.\n\n"
                    + "If you did not request this, you can ignore this email.");
            sender.send(message);
            LOGGER.info("Password-recovery code sent to the account holder.");
            return true;
        } catch (Exception e) {
            /* Never log the code; the caller decides what the user is told. */
            LOGGER.warn("Password-recovery code could not be sent ({}).", e.getMessage());
            return false;
        }
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String envOrEmpty(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value;
    }

    private static int parseInt(String value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean isTrue(String value, boolean fallback) {
        return value == null ? fallback : !"false".equalsIgnoreCase(value);
    }
}
