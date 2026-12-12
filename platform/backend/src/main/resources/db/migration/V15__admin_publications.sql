ALTER TABLE broadcast_post ADD COLUMN title VARCHAR(120);
ALTER TABLE broadcast_post ADD COLUMN publication_kind VARCHAR(16);
ALTER TABLE broadcast_post ADD COLUMN release_version VARCHAR(40);
ALTER TABLE broadcast_post ADD COLUMN send_telegram BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE broadcast_post ADD COLUMN show_launcher BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE broadcast_post ADD COLUMN show_changelog BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE broadcast_post ADD COLUMN audience VARCHAR(16) NOT NULL DEFAULT 'ALL';
ALTER TABLE broadcast_post ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE broadcast_post ADD COLUMN revision BIGINT NOT NULL DEFAULT 0;
ALTER TABLE broadcast_post ADD CONSTRAINT ck_publication_audience CHECK(audience IN ('ALL','SELECTED','SELF'));
CREATE TABLE publication_recipient (
 post_id UUID NOT NULL REFERENCES broadcast_post(id) ON DELETE CASCADE,
 telegram_user_id BIGINT NOT NULL, PRIMARY KEY(post_id,telegram_user_id)
);
CREATE TABLE publication_audit (
 id UUID PRIMARY KEY, post_id UUID NOT NULL REFERENCES broadcast_post(id) ON DELETE CASCADE,
 admin_id BIGINT NOT NULL, action VARCHAR(24) NOT NULL, occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
UPDATE platform_infrastructure SET schema_version=15 WHERE id=1;
