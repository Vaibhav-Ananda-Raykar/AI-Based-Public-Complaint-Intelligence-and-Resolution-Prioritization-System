package com.publiccomplaint.model;

/**
 * Priority levels (docs/02_SRS.md FR-020). The enum itself owns the documented
 * thresholds so level classification has a single source of truth, shared with
 * PriorityResult.
 */
public enum PriorityLevel {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
}
