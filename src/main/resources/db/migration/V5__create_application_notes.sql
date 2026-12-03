-- Free-text notes per application (P6). Additive only, so an older image
-- still starts on this schema. Notes do not write timeline events: an older
-- image could not read a new event type after a rollback.
CREATE TABLE application_notes
(
    id             UUID PRIMARY KEY,
    application_id UUID          NOT NULL,
    owner_user_id  UUID          NOT NULL,
    body           VARCHAR(5000) NOT NULL,
    version        BIGINT        NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ   NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL,

    CONSTRAINT fk_application_notes_application
        FOREIGN KEY (application_id) REFERENCES applications (id) ON DELETE CASCADE,
    CONSTRAINT chk_application_notes_body_not_blank CHECK (length(trim(body)) > 0)
);

-- List: WHERE application_id = ? AND owner_user_id = ? ORDER BY created_at DESC, id DESC
CREATE INDEX idx_application_notes_application_time
    ON application_notes (application_id, created_at DESC, id DESC);
