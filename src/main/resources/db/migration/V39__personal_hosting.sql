-- A personal workspace has an immutable account owner instead of shared memberships.
ALTER TABLE organization ADD COLUMN personal_owner_id uuid UNIQUE REFERENCES app_user(id);
