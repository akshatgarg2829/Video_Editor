-- Migration 5: edit jobs, one row per AI edit the server runs.
--
-- The app creates a job (status 'queued'); a background worker on the server picks it up
-- ('running'), reports its stage and progress here as it goes, and ends with 'done' (and the
-- edited video in output_media_id) or 'failed' (with a message in error). Because the progress
-- lives in the database, closing the app, or even restarting the server, doesn't lose it.

CREATE TABLE edit_jobs (
    id               VARCHAR(40)   PRIMARY KEY,                   -- e.g. "job_7c1e..."
    user_id          VARCHAR(40)   NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    project_id       VARCHAR(40)   NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    media_id         VARCHAR(40)   NOT NULL REFERENCES media (id) ON DELETE CASCADE,   -- the footage
    aspect_ratio     VARCHAR(20)   NOT NULL CHECK (aspect_ratio IN ('landscape', 'portrait', 'square')),
    target_seconds   INTEGER       CHECK (target_seconds > 0),    -- null: keep everything
    remove_silences  BOOLEAN       NOT NULL,
    brief            VARCHAR(2000) NOT NULL,                      -- what the user asked for
    status           VARCHAR(20)   NOT NULL CHECK (status IN ('queued', 'running', 'done', 'failed')),
    stage            VARCHAR(30)   NOT NULL,                      -- e.g. 'finding_silences'
    progress         INTEGER       NOT NULL CHECK (progress BETWEEN 0 AND 100),
    error            VARCHAR(500),                                -- why it failed
    output_media_id  VARCHAR(40)   REFERENCES media (id) ON DELETE SET NULL,           -- the edited video
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    started_at       TIMESTAMP WITH TIME ZONE,
    finished_at      TIMESTAMP WITH TIME ZONE
);

-- The worker asks "what's the oldest queued job?"; the app asks "what's this user's job?".
CREATE INDEX edit_jobs_status_idx ON edit_jobs (status, created_at);
CREATE INDEX edit_jobs_user_idx ON edit_jobs (user_id, created_at DESC);
