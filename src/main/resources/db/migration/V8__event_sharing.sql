ALTER TABLE event_invitation
    ADD COLUMN reusable boolean NOT NULL DEFAULT false,
    ALTER COLUMN expires_at DROP NOT NULL,
    ADD CONSTRAINT invitation_mode CHECK (
        (reusable AND accepted_by IS NULL) OR (NOT reusable AND expires_at IS NOT NULL)
    );
CREATE UNIQUE INDEX event_one_share_link ON event_invitation(event_id)
    WHERE reusable AND NOT revoked;

-- A receipt survives attendee removal so a retry cannot restore access.
CREATE TABLE event_link_claim (
    id uuid PRIMARY KEY,
    invitation_id uuid NOT NULL REFERENCES event_invitation,
    user_id uuid NOT NULL REFERENCES app_user,
    UNIQUE (invitation_id, user_id)
);
