ALTER TABLE organization_invitation
    ADD COLUMN reusable boolean NOT NULL DEFAULT false,
    ALTER COLUMN expires_at DROP NOT NULL,
    ADD CONSTRAINT organization_invitation_scope CHECK (
        (NOT reusable AND expires_at IS NOT NULL)
        OR (reusable AND NOT can_manage AND NOT can_organize AND event_id IS NULL AND accepted_by IS NULL)
    );

CREATE UNIQUE INDEX current_organization_group_link ON organization_invitation(organization_id)
    WHERE reusable AND NOT revoked;

-- Removal applies to the distributed link, regardless of how the member originally joined.
CREATE TABLE organization_link_block (
    id uuid PRIMARY KEY,
    invitation_id uuid NOT NULL REFERENCES organization_invitation,
    user_id uuid NOT NULL REFERENCES app_user,
    UNIQUE (invitation_id, user_id)
);
