ALTER TABLE users
    ADD COLUMN mail_language text NOT NULL DEFAULT 'en'
        CONSTRAINT users_mail_language_check CHECK (mail_language IN ('en', 'de'));
