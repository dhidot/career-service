package com.careertrack.career.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public final class StepTemplateRequests {

    /** Postgres text cannot hold NUL. */
    private static final String NO_NUL = "[^\\x00]*";

    private StepTemplateRequests() {
    }

    public record Create(
            @NotBlank @Size(max = 100) @Pattern(regexp = NO_NUL) String name,
            @NotEmpty @Size(max = ApplicationStepService.MAX_STEPS)
            List<@NotBlank @Size(max = 100) @Pattern(regexp = NO_NUL) String> stepNames
    ) {
    }

    public record Update(
            @NotNull @PositiveOrZero Long version,
            @NotBlank @Size(max = 100) @Pattern(regexp = NO_NUL) String name,
            @NotEmpty @Size(max = ApplicationStepService.MAX_STEPS)
            List<@NotBlank @Size(max = 100) @Pattern(regexp = NO_NUL) String> stepNames
    ) {
    }

    public record Apply(@NotNull UUID templateId) {
    }
}
