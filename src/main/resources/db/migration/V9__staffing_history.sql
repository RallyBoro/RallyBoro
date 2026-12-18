ALTER TABLE job ADD COLUMN revision integer NOT NULL DEFAULT 0;
ALTER TABLE shift ADD COLUMN revision integer NOT NULL DEFAULT 0;

ALTER TABLE registration
    ADD COLUMN booked_job varchar(120),
    ADD COLUMN booked_start timestamptz,
    ADD COLUMN booked_end timestamptz,
    ADD COLUMN booked_zone varchar(80),
    ADD COLUMN reconstructed boolean NOT NULL DEFAULT false;

-- Earlier cancelled shifts may have changed. Label their best available values.
UPDATE registration r
SET booked_job = j.name, booked_start = s.starts_at, booked_end = s.ends_at,
    booked_zone = e.timezone, reconstructed = true
FROM shift s JOIN job j ON j.id = s.job_id JOIN event e ON e.id = j.event_id
WHERE s.id = r.shift_id;

ALTER TABLE registration
    ALTER COLUMN booked_job SET NOT NULL,
    ALTER COLUMN booked_start SET NOT NULL,
    ALTER COLUMN booked_end SET NOT NULL,
    ALTER COLUMN booked_zone SET NOT NULL;

CREATE INDEX job_event ON job(event_id);
CREATE INDEX shift_job ON shift(job_id);
CREATE INDEX agent_token_owner_expiry ON agent_token(user_id, expires_at DESC);
