package com.publiccomplaint.notification;

import com.publiccomplaint.auth.AccountPrincipal;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRemarkEntity;
import com.publiccomplaint.storage.ComplaintRemarkRepository;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

/**
 * Derives notifications from REAL complaint events already stored in
 * {@code app_data}: submission, AI analysis, routing, assignment, status
 * changes, resolutions and department remarks. No notification rows are
 * invented and no demo data is involved — every item traces back to a stored
 * complaint, remark or resolution, so the list is always consistent with the
 * database and identical on every page and after every restart.
 *
 * <p>All three roles are served from the same derivation:
 * <ul>
 *   <li><b>Citizen</b> — events on the complaints they filed.</li>
 *   <li><b>Officer</b> — events on complaints routed to their own department,
 *       plus work assigned to them personally.</li>
 *   <li><b>Admin</b> — the system-wide review queue: new submissions awaiting
 *       routing, review-required items, assignments and resolutions.</li>
 * </ul>
 * Every list is scoped to the signed-in account by the controller, so one user
 * can never read another user's notifications.</p>
 *
 * <p>The only per-user state kept in the database is the read receipt
 * ({@code app_data.notification_reads}, keyed by account + role + notification
 * id); unread counts are therefore synchronized across tabs, pages and server
 * restarts. Feeds are bounded to the most recently updated complaints so the
 * list cannot grow without limit.</p>
 */
@Service
public class NotificationService {

    /** How many recent complaints one feed derives from (keeps lists bounded). */
    private static final int FEED_LIMIT = 100;

    /** One derived notification item in the frontend shape. */
    public record NotificationDto(
            String id,
            String type,
            String title,
            String body,
            String time,
            boolean unread,
            String link) {
    }

    public record NotificationListResponse(
            boolean success,
            String message,
            List<NotificationDto> notifications) {
    }

    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a");

    private final ComplaintRepository complaints;
    private final ComplaintRemarkRepository remarks;
    private final NotificationReadRepository reads;

    public NotificationService(ComplaintRepository complaints, ComplaintRemarkRepository remarks,
                               NotificationReadRepository reads) {
        this.complaints = complaints;
        this.remarks = remarks;
        this.reads = reads;
    }

    /* ------------------------------------------------------------------
       Entry points
       ------------------------------------------------------------------ */

    /** All notifications for the signed-in account, newest first, read state applied. */
    public NotificationListResponse listFor(AccountPrincipal user) {
        return new NotificationListResponse(true, "Notifications retrieved successfully.", derive(user));
    }

    /** Backwards-compatible citizen entry point. */
    public NotificationListResponse listForCitizen(Long accountId) {
        return new NotificationListResponse(true, "Notifications retrieved successfully.",
                deriveForCitizen(accountId));
    }

    /**
     * Marks (or clears) derived notifications for one signed-in account.
     *
     * <p>"All" derives the feed through the same role-scoped path as the list
     * endpoint — which is why it needs the whole principal, not just an id: an
     * officer's feed is scoped by their department, so deriving from the id
     * alone would produce an empty list and silently write no receipts.</p>
     */
    public void markRead(AccountPrincipal user, String ids, boolean read) {
        if (user == null || user.getId() == null || user.getRole() == null) {
            return;
        }
        Long accountId = user.getId();
        String role = user.getRole();
        if (ids == null || ids.isBlank() || "__ALL__".equals(ids)) {
            if (read) {
                for (NotificationDto dto : derive(user)) {
                    insertReceipt(accountId, role, dto.id());
                }
            } else {
                reads.deleteAllForAccount(accountId, role);
            }
            return;
        }
        for (String id : ids.split(",")) {
            String nid = id.trim();
            if (nid.isEmpty()) {
                continue;
            }
            if (read) {
                insertReceipt(accountId, role, nid);
            } else {
                reads.deleteById(new NotificationReadEntity.Pk(accountId, role, nid));
            }
        }
    }

    /* ------------------------------------------------------------------
       Derivation
       ------------------------------------------------------------------ */

