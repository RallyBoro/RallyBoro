-- Preserve exactly the former active creator-owners. Never elevate an arbitrary manager.
ALTER TABLE membership RENAME COLUMN creator TO is_owner;
UPDATE membership SET is_owner = false WHERE is_owner AND NOT can_manage;
ALTER TABLE membership ADD CONSTRAINT owner_manages CHECK (NOT is_owner OR can_manage);
CREATE INDEX organization_owners ON membership(organization_id) WHERE is_owner;
