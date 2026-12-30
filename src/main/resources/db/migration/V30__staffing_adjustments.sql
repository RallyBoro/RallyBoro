-- Snapshot identifiers survive withdrawal or deletion of a supply commitment.
CREATE TABLE staffing_adjustment (
    id uuid PRIMARY KEY,
    operation_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES app_user,
    event_id uuid NOT NULL,
    user_id uuid NOT NULL REFERENCES app_user,
    created_at timestamptz NOT NULL,
    shift_id uuid,
    supply_id uuid,
    original_id uuid NOT NULL,
    replacement_id uuid,
    previous_quantity integer NOT NULL,
    retained_quantity integer NOT NULL,
    previous_capacity integer NOT NULL,
    new_capacity integer NOT NULL,
    CHECK ((shift_id IS NULL) <> (supply_id IS NULL)),
    UNIQUE(operation_id, original_id)
);
CREATE INDEX staffing_adjustment_event ON staffing_adjustment(event_id, created_at);
