-- A series and every occurrence move in one transaction.
ALTER TABLE event ALTER CONSTRAINT same_series_organization DEFERRABLE INITIALLY DEFERRED;
-- Preserve existing invitations under destination management without promoting their issuers.
ALTER TABLE event_invitation ADD COLUMN transferred_series_access boolean;

CREATE TABLE workspace_transfer (
    id uuid PRIMARY KEY,
    source_id uuid NOT NULL REFERENCES organization,
    destination_id uuid NOT NULL REFERENCES organization,
    actor_id uuid NOT NULL REFERENCES app_user,
    created_at timestamptz NOT NULL,
    kind varchar(20) NOT NULL CHECK (kind IN ('EVENT', 'CREDITS', 'PASS', 'TEMPLATE')),
    event_ids uuid[] NOT NULL,
    template_id uuid,
    copy_id uuid,
    CHECK (source_id <> destination_id)
);
REVOKE UPDATE, DELETE, TRUNCATE ON workspace_transfer FROM PUBLIC, CURRENT_USER;

ALTER TABLE credit_ledger
    ADD COLUMN transfer_id uuid REFERENCES workspace_transfer,
    ADD UNIQUE (transfer_id, organization_id),
    DROP CONSTRAINT credit_ledger_check,
    DROP CONSTRAINT credit_ledger_check1,
    ADD CHECK (num_nonnulls(purchase_id, grant_id, event_id, transfer_id) = 1),
    ADD CHECK (CASE WHEN transfer_id IS NOT NULL THEN delta <> 0
                    WHEN event_id IS NOT NULL THEN delta IN (-1,1) ELSE delta > 0 END);

-- A transfer carries exact timestamps. Only a purchase or grant adds whole days.
ALTER TABLE pass_ledger
    ADD COLUMN transfer_id uuid REFERENCES workspace_transfer,
    ADD UNIQUE (transfer_id, organization_id),
    ALTER COLUMN days DROP NOT NULL,
    ALTER COLUMN new_expiration DROP NOT NULL,
    DROP CONSTRAINT pass_ledger_check,
    DROP CONSTRAINT pass_ledger_check1,
    ADD CHECK (num_nonnulls(purchase_id, grant_id, transfer_id) = 1),
    ADD CHECK ((transfer_id IS NULL) = (days IS NOT NULL)),
    ADD CHECK (CASE WHEN new_expiration IS NULL THEN
        transfer_id IS NOT NULL AND previous_expiration IS NOT NULL AND previous_expiration > created_at
        ELSE new_expiration > greatest(previous_expiration, created_at) END);
