package com.publiccomplaint.notification;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Read receipt for one derived notification, persisted in
 * {@code app_data.notification_reads}. Notifications themselves are not
 * stored as rows — they are derived from real complaint events (submission,
 * AI analysis, status changes, resolutions, department remarks) — so the only
 * per-user state to persist is which notifications the user has read. Read
 * state therefore survives page navigation, browser restarts and server
 * restarts, and marking a notification read updates the database.
 */
@Entity
@Table(name = "notification_reads", catalog = "app_data")
public class NotificationReadEntity {

    @EmbeddedId
    private Pk id;

    @Column(name = "read_at", nullable = false)
    private LocalDateTime readAt;

    @PrePersist void prePersist() { if (readAt == null) readAt = LocalDateTime.now(); }

    /** Composite key: the account plus the derived notification id. */
    @Embeddable
    public static class Pk implements Serializable {

        @Column(name = "account_id", nullable = false)
        private Long accountId;

        /** CITIZEN | OFFICER | ADMIN — matches the session role snapshot. */
        @Column(name = "account_role", nullable = false, length = 24)
        private String accountRole;

        /** Derived notification id, e.g. "submitted:CMP-0004", "status:CMP-0002:IN_PROGRESS". */
        @Column(name = "notification_id", nullable = false, length = 100)
        private String notificationId;

        public Pk() { }
        public Pk(Long accountId, String accountRole, String notificationId) {
            this.accountId = accountId;
            this.accountRole = accountRole;
            this.notificationId = notificationId;
        }

        public Long getAccountId() { return accountId; }
        public void setAccountId(Long v) { accountId = v; }
        public String getAccountRole() { return accountRole; }
        public void setAccountRole(String v) { accountRole = v; }
        public String getNotificationId() { return notificationId; }
        public void setNotificationId(String v) { notificationId = v; }

        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Pk)) return false;
            Pk pk = (Pk) o;
            return java.util.Objects.equals(accountId, pk.accountId)
                    && java.util.Objects.equals(accountRole, pk.accountRole)
                    && java.util.Objects.equals(notificationId, pk.notificationId);
        }
        @Override public int hashCode() { return java.util.Objects.hash(accountId, accountRole, notificationId); }
    }

    public Pk getId() { return id; }
    public void setId(Pk v) { id = v; }
    public LocalDateTime getReadAt() { return readAt; }
    public void setReadAt(LocalDateTime v) { readAt = v; }
}
