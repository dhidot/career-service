package com.careertrack.career.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record StepTemplateResponse(
        UUID id, String name, List<String> stepNames, long version, Instant createdAt, Instant updatedAt
) {

    static StepTemplateResponse from(StepTemplate t) {
        return new StepTemplateResponse(t.getId(), t.getName(), List.copyOf(t.getStepNames()),
                t.getVersion(), t.getCreatedAt(), t.getUpdatedAt());
    }
}
