-- Migration 7: captions (speech turned into text, with timings).
--
-- A job can now ask for captions. After the video is edited, the server listens to the edited
-- video with Whisper (speech-to-text) and stores what was said, split into short lines that fit
-- on screen. Captions belong to a video file: they are kept for the edited video (its media id),
-- so their timings match that video exactly.
--
-- Two tables instead of one, so facts about the whole track (its language) aren't repeated on
-- every line:
--   caption_tracks    one row per captioned video
--   caption_segments  one row per line of text, in order

ALTER TABLE edit_jobs ADD COLUMN captions BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE caption_tracks (
    media_id    VARCHAR(40) PRIMARY KEY REFERENCES media (id) ON DELETE CASCADE,  -- the captioned video
    user_id     VARCHAR(40) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    language    VARCHAR(10) NOT NULL,                                              -- e.g. 'en', 'hi'
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE caption_segments (
    media_id    VARCHAR(40)  NOT NULL REFERENCES caption_tracks (media_id) ON DELETE CASCADE,
    position    INTEGER      NOT NULL,                     -- 0, 1, 2... the order on screen
    start_ms    INTEGER      NOT NULL CHECK (start_ms >= 0),
    end_ms      INTEGER      NOT NULL CHECK (end_ms >= start_ms),
    text        VARCHAR(500) NOT NULL,
    PRIMARY KEY (media_id, position)
);
