ALTER TABLE job ADD COLUMN approval_required boolean, ADD COLUMN waitlist_enabled boolean;
ALTER TABLE shift ADD COLUMN approval_required boolean, ADD COLUMN waitlist_enabled boolean;

CREATE TABLE shift_request (
    id uuid PRIMARY KEY,
    shift_id uuid NOT NULL REFERENCES shift,
    user_id uuid NOT NULL REFERENCES app_user,
    status varchar(16) NOT NULL CHECK(status IN ('PENDING','WAITLISTED','DECLINED','WITHDRAWN','CONFIRMED')),
    applied_at timestamptz NOT NULL,
    answers text NOT NULL,
    recipient bytea,
    reviewed_by uuid REFERENCES app_user,
    reviewed_at timestamptz,
    promoted_by uuid REFERENCES app_user,
    resolved_at timestamptz,
    registration_id uuid UNIQUE REFERENCES registration,
    CHECK ((status = 'CONFIRMED') = (registration_id IS NOT NULL))
);
CREATE UNIQUE INDEX one_active_shift_request ON shift_request(shift_id,user_id)
    WHERE status IN ('PENDING','WAITLISTED');
CREATE INDEX shift_request_order ON shift_request(shift_id,status,applied_at,id);
CREATE INDEX shift_request_owner ON shift_request(user_id,applied_at);

CREATE TABLE promotion_email (
    id uuid PRIMARY KEY REFERENCES shift_request,
    attempts integer NOT NULL DEFAULT 0,
    due_at timestamptz,
    failed boolean NOT NULL DEFAULT false
);
CREATE INDEX promotion_email_due ON promotion_email(due_at) WHERE due_at IS NOT NULL;
