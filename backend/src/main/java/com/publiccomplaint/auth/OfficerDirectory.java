package com.publiccomplaint.auth;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Read-only lookup of assignable officers in {@code staff_portal.staff_users}.
 *
 * <p>Both the complaint API (assigning one report) and the shared-issue API
 * (assigning a whole issue) must resolve an officer the same way - only an
 * {@code ACTIVE} account with the {@code OFFICER} role can be assigned, and the
 * officer's department decides which complaints they may be given - so the query
 * lives here instead of being repeated in each service.</p>
 */
@Component
public class OfficerDirectory {

    /** One assignable officer, as stored. */
    public record Officer(Long id, String fullName, String department) {
    }

    private final JdbcTemplate jdbc;

    public OfficerDirectory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The officer with this id when the account is an ACTIVE officer. */
    public Optional<Officer> findActive(Long officerId) {
        if (officerId == null) {
            return Optional.empty();
        }
        List<Officer> rows = jdbc.query(
                "SELECT id, full_name, department FROM staff_portal.staff_users "
                        + "WHERE id = ? AND role = 'OFFICER' AND status = 'ACTIVE'",
                (rs, rowNum) -> new Officer(rs.getLong("id"), rs.getString("full_name"),
                        rs.getString("department")),
                officerId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }
}
