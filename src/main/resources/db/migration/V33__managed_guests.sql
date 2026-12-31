-- Managed guests have no usable return credential until the volunteer claims them.
ALTER TABLE guest_access
    ADD COLUMN managed boolean NOT NULL DEFAULT false,
    ADD COLUMN managed_series boolean NOT NULL DEFAULT false,
    ADD COLUMN claim_hash varchar(64) UNIQUE,
    ADD COLUMN claim_issuer uuid REFERENCES app_user,
    ADD COLUMN claim_event uuid REFERENCES event,
    ADD COLUMN claim_expires timestamptz,
    ADD CONSTRAINT managed_claim_state CHECK (
        (claim_hash IS NULL AND claim_issuer IS NULL AND claim_event IS NULL AND claim_expires IS NULL)
        OR (managed AND claim_hash IS NOT NULL AND claim_issuer IS NOT NULL
            AND claim_event IS NOT NULL AND claim_expires IS NOT NULL)),
    ADD CONSTRAINT managed_guest_state CHECK (NOT managed OR (NOT converted AND email_tag IS NULL));
