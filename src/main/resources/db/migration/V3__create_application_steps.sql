-- Custom, ordered steps per application (MVP P5, PR 2).
-- Steps never change the application's main status by themselves; the UI
-- only suggests a status change.
CREATE TABLE application_steps
(
    id             UUID PRIMARY KEY,
    application_id UUID         NOT NULL,
    owner_user_id  UUID         NOT NULL,
    name           VARCHAR(100) NOT NULL,
    position       INTEGER      NOT NULL,
    state          VARCHAR(16)  NOT NULL,
    scheduled_at   TIMESTAMPTZ,
    location       VARCHAR(200),
    note           VARCHAR(2000),
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL,

    CONSTRAINT fk_application_steps_application
        FOREIGN KEY (application_id) REFERENCES applications (id) ON DELETE CASCADE,
    CONSTRAINT chk_application_steps_state CHECK (state IN (
        'PENDING', 'IN_PROGRESS', 'PASSED', 'FAILED', 'SKIPPED')),
    CONSTRAINT chk_application_steps_name_not_blank CHECK (length(trim(name)) > 0),
    CONSTRAINT chk_application_steps_position CHECK (position >= 0),
    -- Deferred so a reorder can swap positions inside one transaction.
    CONSTRAINT uq_application_steps_position
        UNIQUE (application_id, position) DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX idx_application_steps_owner ON application_steps (owner_user_id);

-- Timeline: step events keep a snapshot of the step name, so history stays
-- readable after a rename or delete.
ALTER TABLE application_events
    ADD COLUMN step_id         UUID,
    ADD COLUMN step_name       VARCHAR(100),
    ADD COLUMN from_step_state VARCHAR(16),
    ADD COLUMN to_step_state   VARCHAR(16);

ALTER TABLE application_events DROP CONSTRAINT chk_application_events_type;
ALTER TABLE application_events ADD CONSTRAINT chk_application_events_type CHECK (event_type IN (
    'CREATED', 'UPDATED', 'STATUS_CHANGED', 'ARCHIVED', 'UNARCHIVED',
    'STEP_ADDED', 'STEP_UPDATED', 'STEP_STATE_CHANGED', 'STEP_REMOVED', 'STEPS_REORDERED'));
