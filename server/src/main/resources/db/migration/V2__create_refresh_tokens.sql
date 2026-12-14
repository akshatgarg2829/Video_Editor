-- Migration 2: refresh tokens.
--
-- An access token (JWT) lasts 1 hour. A refresh token lasts 30 days and is used only to get
-- a new access token, so users stay logged in without typing their password again.
--
-- We never store the token itself, only its SHA-256 hash: if someone steals a copy of this
-- table, they still can't use the tokens in it (same idea as password hashes).

CREATE TABLE refresh_tokens (
    id          VARCHAR(40) PRIMARY KEY,                      -- e.g. "rt_8c1f..."
    user_id     VARCHAR(40) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id   VARCHAR(40) NOT NULL,                         -- all tokens of one login share this
    token_hash  VARCHAR(64) NOT NULL UNIQUE,                  -- SHA-256 of the token, in hex
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at  TIMESTAMP WITH TIME ZONE                      -- set when used or logged out; NULL = still usable
);

-- Indexes make lookups fast: "all tokens of this login" and "all tokens of this user".
CREATE INDEX refresh_tokens_family_idx ON refresh_tokens (family_id);
CREATE INDEX refresh_tokens_user_idx ON refresh_tokens (user_id);
