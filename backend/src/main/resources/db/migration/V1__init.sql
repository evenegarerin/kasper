-- Kasper initial schema (PostgreSQL 17).
-- Later migrations: V100+ (ingest/repo), V200+ (matching/notification).

-- ---------------------------------------------------------------------------
-- Users and authentication
-- ---------------------------------------------------------------------------

CREATE TABLE users (
    id            bigserial PRIMARY KEY,
    password_hash text        NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE user_email (
    id          bigserial PRIMARY KEY,
    user_id     bigint      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    email       text        NOT NULL UNIQUE CHECK (email = lower(email)),
    is_primary  boolean     NOT NULL DEFAULT false,
    verified_at timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX user_email_user_id_idx ON user_email (user_id);
-- At most one primary email per user.
CREATE UNIQUE INDEX user_email_one_primary_idx ON user_email (user_id) WHERE is_primary;

CREATE TABLE email_verification_token (
    token_hash    text PRIMARY KEY,
    user_email_id bigint      NOT NULL REFERENCES user_email (id) ON DELETE CASCADE,
    expires_at    timestamptz NOT NULL,
    used_at       timestamptz
);

CREATE INDEX email_verification_token_user_email_id_idx ON email_verification_token (user_email_id);

CREATE TABLE password_reset_token (
    token_hash text PRIMARY KEY,
    user_id    bigint      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz
);

CREATE INDEX password_reset_token_user_id_idx ON password_reset_token (user_id);

CREATE TABLE api_token (
    id           bigserial PRIMARY KEY,
    user_id      bigint      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name         text        NOT NULL,
    token_hash   text        NOT NULL UNIQUE,
    created_at   timestamptz NOT NULL DEFAULT now(),
    last_used_at timestamptz
);

CREATE INDEX api_token_user_id_idx ON api_token (user_id);

-- ---------------------------------------------------------------------------
-- Repositories, branches and the technology graph
-- ---------------------------------------------------------------------------

CREATE TABLE repository (
    id                    bigserial PRIMARY KEY,
    user_id               bigint      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    normalized_remote_url text        NOT NULL,
    remote_url            text        NOT NULL,
    created_at            timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, normalized_remote_url)
);

CREATE TABLE branch (
    id            bigserial PRIMARY KEY,
    repository_id bigint NOT NULL REFERENCES repository (id) ON DELETE CASCADE,
    name          text   NOT NULL,
    last_commit   text,
    last_scan_at  timestamptz,
    UNIQUE (repository_id, name)
);

-- Stored once globally across all users.
CREATE TABLE technology (
    id              bigserial PRIMARY KEY,
    kind            text        NOT NULL,
    ecosystem       text        NOT NULL,
    name            text        NOT NULL,
    version         text        NOT NULL DEFAULT '',
    purl            text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    last_checked_at timestamptz,
    UNIQUE (kind, ecosystem, name, version)
);

CREATE INDEX technology_ecosystem_name_idx ON technology (ecosystem, name);

-- Inverted index used for global matching: which branches use a technology.
CREATE TABLE branch_technology (
    branch_id     bigint  NOT NULL REFERENCES branch (id) ON DELETE CASCADE,
    technology_id bigint  NOT NULL REFERENCES technology (id) ON DELETE CASCADE,
    direct        boolean NOT NULL,
    PRIMARY KEY (branch_id, technology_id)
);

CREATE INDEX branch_technology_technology_id_idx ON branch_technology (technology_id);

CREATE TABLE branch_edge (
    branch_id            bigint NOT NULL REFERENCES branch (id) ON DELETE CASCADE,
    parent_technology_id bigint NOT NULL REFERENCES technology (id) ON DELETE CASCADE,
    child_technology_id  bigint NOT NULL REFERENCES technology (id) ON DELETE CASCADE,
    PRIMARY KEY (branch_id, parent_technology_id, child_technology_id)
);

CREATE TABLE scan (
    id              bigserial PRIMARY KEY,
    branch_id       bigint      NOT NULL REFERENCES branch (id) ON DELETE CASCADE,
    commit          text        NOT NULL,
    schema_version  int         NOT NULL,
    scanner_version text        NOT NULL,
    received_at     timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX scan_branch_id_received_at_idx ON scan (branch_id, received_at DESC);

-- ---------------------------------------------------------------------------
-- Vulnerabilities and end-of-life data
-- ---------------------------------------------------------------------------

CREATE TABLE advisory (
    id          text PRIMARY KEY,
    source      text        NOT NULL,
    ecosystem   text        NOT NULL,
    package     text        NOT NULL,
    summary     text        NOT NULL DEFAULT '',
    severity    text,
    url         text,
    modified_at timestamptz NOT NULL,
    raw         jsonb       NOT NULL
);

CREATE TABLE technology_advisory (
    technology_id bigint      NOT NULL REFERENCES technology (id) ON DELETE CASCADE,
    advisory_id   text        NOT NULL REFERENCES advisory (id) ON DELETE CASCADE,
    first_seen_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (technology_id, advisory_id)
);

CREATE INDEX technology_advisory_advisory_id_idx ON technology_advisory (advisory_id);

CREATE TABLE technology_eol (
    technology_id bigint PRIMARY KEY REFERENCES technology (id) ON DELETE CASCADE,
    product       text        NOT NULL,
    cycle         text        NOT NULL,
    eol_date      date,
    is_eol        boolean     NOT NULL,
    checked_at    timestamptz NOT NULL
);

-- ---------------------------------------------------------------------------
-- Notifications
-- ---------------------------------------------------------------------------

CREATE TABLE notification (
    id         bigserial PRIMARY KEY,
    user_id    bigint      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind       text        NOT NULL,
    payload    jsonb       NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    sent_at    timestamptz
);

CREATE INDEX notification_user_id_idx ON notification (user_id);
CREATE INDEX notification_unsent_idx ON notification (created_at) WHERE sent_at IS NULL;

CREATE TABLE notification_setting (
    id            bigserial PRIMARY KEY,
    user_id       bigint NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    repository_id bigint REFERENCES repository (id) ON DELETE CASCADE,
    mode          text   NOT NULL CHECK (mode IN ('EVERY_SCAN', 'FINDINGS_ONLY', 'DAILY_DIGEST', 'OFF'))
);

-- One user-wide default and at most one override per repository.
CREATE UNIQUE INDEX notification_setting_user_default_idx
    ON notification_setting (user_id) WHERE repository_id IS NULL;
CREATE UNIQUE INDEX notification_setting_user_repository_idx
    ON notification_setting (user_id, repository_id) WHERE repository_id IS NOT NULL;

-- ---------------------------------------------------------------------------
-- Jobs
-- ---------------------------------------------------------------------------

CREATE TABLE job_cursor (
    name       text PRIMARY KEY,
    value      text        NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- ShedLock (net.javacrumbs.shedlock) lock table.
CREATE TABLE shedlock (
    name       varchar(64)  PRIMARY KEY,
    lock_until timestamptz  NOT NULL,
    locked_at  timestamptz  NOT NULL,
    locked_by  varchar(255) NOT NULL
);
