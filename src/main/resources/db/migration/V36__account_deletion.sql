-- Historical participation and audit entries keep referencing the retired UUID.
ALTER TABLE app_user ADD COLUMN deleted boolean NOT NULL DEFAULT false;
