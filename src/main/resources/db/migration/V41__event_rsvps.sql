ALTER TABLE event
    ADD COLUMN rsvp_enabled boolean NOT NULL DEFAULT false,
    ADD COLUMN rsvp_guests boolean NOT NULL DEFAULT false,
    ADD COLUMN rsvp_guest_limit integer CHECK (rsvp_guest_limit > 0),
    ADD COLUMN rsvp_capacity integer CHECK (rsvp_capacity > 0);

CREATE TABLE event_rsvp (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES event ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES app_user,
    answer varchar(16) NOT NULL CHECK (answer IN ('ATTENDING','MAYBE','DECLINED')),
    guests integer NOT NULL CHECK (guests >= 0),
    awaiting boolean NOT NULL,
    version uuid NOT NULL,
    updated_at timestamptz NOT NULL,
    UNIQUE (event_id, user_id),
    CHECK (answer <> 'DECLINED' OR (guests = 0 AND NOT awaiting))
);
CREATE INDEX event_rsvp_person ON event_rsvp(user_id,event_id);
