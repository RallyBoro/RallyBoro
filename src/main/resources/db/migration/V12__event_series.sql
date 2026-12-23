CREATE TABLE event_series (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization,
    title varchar(120),
    UNIQUE (id, organization_id)
);
ALTER TABLE event ADD COLUMN series_id uuid NOT NULL,
    ADD CONSTRAINT same_series_organization FOREIGN KEY (series_id,organization_id)
        REFERENCES event_series(id,organization_id),
    ADD CONSTRAINT unique_series_date UNIQUE(series_id,event_date);
