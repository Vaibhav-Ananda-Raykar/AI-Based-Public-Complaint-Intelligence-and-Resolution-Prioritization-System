package com.publiccomplaint;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Spring Boot entry point for the REST backend of the
 * AI-Based Public Complaint Intelligence and Resolution Prioritization System.
 *
 * <p>Phase 2 (integration): complaint REST API on top of the classic domain —
 * submissions run the {@code ComplaintManager} pipeline (validation → AI →
 * department → similarity → priority) against the MySQL database created by
 * {@code database/schema_setup.sql}; the classic sources under {@code ../src} are
 * compiled into this build and reused, not duplicated.</p>
 *
 * <p>The package {@code com.publiccomplaint} reuses the existing plain-Java
 * domain's namespace ({@code src/}); the legacy code remains untouched.</p>
 */
@SpringBootApplication
@EnableScheduling
public class PublicComplaintApplication {

    public static void main(String[] args) {
        SpringApplication.run(PublicComplaintApplication.class, args);
    }
}
