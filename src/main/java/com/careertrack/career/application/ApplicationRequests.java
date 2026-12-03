package com.careertrack.career.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/** Request bodies. Bean Validation runs before anything touches the DB. */
public final class ApplicationRequests {

    private ApplicationRequests() {
    }

    /** Only http(s) links: blocks javascript:, data: and similar schemes. */
    static final String HTTP_URL = "^(?i)https?://\\S+$";

    public record Create(
            @NotBlank @Size(max = 150) String companyName,
            @NotBlank @Size(max = 150) String positionTitle,
            @Size(max = 2048) @Pattern(regexp = HTTP_URL, message = "must be an http(s) URL") String jobUrl,
            @Size(max = 150) String location,
            WorkMode workMode,
            /** Defaults to WISHLIST when omitted. */
            ApplicationStatus status,
            LocalDate appliedAt,
            /** Optional: copies this step template into the new application. */
            UUID templateId
    ) {
        ApplicationDetails details() {
            return ApplicationDetails.normalised(companyName, positionTitle, jobUrl, location, workMode, appliedAt);
        }
    }

    /** Full replacement of the editable fields (status and archive have their own endpoints). */
    public record Update(
            @NotNull @PositiveOrZero Long version,
            @NotBlank @Size(max = 150) String companyName,
            @NotBlank @Size(max = 150) String positionTitle,
            @Size(max = 2048) @Pattern(regexp = HTTP_URL, message = "must be an http(s) URL") String jobUrl,
            @Size(max = 150) String location,
            WorkMode workMode,
            LocalDate appliedAt
    ) {
        ApplicationDetails details() {
            return ApplicationDetails.normalised(companyName, positionTitle, jobUrl, location, workMode, appliedAt);
        }
    }

    public record ChangeStatus(
            @NotNull @PositiveOrZero Long version,
            @NotNull ApplicationStatus status
    ) {
    }

    public record Archive(
            @NotNull @PositiveOrZero Long version,
            @NotNull Boolean archived
    ) {
    }
}
