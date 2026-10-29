package com.publiccomplaint.notification;

import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.AuthToken;
import com.publiccomplaint.api.UnauthorizedAccessException;
import org.springframework.web.bind.annotation.*;

/**
 * Notification API for all three portals. Notifications are derived from real
 * complaint events (see {@link NotificationService}); every endpoint requires an
 * authenticated session and scopes the result to that account and role, so a
 * citizen only sees their own complaints, an officer only their department's
 * work, and an admin the system-wide queue. Read receipts are stored per
 * account+role in {@code app_data.notification_reads}.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService service;
    private final AuthService auth;

    public NotificationController(NotificationService service, AuthService auth) {
        this.service = service;
        this.auth = auth;
    }

    /** GET /api/notifications — the signed-in account's notifications, newest first. */
    @GetMapping
    public NotificationService.NotificationListResponse list(
            @RequestHeader(value = "Authorization", required = false) String header) {
        return service.listFor(user(header));
    }

    /** POST /api/notifications/read — persist read state for one id, several ids ("a,b") or __ALL__. */
    @PostMapping("/read")
    public NotificationService.NotificationListResponse markRead(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody MarkReadRequest request) {
        AccountPrincipal user = user(header);
        if (request == null) {
            throw new IllegalArgumentException("Notification ids are required.");
        }
        service.markRead(user, request.ids(), request.read());
        return service.listFor(user);
    }

    private AccountPrincipal user(String header) {
        AccountPrincipal u = auth.authenticate(AuthToken.fromAuthorizationHeader(header));
        if (u == null) {
            throw new UnauthorizedAccessException("Authentication required.");
        }
        return u;
    }

    /** Request body for POST /api/notifications/read. */
    public record MarkReadRequest(String ids, boolean read) {
    }
}
