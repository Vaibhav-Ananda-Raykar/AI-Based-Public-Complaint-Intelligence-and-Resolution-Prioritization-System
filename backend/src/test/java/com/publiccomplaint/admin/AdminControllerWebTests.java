package com.publiccomplaint.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.publiccomplaint.auth.AuthService;
import com.publiccomplaint.auth.UserEntity;
import com.publiccomplaint.dto.AdminDtos.DepartmentDto;
import com.publiccomplaint.dto.AdminDtos.StaffDto;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Web-layer checks for {@code /api/admin}: role-based authorization and the
 * shared response shapes. {@link AdminService} and {@link AuthService} are
 * mocked, so no MySQL is required.
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false"
})
@AutoConfigureMockMvc
class AdminControllerWebTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminService adminService;

    @MockitoBean
    private AuthService auth;

    private void signedInAs(String role) {
        UserEntity u = new UserEntity();
        u.setId(1L);
        u.setFullName("Test " + role);
        u.setEmail("test@example.com");
        u.setRole(role);
        u.setStatus("ACTIVE");
        when(auth.authenticate(anyString())).thenReturn(u);
    }

    private static DepartmentDto department() {
        return new DepartmentDto("ROAD_DEPARTMENT", "Road & Infrastructure", "Potholes and footpaths",
                "ACTIVE", 2, 3, 7);
    }

    private static StaffDto staff() {
        return new StaffDto(3L, "R. Menon", "r.menon@waterdept.example.com", null, "OFFICER",
                "WATER_DEPARTMENT", "Water & Sewerage", "Field Officer", "ACTIVE",
                "2026-01-01T09:00:00", "2026-01-02T09:00:00", 1, 4);
    }

    @Test
    void adminCanListDepartments() throws Exception {
        when(adminService.listDepartments()).thenReturn(List.of(department()));

        signedInAs("ADMIN");
        mockMvc.perform(get("/api/admin/departments").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.departments[0].code").value("ROAD_DEPARTMENT"))
                .andExpect(jsonPath("$.departments[0].officerCount").value(2));
    }

    @Test
    void citizenCannotReachAdminEndpoints() throws Exception {
        signedInAs("CITIZEN");
        mockMvc.perform(get("/api/admin/departments").header("Authorization", "Bearer test"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void officerCannotReachAdminEndpoints() throws Exception {
        signedInAs("OFFICER");
        mockMvc.perform(get("/api/admin/staff").header("Authorization", "Bearer test"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        when(auth.authenticate(any())).thenReturn(null);
        mockMvc.perform(get("/api/admin/departments"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminCanCreateADepartment() throws Exception {
        when(adminService.createDepartment(any())).thenReturn(department());

        signedInAs("ADMIN");
        mockMvc.perform(post("/api/admin/departments")
                        .header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"code\":\"ROAD_DEPARTMENT\",\"displayName\":\"Road & Infrastructure\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.department.code").value("ROAD_DEPARTMENT"));
    }

    @Test
    void adminValidationFailureIs400() throws Exception {
        when(adminService.createDepartment(any()))
                .thenThrow(new IllegalArgumentException("Department code must be an uppercase token."));

        signedInAs("ADMIN");
        mockMvc.perform(post("/api/admin/departments")
                        .header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"code\":\"bad code\",\"displayName\":\"Bad\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Department code must be an uppercase token."));
    }

    @Test
    void adminCanListAndCreateStaff() throws Exception {
        when(adminService.listStaff(any(), any(), any(), any())).thenReturn(List.of(staff()));
        when(adminService.createStaff(any())).thenReturn(staff());

        signedInAs("ADMIN");
        mockMvc.perform(get("/api/admin/staff?role=OFFICER").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.staff[0].email").value("r.menon@waterdept.example.com"))
                .andExpect(jsonPath("$.staff[0].departmentLabel").value("Water & Sewerage"));

        mockMvc.perform(post("/api/admin/staff")
                        .header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"fullName\":\"R. Menon\",\"email\":\"r.menon@waterdept.example.com\","
                                + "\"password\":\"Officer@123\",\"role\":\"OFFICER\",\"department\":\"WATER_DEPARTMENT\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.staff.id").value(3));
    }

    @Test
    void adminCanPatchStaff() throws Exception {
        when(adminService.updateStaff(eq(3L), any())).thenReturn(staff());

        signedInAs("ADMIN");
        mockMvc.perform(patch("/api/admin/staff/3")
                        .header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void staffResponsesNeverExposeCredentials() throws Exception {
        when(adminService.listStaff(any(), any(), any(), any())).thenReturn(List.of(staff()));

        signedInAs("ADMIN");
        mockMvc.perform(get("/api/admin/staff").header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.staff[0].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.staff[0].password").doesNotExist());
    }

    @Test
    void forgotPasswordResponseDoesNotRevealWhetherAnAccountExists() throws Exception {
        org.mockito.Mockito.when(auth.requestPasswordReset(anyString())).thenReturn(null);

        mockMvc.perform(post("/api/auth/password/forgot")
                        .contentType("application/json")
                        .content("{\"identity\":\"nobody@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.resetToken").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void unknownStaffIdIsRejected() throws Exception {
        when(adminService.updateStaff(anyLong(), any()))
                .thenThrow(new IllegalArgumentException("Unknown staff account: 999"));

        signedInAs("ADMIN");
        mockMvc.perform(patch("/api/admin/staff/999")
                        .header("Authorization", "Bearer test")
                        .contentType("application/json")
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isBadRequest());
    }
}
