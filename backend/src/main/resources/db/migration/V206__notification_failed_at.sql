ALTER TABLE notification ADD COLUMN failed_at timestamptz;

CREATE INDEX notification_finished_idx ON notification (coalesce(sent_at, failed_at)) WHERE sent_at IS NOT NULL OR failed_at IS NOT NULL;
