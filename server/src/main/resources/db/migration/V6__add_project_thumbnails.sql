-- Migration 6: a thumbnail for each project.
--
-- The picture itself (a small JPEG) is kept in file storage, like the videos; the project row
-- only remembers where (its storage key). NULL until the first frame has been taken, e.g. the
-- demo sample projects never get one.

ALTER TABLE projects ADD COLUMN thumbnail_key VARCHAR(200);
