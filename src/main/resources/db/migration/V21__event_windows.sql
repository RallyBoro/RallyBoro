ALTER TABLE event ADD COLUMN starts_at timestamptz, ADD COLUMN ends_at timestamptz,
    ADD COLUMN first_published_at timestamptz, ADD COLUMN published_at timestamptz;

-- Preserve existing schedules, including overnight shifts. A legacy span longer
-- than 24 hours needs organizer review, never truncate a booked shift.
WITH bounds AS (
    SELECT j.event_id, min(s.starts_at) AS first_shift, max(s.ends_at) AS last_shift
    FROM job j JOIN shift s ON s.job_id = j.id
    WHERE NOT j.removed AND NOT s.removed GROUP BY j.event_id
)
UPDATE event e SET starts_at = b.first_shift, ends_at = b.last_shift
FROM bounds b WHERE e.id = b.event_id;

UPDATE event SET starts_at = event_date::timestamp AT TIME ZONE timezone,
    ends_at = least((event_date + 1)::timestamp AT TIME ZONE timezone,
                    (event_date::timestamp AT TIME ZONE timezone) + interval '24 hours')
WHERE starts_at IS NULL;
UPDATE event SET first_published_at = created_at, published_at = created_at WHERE visibility <> 'HIDDEN';
ALTER TABLE event ALTER COLUMN starts_at SET NOT NULL, ALTER COLUMN ends_at SET NOT NULL,
    ADD CONSTRAINT positive_event_duration CHECK (ends_at > starts_at);
