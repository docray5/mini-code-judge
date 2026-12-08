CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username VARCHAR(50)  NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN'))
);

ALTER TABLE submissions ADD COLUMN user_id UUID NOT NULL REFERENCES users (id);

CREATE UNIQUE INDEX uq_users_username ON users (username);

CREATE INDEX idx_submissions_user_created_at ON submissions (user_id, created_at DESC);

CREATE UNIQUE INDEX uq_submissions_one_queued_per_user ON submissions (user_id) WHERE status = 'QUEUED';