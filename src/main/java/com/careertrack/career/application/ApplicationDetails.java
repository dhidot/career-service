package com.careertrack.career.application;

import java.time.LocalDate;

/**
 * The user-editable fields of an application, already validated and
 * normalised (trimmed, blank optional fields turned into null).
 */
public record ApplicationDetails(
        String companyName,
        String positionTitle,
        String jobUrl,
        String location,
        WorkMode workMode,
        LocalDate appliedAt
) {

    static ApplicationDetails normalised(String companyName, String positionTitle, String jobUrl,
                                         String location, WorkMode workMode, LocalDate appliedAt) {
        return new ApplicationDetails(
                companyName.trim(),
                positionTitle.trim(),
                blankToNull(jobUrl),
                blankToNull(location),
                workMode,
                appliedAt
        );
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
