ALTER TABLE app_user ADD COLUMN calendar_id uuid,
    ADD COLUMN calendar_hash varchar(64),
    ADD CONSTRAINT paired_calendar_fields CHECK ((calendar_id IS NULL) = (calendar_hash IS NULL));
CREATE UNIQUE INDEX calendar_credentials ON app_user(calendar_hash) WHERE calendar_hash IS NOT NULL;
CREATE INDEX upcoming_calendar_bookings ON registration(participant_id, booked_end) WHERE status='CONFIRMED';