    private List<NotificationDto> derive(AccountPrincipal user) {
        if (user == null || user.getRole() == null) {
            return List.of();
        }
        return switch (user.getRole()) {
            case "CITIZEN" -> deriveForCitizen(user.getId());
            case "OFFICER" -> deriveForOfficer(user.getId(), user.getDepartment());
            case "ADMIN" -> deriveForAdmin(user.getId());
            default -> List.of();
        };
    }

    private List<NotificationDto> deriveForCitizen(Long accountId) {
        Set<String> readIds = readIds(accountId, "CITIZEN");
        List<NotificationDto> items = new ArrayList<>();
        String link = "citizen-complaint-detail.html?id=";
        /* Bounded like the staff feeds: a citizen with a long history must not
           force the whole history to be read (and re-derived) on every poll. */
        for (ComplaintEntity e : complaints.searchByUser(accountId, null, null, null, null, null,
                PageRequest.of(0, FEED_LIMIT, Sort.by(Sort.Direction.DESC, "createdAt")))) {
            derive(e, readIds, items, link);
        }
        return sortNewestFirst(items);
    }

    /**
     * Officer feed: complaints routed to the officer's own department, plus the
     * items assigned to that officer personally. An officer with no department
     * has no scope, so the feed is empty rather than system-wide.
     */
    private List<NotificationDto> deriveForOfficer(Long accountId, String department) {
        String own = canonicalDepartment(department);
        if (own == null) {
            return List.of();
        }
        Set<String> readIds = readIds(accountId, "OFFICER");
        List<NotificationDto> items = new ArrayList<>();
        String link = "officer-complaint-detail.html?id=";
        for (ComplaintEntity e : complaints.recentByDepartment(own, PageRequest.of(0, FEED_LIMIT))) {
            String cid = e.getId();
            String label = shortDescription(e.getDescription());
            String status = upper(e.getStatus());

            if (Objects.equals(e.getAssignedOfficerId(), accountId)) {
                items.add(item("officer-assigned:" + cid, "new_assigned",
                        "Complaint assigned to you",
                        cid + " (" + label + "): This complaint is assigned to you. Review it and update its status.",
                        e.getAssignedAt() != null ? e.getAssignedAt() : e.getUpdatedAt(), readIds, link + cid));
            } else if (e.getAssignedOfficerId() == null
                    && ("OPEN".equals(status) || "ANALYZED".equals(status) || "SUBMITTED".equals(status))) {
                items.add(item("officer-queued:" + cid, "submitted",
                        "New complaint in your department",
                        cid + " (" + label + ") completed AI analysis and entered your queue.",
                        e.getAnalyzedAt() != null ? e.getAnalyzedAt() : e.getUpdatedAt(), readIds, link + cid));
            }

            if ("REVIEW_REQUIRED".equals(status)) {
                items.add(item("officer-review:" + cid, "review", "Review required",
                        cid + " is waiting for your review \u2014 accept the AI classification or update it.",
                        e.getUpdatedAt(), readIds, link + cid));
            } else if (!Objects.equals(e.getAssignedOfficerId(), accountId)
                    && status != null && !"OPEN".equals(status) && !"ANALYZED".equals(status)
                    && !"SUBMITTED".equals(status) && !"ASSIGNED".equals(status)
                    && !"REVIEW_REQUIRED".equals(status)) {
                items.add(item("officer-status:" + cid + ":" + status, "status_change",
                        statusTitle(status),
                        cid + " (" + label + ") is now " + status + ".",
                        e.getUpdatedAt(), readIds, link + cid));
            }

            if (e.getResolutionText() != null && !e.getResolutionText().isBlank()) {
                items.add(item("officer-resolution:" + cid, "resolved", "Resolution recorded",
                        "A resolution was recorded on " + cid + " (" + label + ").",
                        e.getResolutionAt() != null ? e.getResolutionAt() : e.getUpdatedAt(),
                        readIds, link + cid));
            }
            for (ComplaintRemarkEntity remark : remarks.findByComplaintIdOrderByCreatedAtAscIdAsc(cid)) {
                items.add(item("officer-remark:" + cid + ":" + remark.getId(), "comment",
                        "Department update recorded",
                        (remark.getAuthorName() == null ? "A colleague" : remark.getAuthorName())
                                + " posted an update on " + cid + " (" + label + ").",
                        remark.getCreatedAt(), readIds, link + cid));
            }
        }
        return sortNewestFirst(items);
    }

