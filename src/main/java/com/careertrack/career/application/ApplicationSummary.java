package com.careertrack.career.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * List and board card. The owner id is never returned: it is always the
 * caller. {@code progress} is null when the application has no steps.
 */
public record ApplicationSummary(
        UUID id,
        String companyName,
        String positionTitle,
        String location,
        WorkMode workMode,
        ApplicationStatus status,
        LocalDate appliedAt,
        boolean archived,
        long version,
        Instant updatedAt,
        StepProgress progress
) {

    static ApplicationSummary from(JobApplication a, StepProgress progress) {
        return new ApplicationSummary(
                a.getId(),
                a.getCompanyName(),
                a.getPositionTitle(),
                a.getLocation(),
                a.getWorkMode(),
                a.getStatus(),
                a.getAppliedAt(),
                a.getArchivedAt() != null,
                a.getVersion(),
                a.getUpdatedAt(),
                progress
        );
    }
}
