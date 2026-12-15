CREATE TABLE event_attendee (
    event_id uuid NOT NULL REFERENCES event,
    user_id uuid NOT NULL REFERENCES app_user,
    PRIMARY KEY(event_id,user_id)
);
CREATE INDEX event_attendee_user ON event_attendee(user_id,event_id);

CREATE TABLE event_invitation (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES event,
    created_by uuid NOT NULL REFERENCES app_user,
    token_hash varchar(64) NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    revoked boolean NOT NULL DEFAULT false,
    accepted_by uuid REFERENCES app_user,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX event_invitation_event ON event_invitation(event_id,created_at,id);
CREATE INDEX event_invitation_issuer_pending ON event_invitation(created_by,event_id)
    WHERE accepted_by IS NULL AND NOT revoked;
