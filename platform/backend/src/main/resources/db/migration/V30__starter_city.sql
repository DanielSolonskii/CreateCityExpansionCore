-- A saved destination is not an application or a membership.
ALTER TABLE platform_user ADD COLUMN starter_city UUID;

UPDATE platform_infrastructure SET schema_version = 30 WHERE id = 1;
