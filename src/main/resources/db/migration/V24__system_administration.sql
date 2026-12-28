CREATE TABLE system_admin_audit (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization(id),
    actor_id uuid NOT NULL REFERENCES app_user(id),
    action varchar(50) NOT NULL,
    created_at timestamptz NOT NULL
);

CREATE INDEX system_admin_audit_history
    ON system_admin_audit (organization_id, created_at DESC, id DESC);
