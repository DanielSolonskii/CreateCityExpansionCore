CREATE TABLE password_reset (
    telegram_hash VARCHAR(64) PRIMARY KEY,
    launcher_hash VARCHAR(64) NOT NULL UNIQUE,
    username VARCHAR(32) NOT NULL,
    telegram_user_id BIGINT,
    password_fingerprint VARCHAR(64),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_password_reset_expiry ON password_reset(expires_at);
UPDATE platform_infrastructure SET schema_version=19 WHERE id=1;
