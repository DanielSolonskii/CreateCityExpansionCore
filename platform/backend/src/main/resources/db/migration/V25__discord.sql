CREATE TABLE discord_link (
  platform_user_id UUID PRIMARY KEY REFERENCES platform_user(id) ON DELETE CASCADE,
  discord_id VARCHAR(20) UNIQUE,
  code_hash VARCHAR(64) UNIQUE,
  expires_at BIGINT,
  CHECK ((discord_id IS NOT NULL AND code_hash IS NULL AND expires_at IS NULL)
      OR (discord_id IS NULL AND code_hash IS NOT NULL AND expires_at IS NOT NULL))
);

UPDATE platform_infrastructure SET schema_version=25 WHERE id=1;
