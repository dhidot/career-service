package com.careertrack.career.cv;

import java.time.Instant;

/** The draft, and the revision the next save must name. */
public record CvDraftResponse(CvDraft content, int revision, Instant updatedAt) {

    /** What a save returns: the content is what the browser just sent. */
    public record Saved(int revision, Instant updatedAt) {
    }
}
