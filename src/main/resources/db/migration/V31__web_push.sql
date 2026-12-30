CREATE TABLE push_device (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user ON DELETE CASCADE,
    browser_hash varchar(64) UNIQUE REFERENCES browser_sign_in ON DELETE CASCADE,
    guest_hash varchar(64),
    endpoint_hash varchar(64) NOT NULL UNIQUE,
    sealed_endpoint bytea NOT NULL,
    CHECK ((browser_hash IS NULL) <> (guest_hash IS NULL))
);
CREATE INDEX push_device_owner ON push_device(user_id);

CREATE TABLE push_delivery (
    id uuid PRIMARY KEY,
    operation_id uuid NOT NULL,
    device_id uuid NOT NULL REFERENCES push_device ON DELETE CASCADE,
    event_id uuid NOT NULL REFERENCES event ON DELETE CASCADE,
    due_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    UNIQUE(operation_id,device_id)
);
CREATE INDEX push_due ON push_delivery(due_at);
