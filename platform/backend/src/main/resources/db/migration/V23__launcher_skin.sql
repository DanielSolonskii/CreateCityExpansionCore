CREATE TABLE launcher_skin (
    minecraft_uuid UUID PRIMARY KEY REFERENCES minecraft_identity(minecraft_uuid) ON DELETE CASCADE,
    png VARCHAR(30000) NOT NULL,
    slim BOOLEAN NOT NULL
);
UPDATE platform_infrastructure SET schema_version = 23 WHERE id = 1;
