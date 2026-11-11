ALTER TABLE users ADD COLUMN unsubscribe_token text;

ALTER TABLE users ADD CONSTRAINT users_unsubscribe_token_key UNIQUE (unsubscribe_token);
