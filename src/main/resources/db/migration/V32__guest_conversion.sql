-- The original attendee grant, regardless of identity type, authorizes future dates.
ALTER TABLE event_attendee ADD COLUMN series_source boolean NOT NULL DEFAULT false;
UPDATE event_attendee a SET series_source = true
FROM guest_access g WHERE a.user_id=g.user_id AND a.event_id=g.event_id AND g.series_access;
ALTER TABLE guest_access DROP COLUMN series_access;
-- Retain the disabled digest so it cannot be reissued for a different guest.
ALTER TABLE guest_access ADD COLUMN converted boolean NOT NULL DEFAULT false;

-- An ended shift may have been attended under both identities. Preserve both records.
ALTER TABLE registration ADD COLUMN historical_duplicate boolean NOT NULL DEFAULT false;
DROP INDEX registration_active_participant_shift;
CREATE UNIQUE INDEX registration_active_participant_shift ON registration(participant_id,shift_id)
    WHERE status='CONFIRMED' AND NOT historical_duplicate;

CREATE TABLE guest_conversion (
    guest_id uuid PRIMARY KEY REFERENCES app_user,
    account_id uuid NOT NULL REFERENCES app_user,
    guest_name text NOT NULL,
    converted_at timestamptz NOT NULL,
    CHECK (guest_id <> account_id)
);
CREATE INDEX guest_conversion_account ON guest_conversion(account_id);
