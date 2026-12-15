ALTER TABLE event
    ADD COLUMN latitude double precision,
    ADD COLUMN longitude double precision,
    ADD COLUMN discoverable boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT event_coordinates CHECK (
        (latitude IS NULL AND longitude IS NULL) OR
        (latitude IS NOT NULL AND longitude IS NOT NULL AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180)),
    ADD CONSTRAINT event_discoverable_public CHECK (NOT discoverable OR visibility = 'PUBLIC');

CREATE INDEX event_discovery_date ON event (event_date, id)
    WHERE visibility = 'PUBLIC' AND discoverable;
