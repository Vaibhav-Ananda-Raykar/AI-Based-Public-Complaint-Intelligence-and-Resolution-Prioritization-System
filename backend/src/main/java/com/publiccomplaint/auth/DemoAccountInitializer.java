package com.publiccomplaint.auth;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Demo-account self-heal: verifies the 9 documented demo logins
 * ({@code database/DEMO_ACCOUNTS.md}) against the live database and repairs
 * drifted or missing password hashes so "Invalid credentials" can never
 * survive a restart.
 *
 * <p>Why this exists: this machine runs several MySQL stacks (XAMPP MariaDB,
 * WAMP's wampmysqld64 service, MySQL Server 8.0). Whichever owns port 3306
 * when the project starts is the one the backend silently talks to. When a
 * foreign or stale server answers, the demo hashes look "broken" and only a
 * forgot-password reset — on whichever server happened to be running — made
 * login work again, until the next restart flipped servers once more.</p>
 *
 * <p>Behavior on the correct database: rows that match are left untouched;
 * a drifted hash or a missing demo row is restored from the same literals
 * {@code database/schema_setup.sql} seeds. On a wrong server (project
 * schemas missing) the log says exactly that instead of crashing. Runs once
 * at startup and, to close the boot race, once lazily before the first
 * login attempt ({@link #ensureVerified()} is idempotent and cheap after
 * the first run). Disable with {@code DEMO_SELFHEAL=false}.</p>
 *
 * <p>User-chosen passwords win over seeds: when a user resets a demo
 * account's password through the forgot-password flow, the flow records the
 * new hash in {@code staff_portal.demo_password_overrides} (see
 * {@code AuthService#resetPassword}). Self-heal then restores that override
 * instead of the seed literal — unconditionally, even when the stored hash
 * happens to equal the seed — so a reset survives restarts while genuinely
 * drifted or unknown hashes still get repaired to the documented password.</p>
 */
@Component
public class DemoAccountInitializer implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(DemoAccountInitializer.class);

    private final DataSource dataSource;
    private final DemoPasswordOverrideRepository overrides;
    private final AtomicBoolean verified = new AtomicBoolean(false);

    @Autowired
    public DemoAccountInitializer(DataSource dataSource, DemoPasswordOverrideRepository overrides) {
        this.dataSource = dataSource;
        this.overrides = overrides;
    }

    /** Constructor for unit tests that run without a database. */
    DemoAccountInitializer(DataSource dataSource) {
        this(dataSource, null);
    }

    /** True once verification finished successfully at least once. */
    public boolean isVerified() { return verified.get(); }

    /**
     * Idempotent verification hook. Safe to call from the request path:
     * after the first successful run it returns immediately. Never throws —
     * a database problem here must not break login beyond its own error.
     */
    public void ensureVerified() {
        if (verified.get()) return;
        synchronized (this) {
            if (verified.get()) return;
            try (Connection connection = dataSource.getConnection()) {
                repairAccounts(connection);
                verified.set(true);
            } catch (Exception e) {
                /* Leave verified=false so the next attempt retries; never crash. */
                LOGGER.warn("Demo account self-heal could not run: {}", e.getMessage());
            }
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        if ("false".equalsIgnoreCase(System.getenv().getOrDefault("DEMO_SELFHEAL", "true"))) {
            LOGGER.info("Demo account self-heal disabled via DEMO_SELFHEAL=false.");
            verified.set(true);
            return;
        }
        ensureVerified();
    }

    /** One demo account: email, plaintext demo password, expected PBKDF2 hash, officer department (null otherwise). */
    private record DemoAccount(String table, String email, String password, String expectedHash, String department) { }

    /* Hash literals are kept in sync with database/schema_setup.sql; the pair
       (password, hash) is verified against PasswordHasher on every boot, so a
       literal that no longer matches its password fails loudly in the log. */
    private static final DemoAccount[] DEMO_ACCOUNTS = {
            new DemoAccount("citizen_portal.citizen_users", "arjun.mehta@example.com", "Citizen@123",
                    "ABv8guZofEZDSqKxh4MXJA==$JbsbiHX4t8DqCe4QSuG8yGje/0YoUReh1fI1QpQqoGA=", null),
            new DemoAccount("citizen_portal.citizen_users", "priya.nair@example.com", "Citizen@123",
                    "8PDerHrejlHlEcEUcCbMFA==$GGc5AEvC3sHen9dqNACIkz1cnSkK7YsoQOITU6KA1/U=", null),
            new DemoAccount("citizen_portal.citizen_users", "rohan.deshpande@example.com", "Citizen@123",
                    "V/CBAoGujka4IyQ28JgqVw==$YiGSxmfdWNPVvCzPUzfkpcSKxCrBb5Pfk4POfwUMH7g=", null),
            new DemoAccount("citizen_portal.citizen_users", "meera.joshi@example.com", "Citizen@123",
                    "voWO/Lmwqk8X9cMl+VjqXQ==$rnOjwZwXXYdvoHensWVwmWMT5Rz4AdVBZkeJz0UwlgM=", null),
            new DemoAccount("staff_portal.staff_users", "k.sharma@roaddept.example.com", "Officer@123",
                    "RII8l+1LkztEc97V2WHHYw==$KX6fIpl32HdeN+Vr7/Dejm0+/KN3KXBbKyYMCIqQj08=", "ROAD_DEPARTMENT"),
            new DemoAccount("staff_portal.staff_users", "r.menon@waterdept.example.com", "Officer@123",
                    "j4vRI1U18l6Wc1ltIrkHuQ==$QO0VdpvU1Qt5MnM6LGRGFuA8aszdLBXUZrqfWDBfC+0=", "WATER_DEPARTMENT"),
            new DemoAccount("staff_portal.staff_users", "p.iyer@electricaldept.example.com", "Officer@123",
                    "uCif7fluMRt10YjmrVXRBw==$5G+H4/KM3jW98bge8QvG+ivtdD4oo1vcORNJwpiWWbc=", "ELECTRICAL_DEPARTMENT"),
            new DemoAccount("staff_portal.staff_users", "d.kaur@wastedept.example.com", "Officer@123",
                    "7VUuB+hW6WXYM/ix88qtcw==$7xH1tGzD8YGshhPAtUypFx5jY2SyufaANu4VWhElGLU=", "WASTE_DEPARTMENT"),
            new DemoAccount("staff_portal.staff_users", "s.verma@portal.example.com", "Admin@123",
                    "xOcQVW5b8TIOD+Yce9C+DQ==$mtwLhL8ckZRfpc5ZHdNn6UZAu2goGS5EgyjQHkd+w3Y=", null)
    };

    private void repairAccounts(Connection connection) throws Exception {
        logConnectionTarget(connection);
        repairAccountRows(connection);
    }

    /**
     * One INFO line per boot naming the server the backend actually reached
     * (URL, version, version comment) and the live auth row counts — answers
     * "which database is the backend using after restart?" directly from the
     * log. Never logs usernames or passwords.
     */
    private void logConnectionTarget(Connection connection) {
        try {
            String url = connection.getMetaData().getURL();
            String version;
            String comment;
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("SELECT VERSION(), COALESCE(@@version_comment, '')")) {
                if (!rs.next()) return;
                version = rs.getString(1);
                comment = rs.getString(2);
            }
            LOGGER.info("Auth database target: {} | {} ({}) | auth rows: citizen_portal.citizen_users={}, staff_portal.staff_users={}",
                    url, version, comment,
                    countRows(connection, "citizen_portal.citizen_users"),
                    countRows(connection, "staff_portal.staff_users"));
        } catch (Exception e) {
            LOGGER.warn("Could not log auth database target: {}", e.getMessage());
        }
    }

    /** Row count for a target table, or -1 when it is unreadable (wrong server). */
    private long countRows(Connection connection, String table) {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return rs.next() ? rs.getLong(1) : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    private void repairAccountRows(Connection connection) throws Exception {
        PasswordHasher hasher = new PasswordHasher();
        int repaired = 0;
        int overridden = 0;
        for (DemoAccount account : DEMO_ACCOUNTS) {
            String current = readHash(connection, account.table(), account.email());
            String overrideHash = readOverride(connection, account.email());
            if (overrideHash != null) overridden++;
            if (current == null) {
                boolean useOverride = overrideHash != null;
                if (useOverride) {
                    LOGGER.warn("Demo account {} is missing from {} — re-inserting it with its recorded user-chosen password (see database/DEMO_ACCOUNTS.md).",
                            account.email(), account.table());
                } else {
                    LOGGER.warn("Demo account {} is missing from {} — re-inserting it (see database/DEMO_ACCOUNTS.md).",
                            account.email(), account.table());
                }
                insertAccount(connection, account, useOverride ? overrideHash : account.expectedHash());
                repaired++;
            } else if (overrideHash != null) {
                /* The user chose this password through the forgot-password flow
                   (recorded in staff_portal.demo_password_overrides). It wins over
                   the seed literal unconditionally — even when the stored hash
                   happens to equal the seed (e.g. reverted by an older boot or a
                   foreign server) — so a reset always survives restarts. */
                if (!current.equals(overrideHash)) {
                    LOGGER.warn("Demo password hash for {} in {} does not match its recorded user-chosen password — restoring the password from demo_password_overrides.",
                            account.email(), account.table());
                    updateHash(connection, account.table(), account.email(), overrideHash);
                    repaired++;
                }
            } else if (!hasher.matches(account.password(), current)) {
                LOGGER.warn("Demo password hash for {} in {} does not match its documented password — restoring it.",
                        account.email(), account.table());
                updateHash(connection, account.table(), account.email(), account.expectedHash());
                repaired++;
            }
        }
        if (repaired > 0) {
            LOGGER.warn("Demo account self-heal repaired {} account(s). If repairs recur on every start with no user-chosen passwords involved, a foreign MySQL server (WAMP wampmysqld64 / MySQL Server 8.0) may be owning port 3306 — start XAMPP MySQL and stop the others.", repaired);
        } else if (overridden > 0) {
            LOGGER.info("Demo accounts verified: all {} logins consistent ({} using the user-chosen password recorded in demo_password_overrides).", DEMO_ACCOUNTS.length, overridden);
        } else {
            LOGGER.info("Demo accounts verified: all {} logins match database/DEMO_ACCOUNTS.md.", DEMO_ACCOUNTS.length);
        }
    }

    /**
     * The user-chosen hash recorded for this demo account, or null. Null (or a
     * registry problem) means self-heal falls back to the documented seed.
     * Never throws — an override must not break the repair path.
     */
    private String readOverride(Connection connection, String email) {
        if (overrides == null) return null;
        try {
            return overrides.findByAccountEmailIgnoreCase(email)
                    .map(DemoPasswordOverrideEntity::getPasswordHash).orElse(null);
        } catch (Exception e) {
            LOGGER.error("Could not read demo_password_overrides for {} ({}). A user-chosen password may be restored to the seed literal on this start — create the staff_portal.demo_password_overrides table (see database/schema_setup.sql).",
                    email, e.getMessage());
            return null;
        }
    }

    /** True when the email belongs to one of the 9 documented demo accounts. */
    public boolean isDemoEmail(String email) {
        if (email == null) return false;
        for (DemoAccount account : DEMO_ACCOUNTS) {
            if (account.email().equalsIgnoreCase(email.trim())) return true;
        }
        return false;
    }

    /** Null when the table is missing (wrong server) or the row is absent. */
    private String readHash(Connection connection, String table, String email) throws Exception {
        try (Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(
                    "SELECT password_hash FROM " + table + " WHERE email = '" + email + "'")) {
                return rs.next() ? rs.getString(1) : null;
            } catch (Exception tableMissing) {
                LOGGER.error("Table {} is missing on this MySQL server ({}). The backend is probably pointed at the wrong server — this machine also has WAMP MySQL (wampmysqld64) and MySQL Server 8.0. Start XAMPP MySQL on port 3306 (or run database/schema_setup.sql on the active server).",
                        table, tableMissing.getMessage());
                return null;
            }
        }
    }

    private void insertAccount(Connection connection, DemoAccount account, String hashToInsert) throws Exception {
        String columns = "(full_name, email, mobile, password_hash, role, status" + (account.department() != null ? ", department" : "") + ")";
        String values = "'" + displayName(account.email()) + "', '" + account.email() + "', NULL, '"
                + hashToInsert + "', '" + roleOf(account.email()) + "', 'ACTIVE'"
                + (account.department() != null ? ", '" + account.department() + "'" : "");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO " + account.table() + " " + columns + " VALUES (" + values + ")");
        }
    }

    private void updateHash(Connection connection, String table, String email, String hash) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE " + table + " SET password_hash = '" + hash + "', status = 'ACTIVE' WHERE email = '" + email + "'");
        }
    }

    private String roleOf(String email) {
        if (email.endsWith("@portal.example.com")) return "ADMIN";
        if (email.endsWith("@dept.example.com")) return "OFFICER";
        return "CITIZEN";
    }

    private String displayName(String email) {
        switch (email) {
            case "arjun.mehta@example.com": return "Arjun Mehta";
            case "priya.nair@example.com": return "Priya Nair";
            case "rohan.deshpande@example.com": return "Rohan Deshpande";
            case "meera.joshi@example.com": return "Meera Joshi";
            case "k.sharma@roaddept.example.com": return "K. Sharma";
            case "r.menon@waterdept.example.com": return "R. Menon";
            case "p.iyer@electricaldept.example.com": return "P. Iyer";
            case "d.kaur@wastedept.example.com": return "D. Kaur";
            case "s.verma@portal.example.com": return "S. Verma";
            default: return email;
        }
    }
}
