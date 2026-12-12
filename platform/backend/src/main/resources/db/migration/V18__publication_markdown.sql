ALTER TABLE broadcast_post ADD COLUMN content_format VARCHAR(16) NOT NULL DEFAULT 'PLAIN';
ALTER TABLE broadcast_post ADD CONSTRAINT ck_publication_content_format CHECK(content_format IN ('PLAIN','MARKDOWN'));
CREATE TABLE publication_correction (
 post_id UUID PRIMARY KEY REFERENCES broadcast_post(id) ON DELETE CASCADE,
 title VARCHAR(120) NOT NULL,
 body VARCHAR(3800) NOT NULL,
 content_format VARCHAR(16) NOT NULL,
 updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT ck_publication_correction_format CHECK(content_format IN ('PLAIN','MARKDOWN'))
);
UPDATE platform_infrastructure SET schema_version=18 WHERE id=1;
