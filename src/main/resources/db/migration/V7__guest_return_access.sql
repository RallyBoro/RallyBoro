ALTER TABLE event_invitation ADD COLUMN allow_guests boolean NOT NULL DEFAULT false;
CREATE TABLE guest_access (
    user_id uuid PRIMARY KEY REFERENCES app_user,
    event_id uuid NOT NULL REFERENCES event,
    token_hash varchar(64) NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX guest_access_event ON guest_access(event_id,user_id);
