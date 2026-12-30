-- A fresh token identifies the particular schedule awaiting a response.
-- The active reservation still counts toward the existing capacity and uniqueness checks.
ALTER TABLE registration ADD COLUMN response_id uuid UNIQUE;
ALTER TABLE supply_commitment ADD COLUMN response_id uuid UNIQUE;
ALTER TABLE cancellation_notice ADD COLUMN schedule_change boolean NOT NULL DEFAULT false;
