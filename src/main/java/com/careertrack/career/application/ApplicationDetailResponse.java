package com.careertrack.career.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Full view of one application. The owner id is never returned. */
public record ApplicationDetailResponse(
        UUID id,
        String companyName,
        String positionTitle,
        String jobUrl,
        String location,
        WorkMode workMode,
        ApplicationStatus status,
        LocalDate appliedAt,
        boolean archived,
        Instant archivedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {

    static ApplicationDetailResponse from(JobApplication a) {
        return new ApplicationDetailResponse(
                a.getId(), a.getCompanyName(), a.getPositionTitle(), a.getJobUrl(), a.getLocation(),
                a.getWorkMode(), a.getStatus(), a.getAppliedAt(), a.isArchived(), a.getArchivedAt(),
                a.getVersion(), a.getCreatedAt(), a.getUpdatedAt());
    }
}
