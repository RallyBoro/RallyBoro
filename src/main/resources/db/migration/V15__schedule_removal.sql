-- Keep registration references and retry receipts valid after a schedule is edited.
ALTER TABLE job ADD COLUMN removed boolean NOT NULL DEFAULT false;
ALTER TABLE shift ADD COLUMN removed boolean NOT NULL DEFAULT false;
