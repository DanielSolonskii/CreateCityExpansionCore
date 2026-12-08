CREATE TABLE report_topic_destination (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    thread_id BIGINT NOT NULL CHECK (thread_id > 0),
    next_send_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO report_topic_destination (id, thread_id) VALUES (1, 829);

CREATE TABLE report_topic_delivery (
    report_id UUID PRIMARY KEY,
    player VARCHAR(150) NOT NULL,
    body VARCHAR(1000) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    telegram_user_id BIGINT,
    source_message_id BIGINT,
    state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt UUID,
    attempted_at TIMESTAMP WITH TIME ZONE,
    message_id BIGINT UNIQUE CHECK (message_id > 0),
    UNIQUE (telegram_user_id, source_message_id),
    CHECK ((telegram_user_id IS NULL) = (source_message_id IS NULL)),
    CHECK (
        (state = 'PENDING' AND attempt IS NULL AND attempted_at IS NULL AND message_id IS NULL)
        OR (state = 'RECONCILE' AND attempt IS NOT NULL AND attempted_at IS NOT NULL AND message_id IS NULL)
        OR (state = 'DELIVERED' AND attempt IS NOT NULL AND attempted_at IS NOT NULL AND message_id IS NOT NULL)
    )
);
CREATE INDEX ix_report_topic_head ON report_topic_delivery (state, created_at, report_id);
CREATE INDEX ix_report_topic_author ON report_topic_delivery (telegram_user_id, created_at);

INSERT INTO report_topic_delivery (report_id, player, body, created_at)
SELECT r.id, COALESCE(m.current_name, r.username), r.text, r.created_at
FROM player_report r LEFT JOIN minecraft_identity m USING (minecraft_uuid);

UPDATE platform_infrastructure SET schema_version = 15 WHERE id = 1;
