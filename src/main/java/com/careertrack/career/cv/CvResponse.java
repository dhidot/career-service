package com.careertrack.career.cv;

import java.time.Instant;
import java.util.UUID;

/** The object key is never sent to clients. */
public record CvResponse(UUID id, String fileName, long sizeBytes, Instant uploadedAt) {
}
