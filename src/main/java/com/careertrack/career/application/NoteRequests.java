package com.careertrack.career.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** Request bodies for notes. Line breaks inside the text are kept. */
public final class NoteRequests {

    /** Postgres text cannot hold NUL. */
    private static final String NO_NUL = "[^\\x00]*";

    private NoteRequests() {
    }

    public record Create(
            @NotBlank @Size(max = ApplicationNote.MAX_LENGTH) @Pattern(regexp = NO_NUL) String body
    ) {
        String text() {
            return body.strip();
        }
    }

    public record Update(
            @NotNull @PositiveOrZero Long version,
            @NotBlank @Size(max = ApplicationNote.MAX_LENGTH) @Pattern(regexp = NO_NUL) String body
    ) {
        String text() {
            return body.strip();
        }
    }
}
