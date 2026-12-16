-- The AI edit engine: each job remembers the edit type and the tools that were on, and
-- after it's done, what the engine did (a JSON summary with title, tags and suggestions).
-- "export" jobs re-render a finished edit in another size or frame rate.
ALTER TABLE edit_jobs ADD COLUMN edit_type VARCHAR(20) NOT NULL DEFAULT 'youtube';
ALTER TABLE edit_jobs ADD COLUMN options VARCHAR(500) NOT NULL DEFAULT '';
ALTER TABLE edit_jobs ADD COLUMN kind VARCHAR(20) NOT NULL DEFAULT 'edit';
ALTER TABLE edit_jobs ADD COLUMN summary TEXT;

-- True when the captions are drawn into the picture (the app then doesn't draw them again).
ALTER TABLE media ADD COLUMN burned_captions BOOLEAN NOT NULL DEFAULT FALSE;

-- "Your edit is ready", "Export finished"... shown on the Notifications screen.
CREATE TABLE notifications (
    id          VARCHAR(40)  PRIMARY KEY,
    user_id     VARCHAR(40)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind        VARCHAR(30)  NOT NULL,                     -- edit_ready, edit_failed, export_ready, welcome
    title       VARCHAR(200) NOT NULL,
    body        VARCHAR(500) NOT NULL,
    project_id  VARCHAR(40),                               -- what tapping it opens (may be gone)
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    read_at     TIMESTAMP WITH TIME ZONE                   -- null until seen
);
CREATE INDEX notifications_user_idx ON notifications (user_id, created_at DESC);

-- "Forgot password": a one-time code, stored hashed like passwords, valid for 30 minutes.
CREATE TABLE password_resets (
    id          VARCHAR(40)  PRIMARY KEY,
    user_id     VARCHAR(40)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    code_hash   VARCHAR(100) NOT NULL,
    attempts    INTEGER      NOT NULL DEFAULT 0,
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at     TIMESTAMP WITH TIME ZONE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX password_resets_user_idx ON password_resets (user_id, created_at DESC);
