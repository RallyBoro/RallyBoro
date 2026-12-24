-- Existing keys retain their original scope. New series invitations create a
-- separate, independently removable attendee grant for each occurrence.
ALTER TABLE guest_access ADD COLUMN series_access boolean NOT NULL DEFAULT false;

ALTER TABLE app_user ADD COLUMN contact_phone bytea, ADD COLUMN contact_email bytea;
ALTER TABLE membership ADD COLUMN share_phone boolean NOT NULL DEFAULT false,
                       ADD COLUMN share_email boolean NOT NULL DEFAULT false;
ALTER TABLE app_user ADD COLUMN contact_revision integer NOT NULL DEFAULT 0;

-- Ownership follows the creator's active management membership. Never infer
-- an owner from a name, a grant, or an arbitrary member of an imported org.
ALTER TABLE membership ADD COLUMN creator boolean NOT NULL DEFAULT false;
UPDATE membership m SET creator = true
WHERE EXISTS (SELECT 1 FROM access_audit a WHERE a.organization_id=m.organization_id
              AND a.actor_id=m.user_id AND a.action='ORGANIZATION_CREATED');
