package com.publiccomplaint.controller;

import java.time.Instant;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Liveness/status endpoint so the frontend (and humans) can verify the backend is running.
 *
 * <p>Phase 1 foundation endpoint; richer health/metrics (e.g. Spring Boot Actuator)
 * can be added later if the project needs them.</p>
 */
@RestController
@RequestMapping("/api/health")
public class HealthController {

    @GetMapping
    public Map<String, Object> health() {
        return Map.of(
                "success", true,
                "status", "UP",
                "service", "public-complaint-backend",
                "timestamp", Instant.now().toString());
    }
}
