ALTER TABLE minecraft_identity ADD COLUMN next_rename_at TIMESTAMP WITH TIME ZONE;
CREATE TABLE minecraft_name_lock (id INTEGER PRIMARY KEY CHECK (id = 1));
INSERT INTO minecraft_name_lock (id) VALUES (1);
UPDATE platform_infrastructure SET schema_version = 22 WHERE id = 1;

