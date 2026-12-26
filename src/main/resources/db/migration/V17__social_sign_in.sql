-- A session references a particular link, so disconnecting and reconnecting cannot revive it.
ALTER TABLE external_identity ADD COLUMN link_id uuid NOT NULL DEFAULT gen_random_uuid() UNIQUE;
CREATE INDEX external_identity_user ON external_identity(user_id);
