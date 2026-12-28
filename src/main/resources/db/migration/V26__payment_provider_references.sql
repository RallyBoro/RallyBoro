ALTER TABLE payment_attempt
    ADD COLUMN checkout_id varchar(255),
    ADD COLUMN reversal_id varchar(255),
    ADD COLUMN reversed_at timestamptz,
    ADD UNIQUE (provider, checkout_id),
    ADD UNIQUE (provider, reversal_id),
    ADD CHECK ((reversal_id IS NULL) = (reversed_at IS NULL)),
    ADD CHECK (reversed_at IS NULL OR settled_at IS NOT NULL);
