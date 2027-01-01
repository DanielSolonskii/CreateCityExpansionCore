CREATE TABLE report_reply (
    id UUID PRIMARY KEY,
    report_id UUID NOT NULL REFERENCES report_topic_delivery(report_id),
    admin_id BIGINT NOT NULL CHECK (admin_id > 0),
    thread_id BIGINT NOT NULL CHECK (thread_id > 0),
    source_message_id BIGINT NOT NULL UNIQUE CHECK (source_message_id > 0),
    recipient BIGINT NOT NULL CHECK (recipient > 0),
    body VARCHAR(3000) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    state VARCHAR(16) NOT NULL CHECK (state IN ('DRAFT','CANCELLED','SENDING','SENT','FAILED','UNCERTAIN','EXPIRED'))
);
UPDATE platform_infrastructure SET schema_version=28 WHERE id=1;
