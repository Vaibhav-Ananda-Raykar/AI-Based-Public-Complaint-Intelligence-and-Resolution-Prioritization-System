package com.publiccomplaint.auth;

/**
 * Common view of an authenticated account. Citizen accounts
 * ({@code citizen_portal.citizen_users}) and staff accounts
 * ({@code staff_portal.staff_users}) live in separate schemas, but the
 * complaint API only needs this role/identity surface, so it stays identical
 * to the previous single-table {@code users} row semantics.
 */
public interface AccountPrincipal {

    Long getId();

    String getFullName();

    String getEmail();

    String getMobile();

    String getPasswordHash();

    String getRole();

    String getDepartment();

    String getStatus();
}
