-- Browser access and media extend existing V15 publication data without a second feed.
ALTER TABLE broadcast_post ADD COLUMN newsroom_updated_at TIMESTAMP WITH TIME ZONE;
CREATE TABLE newsroom_credential (
    token_hash VARCHAR(64) PRIMARY KEY,
    admin_id BIGINT NOT NULL CHECK (admin_id > 0),
    kind VARCHAR(8) NOT NULL CHECK (kind IN ('LINK','SESSION')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX ix_newsroom_credential_expiry ON newsroom_credential(expires_at);
CREATE TABLE newsroom_media (
    id UUID PRIMARY KEY,
    creator_admin BIGINT NOT NULL CHECK (creator_admin > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    mime_type VARCHAR(32) NOT NULL CHECK (mime_type IN ('image/jpeg','image/png')),
    byte_size BIGINT NOT NULL CHECK (byte_size > 0 AND byte_size <= 8388608)
);
UPDATE platform_infrastructure SET schema_version=16 WHERE id=1;
