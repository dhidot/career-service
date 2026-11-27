-- Job applications (MVP P5, docs: careertrack-arah-produk.md section 5).
-- owner_user_id is the Auth user's UUID taken from the access token's sub.
-- There is deliberately no foreign key: users live in Auth's database.
CREATE TABLE applications
(
    id             UUID PRIMARY KEY,
    owner_user_id  UUID         NOT NULL,
    company_name   VARCHAR(150) NOT NULL,
    position_title VARCHAR(150) NOT NULL,
    job_url        VARCHAR(2048),
    location       VARCHAR(150),
    work_mode      VARCHAR(16),
    status         VARCHAR(16)  NOT NULL,
    applied_at     DATE,
    archived_at    TIMESTAMPTZ,
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL,

    CONSTRAINT chk_applications_status CHECK (status IN (
        'WISHLIST', 'APPLIED', 'IN_PROCESS', 'OFFER', 'ACCEPTED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT chk_applications_work_mode CHECK (
        work_mode IS NULL OR work_mode IN ('ONSITE', 'HYBRID', 'REMOTE')),
    CONSTRAINT chk_applications_company_not_blank CHECK (length(trim(company_name)) > 0),
    CONSTRAINT chk_applications_position_not_blank CHECK (length(trim(position_title)) > 0)
);

-- Every query is scoped to one owner; most lists show active records,
-- newest activity first.
CREATE INDEX idx_applications_owner_updated
    ON applications (owner_user_id, updated_at DESC);

CREATE INDEX idx_applications_owner_status
    ON applications (owner_user_id, status);
