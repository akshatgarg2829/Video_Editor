-- Migration 3: projects, one row per video a user is editing.
--
-- Every project belongs to one user (user_id). Every query filters on it, so a user can only
-- ever see and change their own projects. Deleting a user deletes their projects (CASCADE).

CREATE TABLE projects (
    id                      VARCHAR(40)  PRIMARY KEY,                  -- e.g. "prj_9b2c..."
    user_id                 VARCHAR(40)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    title                   VARCHAR(120) NOT NULL,
    type                    VARCHAR(20)  NOT NULL CHECK (type IN ('youtube', 'shorts', 'gaming', 'podcast')),
    status                  VARCHAR(20)  NOT NULL CHECK (status IN ('draft', 'editing', 'ready')),
    aspect_ratio            VARCHAR(20)  NOT NULL CHECK (aspect_ratio IN ('landscape', 'portrait', 'square')),
    duration_seconds        INTEGER      NOT NULL CHECK (duration_seconds >= 0),       -- the edited video
    source_duration_seconds INTEGER      NOT NULL CHECK (source_duration_seconds >= 0), -- the raw footage
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL
);

-- The project list is "this user's projects, newest first": this index makes exactly that fast.
CREATE INDEX projects_user_updated_idx ON projects (user_id, updated_at DESC);
