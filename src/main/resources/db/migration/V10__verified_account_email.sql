-- Only verified addresses are persisted. Pending codes and reset links expire in memory.
ALTER TABLE local_credential ADD COLUMN verified_email bytea;

-- A keyed lookup tag is sufficient for guests. NULL denotes a legacy return key.
ALTER TABLE guest_access ADD COLUMN email_tag varchar(64), ADD COLUMN expires_at timestamptz,
    ADD CONSTRAINT guest_email_session CHECK ((email_tag IS NULL) = (expires_at IS NULL));
CREATE INDEX guest_email_tag ON guest_access(email_tag) WHERE email_tag IS NOT NULL;
