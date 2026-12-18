-- Phones that can receive push notifications: one row per Firebase Cloud Messaging token.
-- A token belongs to one app install; if another account logs in on that phone, the row moves to it.
CREATE TABLE device_tokens (
    token       VARCHAR(512) PRIMARY KEY,
    user_id     VARCHAR(40)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    platform    VARCHAR(16)  NOT NULL,          -- "android" or "ios"
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX device_tokens_user_idx ON device_tokens (user_id);
