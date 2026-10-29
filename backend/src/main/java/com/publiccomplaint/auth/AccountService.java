package com.publiccomplaint.auth;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Single lookup point for accounts across the two authentication schemas.
 * Citizen accounts live in {@code citizen_portal.citizen_users}; staff
 * (officer/admin) accounts live in {@code staff_portal.staff_users}. Every
 * caller gets the role-agnostic {@link AccountPrincipal} surface, so the
 * complaint API works with either account kind.
 */
@Service
public class AccountService {

    private final CitizenUserRepository citizens;
    private final StaffUserRepository staff;

    public AccountService(CitizenUserRepository citizens, StaffUserRepository staff) {
        this.citizens = citizens;
        this.staff = staff;
    }

    /** Registration creates citizen accounts only; staff accounts are provisioned. */
    public CitizenUserEntity register(String fullName, String email, String mobile, String passwordHash) {
        CitizenUserEntity u = new CitizenUserEntity();
        u.setFullName(fullName);
        u.setEmail(email);
        u.setMobile(mobile);
        u.setPasswordHash(passwordHash);
        u.setRole("CITIZEN");
        u.setStatus("ACTIVE");
        return citizens.save(u);
    }

    public boolean citizenEmailExists(String email) { return citizens.existsByEmailIgnoreCase(email); }

    public boolean citizenMobileExists(String mobile) { return citizens.existsByMobile(mobile); }

    /** Finds an account by email across both schemas (citizens first). */
    public Optional<AccountPrincipal> findAccountByEmail(String email) {
        Optional<? extends AccountPrincipal> citizen = citizens.findByEmailIgnoreCase(email);
        if (citizen.isPresent()) {
            return citizen.map(AccountPrincipal.class::cast);
        }
        return staff.findByEmailIgnoreCase(email).map(AccountPrincipal.class::cast);
    }

    /** Finds an account by normalized mobile number across both schemas. */
    public Optional<AccountPrincipal> findAccountByMobile(String mobile) {
        Optional<? extends AccountPrincipal> citizen = citizens.findByMobile(mobile);
        if (citizen.isPresent()) {
            return citizen.map(AccountPrincipal.class::cast);
        }
        return staff.findByMobile(mobile).map(AccountPrincipal.class::cast);
    }

    /**
     * Resolves one account by id and role snapshot. The role selects the
     * schema: CITIZEN accounts live in citizen_portal, OFFICER/ADMIN in
     * staff_portal. Used by session and reset-token resolution.
     */
    public Optional<AccountPrincipal> findAccountByIdAndRole(Long accountId, String role) {
        if (accountId == null || role == null) {
            return Optional.empty();
        }
        switch (role) {
            case "CITIZEN":
                return citizens.findById(accountId).map(AccountPrincipal.class::cast);
            case "OFFICER":
            case "ADMIN":
                return staff.findById(accountId)
                        .filter(s -> role.equals(s.getRole()))
                        .map(AccountPrincipal.class::cast);
            default:
                return Optional.empty();
        }
    }

    /** Persists a new password hash on whichever row backs the principal. */
    public void updatePassword(AccountPrincipal account, String passwordHash) {
        if (account instanceof CitizenUserEntity) {
            ((CitizenUserEntity) account).setPasswordHash(passwordHash);
            citizens.save((CitizenUserEntity) account);
        } else if (account instanceof StaffUserEntity) {
            ((StaffUserEntity) account).setPasswordHash(passwordHash);
            staff.save((StaffUserEntity) account);
        } else {
            throw new IllegalStateException("Unknown account kind.");
        }
    }

    /**
     * Display names ({@code full_name}) of citizen accounts by id, resolved in
     * one query. Ids without a matching account are simply absent from the map
     * — the caller decides the fallback label — and no credential column is
     * read for this display lookup.
     */
    public Map<Long, String> citizenNames(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (Object[] row : citizens.findIdAndNameByIdIn(ids)) {
            names.put((Long) row[0], (String) row[1]);
        }
        return names;
    }

    public CitizenUserEntity requireCitizen(Long id) {
        return citizens.findById(id).orElseThrow(() -> new IllegalArgumentException("No citizen account with id " + id));
    }
}
