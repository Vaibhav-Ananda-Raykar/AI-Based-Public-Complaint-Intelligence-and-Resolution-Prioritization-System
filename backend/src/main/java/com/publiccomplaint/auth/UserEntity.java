package com.publiccomplaint.auth;

/**
 * Compatibility view over {@link CitizenUserEntity} for code that still wants
 * a mutable user-shaped object after registration. The entity classes are the
 * real persistence mappings; this adapter only carries the same fields.
 */
public class UserEntity implements AccountPrincipal {

    private Long id;
    private String fullName;
    private String email;
    private String mobile;
    private String passwordHash;
    private String role;
    private String department;
    private String status;

    public static UserEntity from(CitizenUserEntity c) {
        UserEntity u = new UserEntity();
        u.id = c.getId();
        u.fullName = c.getFullName();
        u.email = c.getEmail();
        u.mobile = c.getMobile();
        u.passwordHash = c.getPasswordHash();
        u.role = c.getRole();
        u.status = c.getStatus();
        return u;
    }

    public Long getId() { return id; }
    public void setId(Long v) { id = v; }
    public String getFullName() { return fullName; }
    public void setFullName(String v) { fullName = v; }
    public String getEmail() { return email; }
    public void setEmail(String v) { email = v; }
    public String getMobile() { return mobile; }
    public void setMobile(String v) { mobile = v; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String v) { passwordHash = v; }
    public String getRole() { return role; }
    public void setRole(String v) { role = v; }
    public String getDepartment() { return department; }
    public void setDepartment(String v) { department = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { status = v; }
}
