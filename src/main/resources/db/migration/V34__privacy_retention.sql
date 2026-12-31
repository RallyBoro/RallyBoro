ALTER TABLE guest_access ADD COLUMN anonymized boolean NOT NULL DEFAULT false;
ALTER TABLE organization_invitation ALTER COLUMN token_hash DROP NOT NULL;
ALTER TABLE event_invitation ALTER COLUMN token_hash DROP NOT NULL;
ALTER TABLE agent_token ADD COLUMN revoked_at timestamptz;
-- Earlier revocations have no reliable timestamp. Start their grace period at migration.
UPDATE agent_token SET revoked_at = now() WHERE revoked;
ALTER TABLE promotion_email ADD COLUMN finished_at timestamptz;
UPDATE promotion_email SET finished_at = now() WHERE due_at IS NULL;

-- Only staffing receipts expire. Keep unclassified and financial receipts intact.
ALTER TABLE mutation_receipt ADD COLUMN staffing_event_id uuid;
UPDATE mutation_receipt m SET staffing_event_id = j.event_id
FROM (SELECT id, shift_id FROM registration UNION ALL SELECT id, shift_id FROM shift_request) r
JOIN shift s ON s.id = r.shift_id JOIN job j ON j.id = s.job_id
WHERE m.result_id = r.id;
CREATE INDEX receipt_event ON mutation_receipt(staffing_event_id) WHERE staffing_event_id IS NOT NULL;
CREATE INDEX notice_age ON cancellation_notice(created_at);
CREATE INDEX audit_age ON access_audit(created_at);
CREATE INDEX guest_retention_source ON guest_access(event_id) WHERE NOT anonymized AND NOT converted;
CREATE INDEX guest_claim_expiry ON guest_access(claim_expires) WHERE claim_expires IS NOT NULL;
