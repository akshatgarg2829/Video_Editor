-- Montages of up to 20 clips: the joined clips' ids are kept in the job's options, which need more room.
ALTER TABLE edit_jobs ALTER COLUMN options SET DATA TYPE VARCHAR(2000);
