-- One CV per user (P6). The PDF itself is in private object storage; only
-- its description is here. Additive only.
CREATE TABLE cvs
(
    owner_user_id UUID PRIMARY KEY,
    id            UUID         NOT NULL,
    object_key    VARCHAR(100) NOT NULL UNIQUE,
    file_name     VARCHAR(120) NOT NULL,
    size_bytes    BIGINT       NOT NULL CHECK (size_bytes > 0),
    sha256        CHAR(64)     NOT NULL,
    uploaded_at   TIMESTAMPTZ  NOT NULL
);

-- Objects that may exist in storage but belong to no CV: uploads in progress
-- (or that failed halfway) and replaced or deleted files. A job deletes them
-- once due, so a crash never leaves a file behind forever.
CREATE TABLE cv_pending_deletes
(
    object_key VARCHAR(100) PRIMARY KEY,
    size_bytes BIGINT      NOT NULL,
    due_at     TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_cv_pending_deletes_due ON cv_pending_deletes (due_at);

-- Uploads and downloads per UTC day. scope is a user id, or 'all'.
CREATE TABLE cv_usage
(
    scope VARCHAR(36) NOT NULL,
    kind  VARCHAR(10) NOT NULL,
    day   DATE        NOT NULL,
    used  INTEGER     NOT NULL,

    PRIMARY KEY (scope, kind, day)
);
