ALTER TABLE job ADD COLUMN questions text NOT NULL DEFAULT '[]';
ALTER TABLE shift ADD COLUMN questions text NOT NULL DEFAULT '[]';
ALTER TABLE registration ADD COLUMN answers text NOT NULL DEFAULT '[]';

CREATE TABLE event_template (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organization(id) ON DELETE CASCADE,
    name varchar(120) NOT NULL,
    description text NOT NULL,
    revision integer NOT NULL,
    snapshot text NOT NULL
);
CREATE INDEX event_template_org ON event_template(organization_id, name);
