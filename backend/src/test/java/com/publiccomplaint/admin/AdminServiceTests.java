package com.publiccomplaint.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.publiccomplaint.auth.AuthSessionRepository;
import com.publiccomplaint.auth.CitizenUserRepository;
import com.publiccomplaint.auth.DepartmentEntity;
import com.publiccomplaint.auth.DepartmentRepository;
import com.publiccomplaint.auth.PasswordHasher;
import com.publiccomplaint.auth.StaffUserEntity;
import com.publiccomplaint.auth.StaffUserRepository;
import com.publiccomplaint.dto.AdminDtos.DepartmentRequest;
import com.publiccomplaint.dto.AdminDtos.StaffCreateRequest;
import com.publiccomplaint.dto.AdminDtos.StaffUpdateRequest;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Validation and safety-guard checks for {@link AdminService}. Repositories are
 * mocked, so these run without MySQL; the live API is exercised separately
 * against the real database.
 */
@ExtendWith(MockitoExtension.class)
class AdminServiceTests {

    @Mock DepartmentRepository departments;
    @Mock StaffUserRepository staff;
    @Mock CitizenUserRepository citizens;
    @Mock AuthSessionRepository sessions;
    @Mock JdbcTemplate jdbc;

    private PasswordHasher hasher;
    private AdminService service;

    @BeforeEach
    void setUp() {
        hasher = new PasswordHasher();
        service = new AdminService(departments, staff, citizens, sessions, hasher, jdbc);
    }

    /* ---------------- departments ---------------- */

