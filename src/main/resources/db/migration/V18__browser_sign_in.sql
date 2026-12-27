CREATE TABLE browser_sign_in (
    token_hash varchar(64) PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    auth_version integer NOT NULL,
    link_id uuid REFERENCES external_identity(link_id) ON DELETE CASCADE,
    signed_in_at timestamptz NOT NULL,
    renewed_at timestamptz NOT NULL
);
CREATE INDEX browser_sign_in_user ON browser_sign_in(user_id);
CREATE INDEX browser_sign_in_link ON browser_sign_in(link_id);
CREATE INDEX browser_sign_in_renewal ON browser_sign_in(renewed_at);
