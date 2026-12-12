CREATE TABLE report_topic_destination (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    thread_id BIGINT NOT NULL CHECK (thread_id > 0),
    next_send_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO report_topic_destination (id, thread_id) VALUES (1, 829);

CREATE TABLE report_topic_delivery (
    report_id UUID PRIMARY KEY,
    player VARCHAR(150) NOT NULL,
    body VARCHAR(3900) NOT NULL,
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

CREATE FUNCTION queue_game_report_for_topic() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO report_topic_delivery (report_id, player, body, created_at)
    SELECT NEW.id, COALESCE(m.current_name, NEW.username), NEW.text, NEW.created_at
    FROM (SELECT 1) seed LEFT JOIN minecraft_identity m ON m.minecraft_uuid = NEW.minecraft_uuid;
    RETURN NEW;
END;
$$;
CREATE TRIGGER queue_game_report_for_topic AFTER INSERT ON player_report
    FOR EACH ROW EXECUTE FUNCTION queue_game_report_for_topic();

INSERT INTO report_topic_delivery (report_id, player, body, created_at)
SELECT t.id, COALESCE(m.current_name, t.username), first_message.text, t.created_at
FROM support_ticket t LEFT JOIN minecraft_identity m USING (platform_user_id)
JOIN LATERAL (SELECT s.text FROM support_message s WHERE s.ticket_id=t.id ORDER BY s.ordinal LIMIT 1) first_message ON TRUE;

CREATE FUNCTION queue_support_ticket_for_topic() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO report_topic_delivery (report_id, player, body, created_at)
    SELECT t.id, COALESCE(m.current_name, t.username), NEW.text, t.created_at
    FROM support_ticket t LEFT JOIN minecraft_identity m USING (platform_user_id)
    WHERE t.id=NEW.ticket_id
    ON CONFLICT (report_id) DO NOTHING;
    RETURN NEW;
END;
$$;
CREATE TRIGGER queue_support_ticket_for_topic AFTER INSERT ON support_message
    FOR EACH ROW EXECUTE FUNCTION queue_support_ticket_for_topic();

UPDATE platform_infrastructure SET schema_version = 20 WHERE id = 1;
