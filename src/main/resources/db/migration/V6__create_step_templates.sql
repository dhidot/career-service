-- Reusable step lists (P6). Applying a template copies its names into
-- application_steps, so there is no link back: editing or deleting a
-- template never changes an application. Additive only.
CREATE TABLE step_templates
(
    id            UUID PRIMARY KEY,
    owner_user_id UUID         NOT NULL,
    name          VARCHAR(100) NOT NULL,
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,

    CONSTRAINT chk_step_templates_name_not_blank CHECK (length(trim(name)) > 0)
);

-- Names are unique per owner, ignoring case. Also serves the owner's list.
CREATE UNIQUE INDEX uq_step_templates_owner_name ON step_templates (owner_user_id, lower(name));

CREATE TABLE step_template_items
(
    template_id UUID         NOT NULL,
    position    INTEGER      NOT NULL,
    name        VARCHAR(100) NOT NULL,

    PRIMARY KEY (template_id, position),
    CONSTRAINT fk_step_template_items_template
        FOREIGN KEY (template_id) REFERENCES step_templates (id) ON DELETE CASCADE,
    CONSTRAINT chk_step_template_items_position CHECK (position >= 0),
    CONSTRAINT chk_step_template_items_name_not_blank CHECK (length(trim(name)) > 0)
);
