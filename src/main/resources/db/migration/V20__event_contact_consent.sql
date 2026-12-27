CREATE TABLE event_contact_consent (
    participant_id uuid NOT NULL REFERENCES participant ON DELETE CASCADE,
    event_id uuid NOT NULL REFERENCES event ON DELETE CASCADE,
    phone boolean NOT NULL,
    email boolean NOT NULL,
    PRIMARY KEY (participant_id, event_id),
    CHECK (phone OR email)
);
