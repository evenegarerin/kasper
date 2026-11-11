ALTER TABLE user_email DROP CONSTRAINT user_email_email_key;

ALTER TABLE user_email ADD CONSTRAINT user_email_user_id_email_key UNIQUE (user_id, email);

CREATE UNIQUE INDEX user_email_verified_email_idx ON user_email (email) WHERE verified_at IS NOT NULL;

CREATE INDEX user_email_email_idx ON user_email (email);
