-- Migration 1: the users table.
--
-- Flyway runs every file in this folder once, in version order (V1, V2, ...), and records
-- which ones already ran in its own table "flyway_schema_history". Never edit a migration
-- that has already run: add a new file (V2__..., V3__...) for every change instead.

CREATE TABLE users (
    id            VARCHAR(40)  PRIMARY KEY,            -- e.g. "usr_3f2a..."
    name          VARCHAR(100) NOT NULL,
    email         VARCHAR(254) NOT NULL UNIQUE,        -- stored in lowercase; UNIQUE = no two accounts per email
    password_hash VARCHAR(100) NOT NULL,               -- bcrypt hash, never the password itself
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
