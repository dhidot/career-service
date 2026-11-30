-- Immutable timeline of an application (one row per change).
-- Steps (PR 2) will add more event types via a new migration.
CREATE TABLE application_events
(
    id             UUID PRIMARY KEY,
    application_id UUID        NOT NULL,
    owner_user_id  UUID        NOT NULL,
    event_type     VARCHAR(32) NOT NULL,
    from_status    VARCHAR(16),
    to_status      VARCHAR(16),
    occurred_at    TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_application_events_application
        FOREIGN KEY (application_id) REFERENCES applications (id) ON DELETE CASCADE,
    CONSTRAINT chk_application_events_type CHECK (event_type IN (
        'CREATED', 'UPDATED', 'STATUS_CHANGED', 'ARCHIVED', 'UNARCHIVED'))
);

CREATE INDEX idx_application_events_application_time
    ON application_events (application_id, occurred_at DESC);
