package com.careertrack.career.application;

import java.time.Instant;
import java.util.UUID;

public record StepResponse(
        UUID id,
        String name,
        int position,
        StepState state,
        Instant scheduledAt,
        String location,
        String note,
        long version,
        Instant createdAt,
        Instant updatedAt
) {

    static StepResponse from(ApplicationStep s) {
        return new StepResponse(s.getId(), s.getName(), s.getPosition(), s.getState(), s.getScheduledAt(),
                s.getLocation(), s.getNote(), s.getVersion(), s.getCreatedAt(), s.getUpdatedAt());
    }
}
