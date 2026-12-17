-- Caption lines a user corrected or confirmed in the Editor: (footage, time span, the right text).
-- They become training examples for a better speech-to-text model (see training/whisper-hinglish).
-- Collected only for accounts listed in TRAINING_COLLECT_EMAILS.
CREATE TABLE caption_samples (
    id          VARCHAR(40)  PRIMARY KEY,
    user_id     VARCHAR(40)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    source_key  VARCHAR(200) NOT NULL,          -- where the footage is in storage
    start_ms    INTEGER      NOT NULL CHECK (start_ms >= 0),
    end_ms      INTEGER      NOT NULL CHECK (end_ms > start_ms),
    text        VARCHAR(500) NOT NULL,
    language    VARCHAR(10)  NOT NULL,          -- "en", "hi", or "auto"
    origin      VARCHAR(20)  NOT NULL,          -- "corrected" or "confirmed"
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE UNIQUE INDEX caption_samples_span_idx ON caption_samples (user_id, source_key, start_ms, end_ms);
