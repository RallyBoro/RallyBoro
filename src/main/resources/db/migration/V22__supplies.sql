CREATE TABLE supply_request (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES event,
    item_key uuid NOT NULL,
    name varchar(120) NOT NULL,
    description varchar(1000) NOT NULL,
    durable boolean NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    revision integer NOT NULL DEFAULT 0,
    UNIQUE (event_id, item_key)
);
CREATE INDEX supply_item_dates ON supply_request(item_key);
CREATE TABLE supply_commitment (
    id uuid PRIMARY KEY,
    request_id uuid NOT NULL REFERENCES supply_request,
    user_id uuid NOT NULL REFERENCES app_user,
    quantity integer NOT NULL CHECK (quantity > 0),
    UNIQUE (request_id, user_id)
);
CREATE INDEX supply_by_user ON supply_commitment(user_id);
