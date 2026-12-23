-- A null organization identifies a personal key, restricted to volunteer operations.
ALTER TABLE agent_token ALTER COLUMN organization_id DROP NOT NULL,
    ADD COLUMN last_used_at timestamptz;
