ALTER TABLE organization
    ADD COLUMN event_credits integer NOT NULL DEFAULT 0 CHECK (event_credits >= 0),
    ADD COLUMN pass_expires_at timestamptz;
ALTER TABLE event ADD COLUMN credit_redeemed boolean NOT NULL DEFAULT false;

ALTER TABLE system_admin_audit
    ADD COLUMN reason varchar(500),
    ADD COLUMN quantity integer,
    ADD CONSTRAINT grant_details CHECK (
        CASE WHEN action IN ('CREDITS_GRANTED','PASS_EXTENDED')
            THEN reason IS NOT NULL AND btrim(reason) <> '' AND quantity IS NOT NULL AND quantity > 0
            ELSE reason IS NULL AND quantity IS NULL END),
    ADD UNIQUE (id, organization_id, actor_id, action, quantity);

CREATE TABLE purchase (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization,
    purchaser_id uuid NOT NULL REFERENCES app_user,
    product_type varchar(20) NOT NULL CHECK (product_type IN ('EVENT_CREDITS','PASS')),
    quantity integer NOT NULL CHECK (quantity > 0),
    amount_cents integer NOT NULL CHECK (amount_cents > 0),
    currency varchar(3) NOT NULL CHECK (currency = 'USD'),
    tax_cents integer CHECK (tax_cents BETWEEN 0 AND amount_cents),
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','COMPLETED')),
    created_at timestamptz NOT NULL,
    completed_at timestamptz,
    CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL)),
    UNIQUE (id, organization_id, purchaser_id, product_type, quantity)
);
CREATE INDEX purchase_history ON purchase (organization_id, created_at DESC, id DESC);
CREATE INDEX purchase_reporting ON purchase (completed_at) WHERE completed_at IS NOT NULL;

CREATE TABLE payment_attempt (
    id uuid PRIMARY KEY,
    purchase_id uuid NOT NULL REFERENCES purchase,
    provider varchar(30) NOT NULL,
    transaction_id varchar(255),
    expected_cents integer NOT NULL CHECK (expected_cents > 0),
    collected_cents integer CHECK (collected_cents >= 0),
    currency varchar(3) NOT NULL CHECK (currency = 'USD'),
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','FAILED','SETTLED','DUPLICATE')),
    created_at timestamptz NOT NULL,
    settled_at timestamptz,
    failure_reason varchar(500),
    UNIQUE (provider, transaction_id),
    CHECK (CASE WHEN status IN ('SETTLED','DUPLICATE')
        THEN settled_at IS NOT NULL AND transaction_id IS NOT NULL AND collected_cents IS NOT NULL
             AND collected_cents = expected_cents
        ELSE settled_at IS NULL AND collected_cents IS NULL END)
);
CREATE UNIQUE INDEX purchase_settlement ON payment_attempt (purchase_id) WHERE status = 'SETTLED';
CREATE INDEX payment_attempt_purchase ON payment_attempt (purchase_id);

-- Constant product discriminators keep a purchase from funding both ledgers.
-- Redemption keeps its event UUID even if the event is later deleted.
CREATE TABLE credit_ledger (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization,
    actor_id uuid NOT NULL REFERENCES app_user,
    created_at timestamptz NOT NULL,
    delta integer NOT NULL,
    purchase_id uuid UNIQUE,
    grant_id uuid UNIQUE,
    event_id uuid UNIQUE,
    product_type varchar(20) NOT NULL DEFAULT 'EVENT_CREDITS' CHECK (product_type = 'EVENT_CREDITS'),
    grant_action varchar(50) NOT NULL DEFAULT 'CREDITS_GRANTED' CHECK (grant_action = 'CREDITS_GRANTED'),
    CHECK (num_nonnulls(purchase_id, grant_id, event_id) = 1),
    CHECK (CASE WHEN event_id IS NULL THEN delta > 0 ELSE delta = -1 END),
    FOREIGN KEY (purchase_id, organization_id, actor_id, product_type, delta)
        REFERENCES purchase (id, organization_id, purchaser_id, product_type, quantity),
    FOREIGN KEY (grant_id, organization_id, actor_id, grant_action, delta)
        REFERENCES system_admin_audit (id, organization_id, actor_id, action, quantity)
);
CREATE INDEX credit_history ON credit_ledger (organization_id, created_at DESC);

CREATE TABLE pass_ledger (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization,
    actor_id uuid NOT NULL REFERENCES app_user,
    created_at timestamptz NOT NULL,
    days integer NOT NULL CHECK (days > 0),
    previous_expiration timestamptz,
    new_expiration timestamptz NOT NULL,
    purchase_id uuid UNIQUE,
    grant_id uuid UNIQUE,
    product_type varchar(20) NOT NULL DEFAULT 'PASS' CHECK (product_type = 'PASS'),
    grant_action varchar(50) NOT NULL DEFAULT 'PASS_EXTENDED' CHECK (grant_action = 'PASS_EXTENDED'),
    CHECK (num_nonnulls(purchase_id, grant_id) = 1),
    CHECK (new_expiration > greatest(previous_expiration, created_at)),
    FOREIGN KEY (purchase_id, organization_id, actor_id, product_type, days)
        REFERENCES purchase (id, organization_id, purchaser_id, product_type, quantity),
    FOREIGN KEY (grant_id, organization_id, actor_id, grant_action, days)
        REFERENCES system_admin_audit (id, organization_id, actor_id, action, quantity)
);
CREATE INDEX pass_history ON pass_ledger (organization_id, created_at DESC);

REVOKE UPDATE, DELETE, TRUNCATE ON credit_ledger, pass_ledger FROM PUBLIC, CURRENT_USER;
