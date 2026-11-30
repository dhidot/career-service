-- Dashboard queries are owner-wide (across all of a user's applications).
-- Additive only, so an older image still starts on this schema.

-- Upcoming scheduled steps: WHERE owner_user_id = ? AND scheduled_at >= ? ORDER BY scheduled_at
CREATE INDEX idx_application_steps_owner_scheduled
    ON application_steps (owner_user_id, scheduled_at)
    WHERE scheduled_at IS NOT NULL;

-- Recent activity: WHERE owner_user_id = ? ORDER BY occurred_at DESC LIMIT n
CREATE INDEX idx_application_events_owner_time
    ON application_events (owner_user_id, occurred_at DESC);
