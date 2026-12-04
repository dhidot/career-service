-- CV builder (P6): one draft per user, kept as checked JSON. The PDF is made
-- in the browser from this data. Additive only.
CREATE TABLE cv_drafts
(
    owner_user_id UUID PRIMARY KEY,
    content       JSONB       NOT NULL,
    -- Goes up by one on every save; a save that names an older number is refused,
    -- so two open tabs cannot silently overwrite each other.
    revision      INTEGER     NOT NULL CHECK (revision > 0),
    updated_at    TIMESTAMPTZ NOT NULL
);
