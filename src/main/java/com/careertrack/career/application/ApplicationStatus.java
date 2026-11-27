package com.careertrack.career.application;

/**
 * Main status of an application (the fixed layer of the "dua lapis"
 * model). Company-specific steps are a separate, custom layer.
 */
public enum ApplicationStatus {
    WISHLIST,
    APPLIED,
    IN_PROCESS,
    OFFER,
    ACCEPTED,
    REJECTED,
    WITHDRAWN
}
