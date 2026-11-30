package com.careertrack.career.application;

import java.time.Instant;

public record TimelineEntry(
        ApplicationEvent.Type type,
        ApplicationStatus fromStatus,
        ApplicationStatus toStatus,
        Instant occurredAt
) {

    static TimelineEntry from(ApplicationEvent e) {
        return new TimelineEntry(e.getType(), e.getFromStatus(), e.getToStatus(), e.getOccurredAt());
    }
}
