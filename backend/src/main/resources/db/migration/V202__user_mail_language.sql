ALTER TABLE users
    ADD COLUMN IF NOT EXISTS mail_language text NOT NULL DEFAULT 'en';

ALTER TABLE users
    DROP CONSTRAINT IF EXISTS users_mail_language_check;

ALTER TABLE users
    ADD CONSTRAINT users_mail_language_check CHECK (mail_language IN ('en', 'de'));
