-- Matching and notification support (range V200-V299).

-- Outbox delivery attempts; rows are given up (marked sent) after 5 failed attempts.
ALTER TABLE notification ADD COLUMN attempts int NOT NULL DEFAULT 0;

CREATE INDEX notification_unsent_kind_idx ON notification (kind, user_id) WHERE sent_at IS NULL;

-- Fingerprint of the findings last reported for a branch (FINDINGS_ONLY / DAILY_DIGEST dedup).
CREATE TABLE branch_report_state (
    branch_id   bigint PRIMARY KEY REFERENCES branch (id) ON DELETE CASCADE,
    fingerprint text        NOT NULL,
    reported_at timestamptz NOT NULL
);

-- One hook-update notice per user and hook version.
CREATE TABLE hook_update_notice (
    user_id      bigint      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    hook_version int         NOT NULL,
    created_at   timestamptz NOT NULL,
    PRIMARY KEY (user_id, hook_version)
);

-- Daily OSV safety net picks the least recently checked technologies first.
CREATE INDEX technology_last_checked_at_idx ON technology (last_checked_at NULLS FIRST);
