package com.publiccomplaint.model;

/**
 * Basic complaint lifecycle states (docs/02_SRS.md FR-021).
 *
 * Deliberately minimal: no government workflow states such as ASSIGNED or RESOLVED
 * (docs/07_PROJECT_RULES.md rule 64).
 */
public enum ComplaintStatus {
    OPEN,
    ANALYZED
}
