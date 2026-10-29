package com.publiccomplaint.analysis;

import java.sql.Statement;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

/**
 * Allocates the human-facing {@code CMP-nnnn} reference of a complaint.
 *
 * <p>The previous implementation derived the next id from the highest existing
 * id ({@code MAX(...) + 1}), which is a read-then-write race: two citizens
 * submitting at the same moment read the same maximum, build the same id, and
 * one of the two inserts fails on the primary key. An {@code AUTO_INCREMENT}
 * counter does the same job atomically on the server, so simultaneous
 * submissions always receive distinct references.</p>
 *
 * <p>The counter table ({@code app_data.complaint_number_seq}) is seeded by the
 * 2026-10-13 migration from the highest stored complaint number, so references
 * continue the existing series instead of restarting.</p>
 */
@Component
public class ComplaintNumberAllocator {

    /** Fixed width of the numeric part; the column is {@code VARCHAR(8)}. */
    private static final int MAX_NUMBER = 9999;

    private final JdbcTemplate jdbc;

    public ComplaintNumberAllocator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reserves the next reference number.
     *
     * @return the next reference, e.g. {@code CMP-0023}
     * @throws IllegalStateException if the counter has run past the width the
     *                               schema supports (fail loudly rather than
     *                               truncating a reference)
     */
    public String nextReference() {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> connection.prepareStatement(
                "INSERT INTO app_data.complaint_number_seq (created_at) VALUES (NOW())",
                Statement.RETURN_GENERATED_KEYS), keys);
        Number generated = keys.getKey();
        if (generated == null) {
            throw new IllegalStateException("The complaint number counter did not return a value.");
        }
        long number = generated.longValue();
        if (number > MAX_NUMBER) {
            throw new IllegalStateException("Complaint references have reached the maximum supported "
                    + "number (" + MAX_NUMBER + "); widen the id column before continuing.");
        }
        return String.format("CMP-%04d", number);
    }
}
