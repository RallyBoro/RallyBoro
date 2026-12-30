ALTER TABLE event
    ADD COLUMN original_published_start timestamptz,
    ADD COLUMN cancelled_at timestamptz,
    ADD COLUMN cancelled_by uuid REFERENCES app_user,
    ADD COLUMN cancellation_reason varchar(500),
    ADD COLUMN credit_restored boolean NOT NULL DEFAULT false,
    ADD CHECK (NOT credit_restored OR (credit_redeemed AND cancelled_at IS NOT NULL)),
    ADD CHECK (cancelled_at IS NULL OR (cancelled_by IS NOT NULL AND NOT signup_open AND NOT discoverable));
ALTER TABLE shift
    ADD COLUMN cancelled_at timestamptz,
    ADD COLUMN cancelled_by uuid REFERENCES app_user,
    ADD COLUMN cancellation_reason varchar(500);
ALTER TABLE registration ADD COLUMN cancelled_by_schedule boolean NOT NULL DEFAULT false;
ALTER TABLE supply_commitment ADD COLUMN cancelled boolean NOT NULL DEFAULT false;
ALTER TABLE shift_request DROP CONSTRAINT shift_request_status_check,
    ADD CHECK (status IN ('PENDING','WAITLISTED','DECLINED','WITHDRAWN','CONFIRMED','CANCELLED'));

-- Keep the original debit. Permit at most one matching positive entry for the same occurrence.
ALTER TABLE credit_ledger DROP CONSTRAINT credit_ledger_event_id_key,
    DROP CONSTRAINT credit_ledger_check1,
    ADD UNIQUE(event_id, delta),
    ADD CHECK (CASE WHEN event_id IS NULL THEN delta > 0 ELSE delta IN (-1,1) END);

ALTER TABLE app_user ADD COLUMN cancellation_recipient bytea;
CREATE TABLE cancellation_notice (
    id uuid PRIMARY KEY,
    operation_id uuid NOT NULL,
    user_id uuid NOT NULL REFERENCES app_user,
    organization_id uuid NOT NULL REFERENCES organization,
    created_at timestamptz NOT NULL,
    details text NOT NULL,
    reason varchar(500),
    attempts integer NOT NULL DEFAULT 0,
    due_at timestamptz,
    failed boolean NOT NULL DEFAULT false,
    UNIQUE (operation_id, user_id)
);
CREATE INDEX cancellation_inbox ON cancellation_notice(user_id,created_at DESC);
CREATE INDEX cancellation_due ON cancellation_notice(due_at) WHERE due_at IS NOT NULL;
