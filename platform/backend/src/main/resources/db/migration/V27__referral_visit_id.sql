-- Old rows and clients have no delivery ID. Their NULLs remain distinct.
ALTER TABLE referral_visit ADD COLUMN visit_id UUID UNIQUE;

UPDATE platform_infrastructure SET schema_version=27 WHERE id=1;