    /** Admin feed: the system-wide queue across every department. */
    private List<NotificationDto> deriveForAdmin(Long accountId) {
        Set<String> readIds = readIds(accountId, "ADMIN");
        List<NotificationDto> items = new ArrayList<>();
        String link = "admin-complaint-detail.html?id=";
        for (ComplaintEntity e : complaints.recentAll(PageRequest.of(0, FEED_LIMIT))) {
            String cid = e.getId();
            String label = shortDescription(e.getDescription());
            String status = upper(e.getStatus());
            String department = e.getDepartment();

            if (e.getAssignedOfficerId() == null
                    && ("OPEN".equals(status) || "ANALYZED".equals(status) || "SUBMITTED".equals(status))) {
                items.add(item("admin-triage:" + cid, "review", "Complaint awaiting assignment",
                        cid + " (" + label + "): This complaint needs a department assignment.",
                        e.getUpdatedAt(), readIds, link + cid));
            }
            if ("REVIEW_REQUIRED".equals(status)) {
                items.add(item("admin-review:" + cid, "review", "Review required",
                        cid + " is waiting for your review \u2014 accept the AI classification or update it.",
                        e.getUpdatedAt(), readIds, link + cid));
            }
            if (e.getAssignedOfficerName() != null && department != null) {
                items.add(item("admin-assigned:" + cid, "assigned", "Complaint assigned",
                        cid + " (" + label + ") was assigned to the " + department + ".",
                        e.getAssignedAt() != null ? e.getAssignedAt() : e.getUpdatedAt(), readIds, link + cid));
            }
            if ("RESOLVED".equals(status) || "CLOSED".equals(status)) {
                items.add(item("admin-resolved:" + cid + ":" + status, "resolved", "Complaint resolved",
                        cid + " (" + label + ") has been resolved.",
                        e.getUpdatedAt(), readIds, link + cid));
            } else if (e.getResolutionText() != null && !e.getResolutionText().isBlank()) {
                items.add(item("admin-resolution:" + cid, "resolved", "Resolution recorded",
                        "A resolution was recorded on " + cid + " (" + label + ").",
                        e.getResolutionAt() != null ? e.getResolutionAt() : e.getUpdatedAt(),
                        readIds, link + cid));
            }
        }
        return sortNewestFirst(items);
    }

    /** Citizen-facing derivation (unchanged contract, extracted for reuse). */
    private void derive(ComplaintEntity e, Set<String> readIds, List<NotificationDto> items, String link) {
        String cid = e.getId();
        String label = shortDescription(e.getDescription());
        LocalDateTime submitted = e.getCreatedAt();

        /* 1. Submission receipt — always present. */
        items.add(item("submitted:" + cid, "submitted", "Complaint submitted",
                "We received " + cid + " (" + label + "). AI analysis is running \u2014 you will be notified when it is routed.",
                submitted, readIds, link + cid));

        /* 2. AI analysis completed — when the complaint has a category. */
        if (e.getCategory() != null) {
            items.add(item("analyzed:" + cid, "analyzed", "AI analysis completed",
                    cid + " (" + label + ") was analyzed as " + pretty(e.getCategory())
                            + (e.getPriorityLevel() != null ? " with " + pretty(e.getPriorityLevel()).toLowerCase() + " priority." : "."),
                    e.getAnalyzedAt() != null ? e.getAnalyzedAt() : e.getUpdatedAt(),
                    readIds, link + cid));
        }

        /* 3. Status transitions beyond the initial submission/analysis state. */
        String status = e.getStatus();
        if (status != null && !"OPEN".equalsIgnoreCase(status) && !"ANALYZED".equalsIgnoreCase(status)) {
            String type = switch (status.toUpperCase()) {
                case "RESOLVED", "CLOSED" -> "resolved";
                case "IN_PROGRESS" -> "in_progress";
                case "REJECTED" -> "rejected";
                default -> "status_change";
            };
            String title = switch (type) {
                case "resolved" -> "Complaint resolved";
                case "in_progress" -> "Work has started";
                case "rejected" -> "Complaint not accepted";
                default -> "Complaint status changed";
            };
            String body = switch (type) {
                case "resolved" -> cid + " (" + label + ") has been resolved.";
                case "in_progress" -> "Work on " + cid + " (" + label + ") is now in progress"
                        + (e.getDepartment() != null ? " with the " + pretty(e.getDepartment()) + "." : ".");
                case "rejected" -> cid + " (" + label + ") was not accepted as a municipal service request.";
                default -> cid + " (" + label + ") moved to " + pretty(status)
                        + (e.getDepartment() != null ? " and is with the " + pretty(e.getDepartment()) + "." : ".");
            };
            items.add(item("status:" + cid + ":" + status.toUpperCase(), type, title, body,
                    e.getUpdatedAt(), readIds, link + cid));
        }

        /* 4. Resolution note (when present and not already covered by the status item). */
        if (e.getResolutionText() != null && !e.getResolutionText().isBlank()
                && (status == null || !"RESOLVED".equalsIgnoreCase(status))) {
            items.add(item("resolution:" + cid, "resolved", "Resolution recorded",
                    "A resolution was recorded on " + cid + " (" + label + ").",
                    e.getResolutionAt() != null ? e.getResolutionAt() : e.getUpdatedAt(),
                    readIds, link + cid));
        }

        /* 5. Department remarks — real events by real staff (author_name on the row). */
        for (ComplaintRemarkEntity remark : remarks.findByComplaintIdOrderByCreatedAtAscIdAsc(cid)) {
            items.add(item("remark:" + cid + ":" + remark.getId(), "comment", "Update from the department",
                    (remark.getAuthorName() == null ? "The department" : remark.getAuthorName())
                            + " posted an update on " + cid + " (" + label + ").",
                    remark.getCreatedAt(), readIds, link + cid));
        }
    }

