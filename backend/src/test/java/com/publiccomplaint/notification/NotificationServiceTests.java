package com.publiccomplaint.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.storage.ComplaintEntity;
import com.publiccomplaint.storage.ComplaintRemarkRepository;
import com.publiccomplaint.storage.ComplaintRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

/**
 * Role-scoping checks for {@link NotificationService}: each role derives from
 * its own authority boundary (citizen = own complaints, officer = own
 * department, admin = system-wide) and read receipts are stored per
 * account+role.
 */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTests {

    @Mock ComplaintRepository complaints;
    @Mock ComplaintRemarkRepository remarks;
    @Mock NotificationReadRepository reads;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(complaints, remarks, reads);
    }

    @Test
    void officerWithoutADepartmentHasNoFeed() {
        assertThat(service.listFor(officer(null)).notifications()).isEmpty();
        verifyNoInteractions(complaints);
    }

    @Test
    void officerFeedIsScopedToTheirOwnDepartment() {
        when(complaints.recentByDepartment(eq("WATER_DEPARTMENT"), any(Pageable.class)))
                .thenReturn(List.of(analyzed("CMP-0001", "WATER_DEPARTMENT")));
        when(remarks.findByComplaintIdOrderByCreatedAtAscIdAsc("CMP-0001")).thenReturn(List.of());

        var response = service.listFor(officer("Water Department"));

        assertThat(response.success()).isTrue();
        assertThat(response.notifications()).isNotEmpty();
        assertThat(response.notifications()).allSatisfy(n ->
                assertThat(n.link()).startsWith("officer-complaint-detail.html?id=CMP-"));
        verify(complaints).recentByDepartment(eq("WATER_DEPARTMENT"), any(Pageable.class));
        verify(complaints, never()).recentAll(any(Pageable.class));
    }

    @Test
    void officerDoesNotSeeAnotherDepartmentsQueue() {
        /* A road officer must never be asked for the water department's rows. */
        when(complaints.recentByDepartment(eq("ROAD_DEPARTMENT"), any(Pageable.class)))
                .thenReturn(List.of());

        assertThat(service.listFor(officer("Road Department")).notifications()).isEmpty();
        verify(complaints, never()).recentByDepartment(eq("WATER_DEPARTMENT"), any(Pageable.class));
    }

    @Test
    void adminFeedIsSystemWide() {
        when(complaints.recentAll(any(Pageable.class)))
                .thenReturn(List.of(unassigned("CMP-0005", "ROAD_DEPARTMENT")));

        var response = service.listFor(admin());

        assertThat(response.notifications()).isNotEmpty();
        assertThat(response.notifications().get(0).link()).startsWith("admin-complaint-detail.html?id=");
        verify(complaints).recentAll(any(Pageable.class));
        verify(complaints, never()).recentByDepartment(any(), any(Pageable.class));
    }

    @Test
    void citizenFeedUsesTheirOwnComplaintsOnly() {
        when(complaints.searchByUser(eq(7L), any(), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(analyzed("CMP-0009", "ROAD_DEPARTMENT"))));
        when(remarks.findByComplaintIdOrderByCreatedAtAscIdAsc("CMP-0009")).thenReturn(List.of());

        UserEntity citizen = new UserEntity();
        citizen.setId(7L);
        citizen.setRole("CITIZEN");
        var response = service.listFor(citizen);

        assertThat(response.notifications()).isNotEmpty();
        assertThat(response.notifications().get(0).link())
                .startsWith("citizen-complaint-detail.html?id=CMP-");
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(complaints).searchByUser(eq(7L), any(), any(), any(), any(), any(), page.capture());
        /* The citizen feed is bounded, exactly like the staff feeds. */
        assertThat(page.getValue().getPageSize()).isLessThanOrEqualTo(100);
        verify(complaints, never()).recentAll(any(Pageable.class));
    }

    @Test
    void markReadStoresTheReceiptUnderTheSendingRole() {
        service.markRead(officerWithId(9L, "Water Department"), "officer-queued:CMP-0001", true);

        ArgumentCaptor<NotificationReadEntity> saved = ArgumentCaptor.forClass(NotificationReadEntity.class);
        verify(reads).save(saved.capture());
        assertThat(saved.getValue().getId().getAccountId()).isEqualTo(9L);
        assertThat(saved.getValue().getId().getAccountRole()).isEqualTo("OFFICER");
        assertThat(saved.getValue().getId().getNotificationId()).isEqualTo("officer-queued:CMP-0001");
    }

    @Test
    void anExistingReceiptIsNotWrittenTwice() {
        when(reads.existsById(any())).thenReturn(true);

        service.markRead(officerWithId(9L, "Water Department"), "officer-queued:CMP-0001", true);

        verify(reads, never()).save(any());
    }

    @Test
    void markAllReadDerivesTheRoleFeedAndWritesOneReceiptPerItem() {
        when(complaints.recentAll(any(Pageable.class)))
                .thenReturn(List.of(unassigned("CMP-0005", "ROAD_DEPARTMENT")));

        service.markRead(admin(), "__ALL__", true);

        verify(reads, atLeastOnce()).save(any());
        verify(reads, never()).deleteAllForAccount(any(), any());
    }

    @Test
    void markAllReadForAnOfficerUsesTheirDepartmentScope() {
        /* Regression: deriving from the account id alone produced an empty feed
           for officers, so "mark all read" silently persisted nothing. */
        when(complaints.recentByDepartment(eq("WATER_DEPARTMENT"), any(Pageable.class)))
                .thenReturn(List.of(analyzed("CMP-0001", "WATER_DEPARTMENT")));
        when(remarks.findByComplaintIdOrderByCreatedAtAscIdAsc("CMP-0001")).thenReturn(List.of());

        service.markRead(officerWithId(9L, "Water Department"), "__ALL__", true);

        verify(complaints).recentByDepartment(eq("WATER_DEPARTMENT"), any(Pageable.class));
        verify(reads, atLeastOnce()).save(any());
    }

    @Test
    void clearingAllReceiptsUsesTheSendingRole() {
        UserEntity citizen = new UserEntity();
        citizen.setId(4L);
        citizen.setRole("CITIZEN");

        service.markRead(citizen, "__ALL__", false);

        verify(reads).deleteAllForAccount(4L, "CITIZEN");
        verify(reads, never()).save(any());
    }

    @Test
    void canonicalDepartmentKeepsUnderscoreTokensAndSuffixesBareNames() {
        assertThat(NotificationService.canonicalDepartment("General Administration"))
                .isEqualTo("GENERAL_ADMINISTRATION");
        assertThat(NotificationService.canonicalDepartment("GENERAL_ADMINISTRATION"))
                .isEqualTo("GENERAL_ADMINISTRATION");
        assertThat(NotificationService.canonicalDepartment("Water")).isEqualTo("WATER_DEPARTMENT");
        assertThat(NotificationService.canonicalDepartment("  ")).isNull();
    }

    /* ---------------- helpers ---------------- */

    private static UserEntity officer(String department) {
        UserEntity u = new UserEntity();
        u.setId(42L);
        u.setFullName("Officer");
        u.setEmail("officer@example.com");
        u.setRole("OFFICER");
        u.setDepartment(department);
        u.setStatus("ACTIVE");
        return u;
    }

    private static UserEntity officerWithId(Long id, String department) {
        UserEntity u = officer(department);
        u.setId(id);
        return u;
    }

    private static UserEntity admin() {
        UserEntity u = new UserEntity();
        u.setId(1L);
        u.setFullName("Admin");
        u.setEmail("admin@example.com");
        u.setRole("ADMIN");
        u.setStatus("ACTIVE");
        return u;
    }

    private static ComplaintEntity analyzed(String id, String department) {
        ComplaintEntity e = new ComplaintEntity();
        e.setId(id);
        e.setDescription("A pothole has formed near the college gate.");
        e.setDepartment(department);
        e.setStatus("ANALYZED");
        e.setCategory("ROAD");
        e.setPriorityLevel("HIGH");
        e.setCreatedAt(LocalDateTime.now().minusDays(1));
        e.setUpdatedAt(LocalDateTime.now());
        e.setAnalyzedAt(LocalDateTime.now());
        return e;
    }

    private static ComplaintEntity unassigned(String id, String department) {
        ComplaintEntity e = analyzed(id, department);
        e.setAssignedOfficerId(null);
        return e;
    }
}
