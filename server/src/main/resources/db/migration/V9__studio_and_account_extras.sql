-- Account extras: email verification, profile photo, plan, Google sign-in, and the user's
-- settings (one small JSON text, so a new setting doesn't need a database change).
ALTER TABLE users ADD COLUMN email_verified BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN avatar_key VARCHAR(200);
ALTER TABLE users ADD COLUMN plan VARCHAR(20) NOT NULL DEFAULT 'free';
ALTER TABLE users ADD COLUMN plan_expires_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN google_sub VARCHAR(64);
ALTER TABLE users ADD COLUMN settings VARCHAR(2000) NOT NULL DEFAULT '';
CREATE UNIQUE INDEX users_google_sub_idx ON users (google_sub);

-- Projects: a folder, which edit version is shown, and the title/description/tags to post with.
ALTER TABLE projects ADD COLUMN folder VARCHAR(60);
ALTER TABLE projects ADD COLUMN current_job_id VARCHAR(40);
ALTER TABLE projects ADD COLUMN publish_title VARCHAR(200);
ALTER TABLE projects ADD COLUMN publish_description VARCHAR(5000);
ALTER TABLE projects ADD COLUMN publish_tags VARCHAR(500);

-- An edit made by hand in the Editor (clips, speed, captions, text, music) as JSON;
-- null for edits the AI planned.
ALTER TABLE edit_jobs ADD COLUMN manual TEXT;

-- One-time codes: "reset" (forgot password) or "verify" (confirm your email).
ALTER TABLE password_resets ADD COLUMN purpose VARCHAR(20) NOT NULL DEFAULT 'reset';

-- Google Play subscriptions, one row per purchase token.
CREATE TABLE purchases (
    purchase_token VARCHAR(500) PRIMARY KEY,
    user_id        VARCHAR(40)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    product_id     VARCHAR(100) NOT NULL,
    expires_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX purchases_user_idx ON purchases (user_id);
