package com.careertrack.career.application;

import java.time.Instant;
import java.util.UUID;

public record NoteResponse(UUID id, String body, long version, Instant createdAt, Instant updatedAt) {

    static NoteResponse from(ApplicationNote n) {
        return new NoteResponse(n.getId(), n.getBody(), n.getVersion(), n.getCreatedAt(), n.getUpdatedAt());
    }
}
