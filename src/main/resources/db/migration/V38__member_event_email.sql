-- A fresh consent marker invalidates outstanding mail on withdrawal and rejoining.
ALTER TABLE membership ADD COLUMN invitation_consent uuid UNIQUE;
ALTER TABLE access_audit ADD COLUMN recipient_count integer;
CREATE TABLE member_invitation_mail (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization,
    sender_id uuid NOT NULL REFERENCES app_user,
    user_id uuid NOT NULL REFERENCES app_user,
    consent uuid NOT NULL,
    series_id uuid NOT NULL REFERENCES event_series,
    event_ids uuid[] NOT NULL,
    reserved_at timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    failed boolean NOT NULL DEFAULT false,
    due_at timestamptz
);
CREATE INDEX member_mail_due ON member_invitation_mail(due_at) WHERE due_at IS NOT NULL;
CREATE INDEX member_mail_window ON member_invitation_mail(organization_id, reserved_at);
CREATE INDEX member_mail_series ON member_invitation_mail(series_id);