    @Test
    void departmentCodeMustBeAnUppercaseToken() {
        assertThatThrownBy(() -> service.createDepartment(
                new DepartmentRequest("road dept!", "Road", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("uppercase token");
        verify(departments, never()).save(any());
    }

    @Test
    void duplicateDepartmentCodeIsRejected() {
        when(departments.existsById("ROAD_DEPARTMENT")).thenReturn(true);

        assertThatThrownBy(() -> service.createDepartment(
                new DepartmentRequest("ROAD_DEPARTMENT", "Road", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already exists");
        verify(departments, never()).save(any());
    }

    @Test
    void departmentCannotBeDeactivatedWhileItHasActiveOfficers() {
        DepartmentEntity road = department("ROAD_DEPARTMENT", "Road & Infrastructure", "ACTIVE");
        when(departments.findById("ROAD_DEPARTMENT")).thenReturn(Optional.of(road));
        when(staff.countByDepartmentAndRoleAndStatus("ROAD_DEPARTMENT", "OFFICER", "ACTIVE")).thenReturn(2L);

        assertThatThrownBy(() -> service.updateDepartment("ROAD_DEPARTMENT",
                new DepartmentRequest(null, null, null, "INACTIVE")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Reassign the 2 active officer(s)");
        verify(departments, never()).save(any());
    }

    @Test
    void departmentCanBeDeactivatedWithoutActiveOfficers() {
        DepartmentEntity road = department("ROAD_DEPARTMENT", "Road & Infrastructure", "ACTIVE");
        when(departments.findById("ROAD_DEPARTMENT")).thenReturn(Optional.of(road));
        when(staff.countByDepartmentAndRoleAndStatus("ROAD_DEPARTMENT", "OFFICER", "ACTIVE")).thenReturn(0L);
        when(departments.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var dto = service.updateDepartment("ROAD_DEPARTMENT",
                new DepartmentRequest(null, null, null, "inactive"));

        assertThat(dto.status()).isEqualTo("INACTIVE");
        assertThat(dto.code()).isEqualTo("ROAD_DEPARTMENT");
    }

    @Test
    void unknownStatusIsRejected() {
        DepartmentEntity road = department("ROAD_DEPARTMENT", "Road & Infrastructure", "ACTIVE");
        when(departments.findById("ROAD_DEPARTMENT")).thenReturn(Optional.of(road));

        assertThatThrownBy(() -> service.updateDepartment("ROAD_DEPARTMENT",
                new DepartmentRequest(null, null, null, "ARCHIVED")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ACTIVE or INACTIVE");
    }

    /* ---------------- staff ---------------- */

    @Test
    void weakPasswordIsRejected() {
        assertThatThrownBy(() -> service.createStaff(new StaffCreateRequest(
                "New Officer", "new.officer@example.com", null, "weakpass",
                "OFFICER", "ROAD_DEPARTMENT", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 8 characters");
        verify(staff, never()).save(any());
    }

    @Test
    void officerMustBelongToAKnownActiveDepartment() {
        when(departments.findById("ROAD_DEPARTMENT")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createStaff(new StaffCreateRequest(
                "New Officer", "new.officer@example.com", null, "Officer@123",
                "OFFICER", "ROAD_DEPARTMENT", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown department");
        verify(staff, never()).save(any());
    }

    @Test
    void officerCreationPersistsAHashAndNeverThePlainPassword() {
        DepartmentEntity road = department("ROAD_DEPARTMENT", "Road & Infrastructure", "ACTIVE");
        when(departments.findById("ROAD_DEPARTMENT")).thenReturn(Optional.of(road));
        when(staff.findByEmailIgnoreCase("new.officer@example.com")).thenReturn(Optional.empty());
        when(citizens.existsByEmailIgnoreCase("new.officer@example.com")).thenReturn(false);
        when(staff.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var dto = service.createStaff(new StaffCreateRequest(
                "New Officer", "New.Officer@Example.com", null, "Officer@123",
                "officer", "ROAD_DEPARTMENT", "Field Officer"));

        assertThat(dto.role()).isEqualTo("OFFICER");
        assertThat(dto.status()).isEqualTo("ACTIVE");
        assertThat(dto.email()).isEqualTo("new.officer@example.com");
        org.mockito.ArgumentCaptor<StaffUserEntity> saved =
                org.mockito.ArgumentCaptor.forClass(StaffUserEntity.class);
        verify(staff).save(saved.capture());
        assertThat(saved.getValue().getPasswordHash()).isNotEqualTo("Officer@123");
        assertThat(hasher.matches("Officer@123", saved.getValue().getPasswordHash())).isTrue();
    }

    @Test
    void administratorAccountsAreNotAssignedToADepartment() {
        when(staff.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(citizens.existsByEmailIgnoreCase(anyString())).thenReturn(false);
        when(staff.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var dto = service.createStaff(new StaffCreateRequest(
                "Second Admin", "second.admin@example.com", null, "Admin@12345",
                "ADMIN", null, "System Administrator"));

        assertThat(dto.department()).isNull();
        assertThat(dto.role()).isEqualTo("ADMIN");
    }

    @Test
    void theLastActiveAdministratorCannotBeDeactivated() {
        StaffUserEntity admin = staffUser(1L, "ADMIN", null, "ACTIVE");
        when(staff.findById(1L)).thenReturn(Optional.of(admin));
        when(staff.countByRoleAndStatus("ADMIN", "ACTIVE")).thenReturn(1L);

        assertThatThrownBy(() -> service.updateStaff(1L,
                new StaffUpdateRequest(null, null, null, null, null, "INACTIVE", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("last active administrator");
        verify(staff, never()).save(any());
    }

    @Test
    void deactivatingAnOfficerRevokesTheirSessionsButKeepsTheRow() {
        StaffUserEntity officer = staffUser(3L, "OFFICER", "WATER_DEPARTMENT", "ACTIVE");
        when(staff.findById(3L)).thenReturn(Optional.of(officer));
        when(staff.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var dto = service.updateStaff(3L,
                new StaffUpdateRequest(null, null, null, null, null, "INACTIVE", null));

        assertThat(dto.status()).isEqualTo("INACTIVE");
        assertThat(dto.id()).isEqualTo(3L);
        verify(sessions).deleteByAccountIdAndAccountRole(3L, "OFFICER");
        /* No delete call exists anywhere on the service: deactivation only. */
        verify(staff, never()).deleteById(any());
        verify(staff, never()).delete(any());
    }

    @Test
    void changingAPasswordRevokesSessionsAndHashesTheNewValue() {
        StaffUserEntity officer = staffUser(4L, "OFFICER", "WASTE_DEPARTMENT", "ACTIVE");
        when(staff.findById(4L)).thenReturn(Optional.of(officer));
        when(staff.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.updateStaff(4L, new StaffUpdateRequest(null, null, null, null, null, null, "FreshPass789"));

        verify(sessions).deleteByAccountIdAndAccountRole(4L, "OFFICER");
        assertThat(hasher.matches("FreshPass789", officer.getPasswordHash())).isTrue();
    }

    @Test
    void emailAlreadyUsedByACitizenIsRejected() {
        when(staff.findByEmailIgnoreCase("taken@example.com")).thenReturn(Optional.empty());
        when(citizens.existsByEmailIgnoreCase("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.createStaff(new StaffCreateRequest(
                "Clash", "taken@example.com", null, "Officer@123",
                "OFFICER", "ROAD_DEPARTMENT", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("citizen account");
    }

    @Test
    void unknownRoleFilterIsRejected() {
        assertThatThrownBy(() -> service.listStaff("SUPERUSER", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown role filter");
    }

    /* ---------------- helpers ---------------- */

    private static DepartmentEntity department(String code, String name, String status) {
        DepartmentEntity d = new DepartmentEntity();
        d.setCode(code);
        d.setDisplayName(name);
        d.setStatus(status);
        return d;
    }

    private static StaffUserEntity staffUser(Long id, String role, String department, String status) {
        StaffUserEntity s = new StaffUserEntity();
        s.setId(id);
        s.setFullName("Staff " + id);
        s.setEmail("staff" + id + "@example.com");
        s.setRole(role);
        s.setDepartment(department);
        s.setStatus(status);
        s.setPasswordHash("hash");
        return s;
    }
}
