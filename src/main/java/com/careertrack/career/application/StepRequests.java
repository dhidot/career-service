package com.careertrack.career.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class StepRequests {

    private StepRequests() {
    }

    /** Appended at the end. State defaults to PENDING. */
    public record Create(
            @NotBlank @Size(max = 100) String name,
            StepState state,
            Instant scheduledAt,
            @Size(max = 200) String location,
            @Size(max = 2000) String note
    ) {
        ApplicationStep.Details details() {
            return normalised(name, state != null ? state : StepState.PENDING, scheduledAt, location, note);
        }
    }

    /** Full replacement of the editable fields. */
    public record Update(
            @NotNull @PositiveOrZero Long version,
            @NotBlank @Size(max = 100) String name,
            @NotNull StepState state,
            Instant scheduledAt,
            @Size(max = 200) String location,
            @Size(max = 2000) String note
    ) {
        ApplicationStep.Details details() {
            return normalised(name, state, scheduledAt, location, note);
        }
    }

    /**
     * The complete new order. Must list exactly the current steps, so a
     * client working from a stale list (a step added or removed elsewhere)
     * gets 409 instead of silently dropping or misplacing steps.
     */
    public record Reorder(
            @NotEmpty @Size(max = ApplicationStepService.MAX_STEPS) List<@NotNull UUID> stepIds
    ) {
    }

    private static ApplicationStep.Details normalised(String name, StepState state, Instant scheduledAt,
                                                      String location, String note) {
        return new ApplicationStep.Details(name.trim(), state, scheduledAt, blankToNull(location), blankToNull(note));
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