    /* ------------------------------------------------------------------
       Shared helpers
       ------------------------------------------------------------------ */

    private NotificationDto item(String id, String type, String title, String body,
                                 LocalDateTime when, Set<String> readIds, String link) {
        String time = when != null ? DISPLAY.format(when) : "";
        return new NotificationDto(id, type, title, body, time, !readIds.contains(id), link);
    }

    private List<NotificationDto> sortNewestFirst(List<NotificationDto> items) {
        items.sort(Comparator.comparing((NotificationDto n) -> parseTime(n.time())).reversed());
        return items;
    }

    private void insertReceipt(Long accountId, String role, String notificationId) {
        NotificationReadEntity.Pk pk = new NotificationReadEntity.Pk(accountId, role, notificationId);
        if (!reads.existsById(pk)) {
            NotificationReadEntity receipt = new NotificationReadEntity();
            receipt.setId(pk);
            reads.save(receipt);
        }
    }

    private Set<String> readIds(Long accountId, String role) {
        Set<String> ids = new HashSet<>();
        for (NotificationReadEntity r : reads.findAllForAccount(accountId, role)) {
            ids.add(r.getId().getNotificationId());
        }
        return ids;
    }

    private static String statusTitle(String status) {
        return switch (status) {
            case "IN_PROGRESS" -> "Work has started";
            case "REJECTED" -> "Complaint not accepted";
            default -> "Complaint status changed";
        };
    }

    private static String upper(String value) {
        return value == null ? null : value.toUpperCase();
    }

    private static String shortDescription(String description) {
        if (description == null) return "your complaint";
        String flat = description.replaceAll("\\s+", " ").trim();
        return flat.length() > 40 ? flat.substring(0, 40) + "..." : flat;
    }

    private static String pretty(String token) {
        String s = (token == null ? "" : token).replace('_', ' ').toLowerCase();
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Canonical department token: a bare name gains the _DEPARTMENT suffix and
     *  an existing underscore token (e.g. GENERAL_ADMINISTRATION) is preserved. */
    static String canonicalDepartment(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String canonical = value.trim().toUpperCase()
                .replaceAll("\\s+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return canonical.contains("_") ? canonical : canonical + "_DEPARTMENT";
    }

    private static LocalDateTime parseTime(String display) {
        try {
            return LocalDateTime.parse(display, DISPLAY);
        } catch (Exception e) {
            return LocalDateTime.MIN;
        }
    }
}
