ALTER TABLE platform_user ADD COLUMN starter_route VARCHAR(16)
    CHECK (starter_route IN ('explore', 'city', 'community'));

UPDATE platform_infrastructure SET schema_version = 29 WHERE id = 1;
