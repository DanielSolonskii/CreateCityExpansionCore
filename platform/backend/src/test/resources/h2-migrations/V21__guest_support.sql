ALTER TABLE support_ticket ADD COLUMN telegram_owner BIGINT CHECK (telegram_owner > 0);
UPDATE support_ticket t SET telegram_owner = (SELECT m.author_id FROM support_message m WHERE m.ticket_id=t.id AND m.ordinal=1 AND m.author_role='PLAYER');
ALTER TABLE support_ticket ALTER COLUMN telegram_owner SET NOT NULL;
ALTER TABLE support_ticket ALTER COLUMN platform_user_id DROP NOT NULL;
ALTER TABLE support_ticket ALTER COLUMN username TYPE VARCHAR(100);
ALTER TABLE support_ticket ADD COLUMN category VARCHAR(16) NOT NULL DEFAULT 'general';
ALTER TABLE support_message ADD COLUMN photo_id VARCHAR(512);
CREATE INDEX ix_support_telegram_owner ON support_ticket(telegram_owner,created_at);
UPDATE support_availability_subscription SET armed=FALSE
WHERE enabled AND (SELECT state FROM support_availability_watch WHERE id=1) <> 'OFFLINE';
UPDATE platform_infrastructure SET schema_version=21 WHERE id=1;
