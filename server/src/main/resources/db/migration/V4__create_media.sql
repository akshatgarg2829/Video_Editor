-- Migration 4: media, one row per video file a user uploads.
--
-- A row is created *before* the file is uploaded (status 'pending'), so the server can hand
-- out an upload link for it. When the app reports the upload finished and the server has
-- checked the file is really there, the status becomes 'ready'.
--
-- The video itself is NOT stored in the database (databases are bad at big files): it lives
-- in file storage under storage_key, either a folder on this computer or an S3 bucket.

CREATE TABLE media (
    id               VARCHAR(40)  PRIMARY KEY,                  -- e.g. "med_4f1a..."
    user_id          VARCHAR(40)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    file_name        VARCHAR(255) NOT NULL,                     -- the name on the phone, for display
    content_type     VARCHAR(100) NOT NULL,                     -- e.g. "video/mp4"
    size_bytes       BIGINT       NOT NULL CHECK (size_bytes > 0),
    duration_seconds INTEGER      NOT NULL CHECK (duration_seconds >= 0),
    storage_key      VARCHAR(200) NOT NULL UNIQUE,              -- where the file is in storage
    status           VARCHAR(20)  NOT NULL CHECK (status IN ('pending', 'ready')),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    uploaded_at      TIMESTAMP WITH TIME ZONE                   -- null until the upload is confirmed
);

CREATE INDEX media_user_idx ON media (user_id, created_at DESC);
