CREATE TABLE support_ticket (
 id UUID PRIMARY KEY,
 platform_user_id UUID NOT NULL REFERENCES platform_user(id),
 username VARCHAR(32) NOT NULL,
 status VARCHAR(16) NOT NULL CHECK(status IN ('OPEN','IN_PROGRESS','CLOSED')),
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 request_hash VARCHAR(64) NOT NULL
);
CREATE INDEX ix_support_ticket_owner ON support_ticket(platform_user_id,created_at);
CREATE INDEX ix_support_ticket_status ON support_ticket(status,created_at);
CREATE TABLE support_message (
 id UUID PRIMARY KEY,
 ticket_id UUID NOT NULL REFERENCES support_ticket(id),
 ordinal INTEGER NOT NULL CHECK(ordinal>0),
 author_role VARCHAR(8) NOT NULL CHECK(author_role IN ('PLAYER','ADMIN')),
 author_id BIGINT NOT NULL CHECK(author_id>0),
 text VARCHAR(2000) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 request_hash VARCHAR(64) NOT NULL
);
CREATE UNIQUE INDEX ix_support_message_ticket ON support_message(ticket_id,ordinal);
CREATE TABLE support_availability_watch (
 id INTEGER PRIMARY KEY CHECK(id=1),
 state VARCHAR(8) NOT NULL CHECK(state IN ('ONLINE','OFFLINE','UNKNOWN')),
 ever_online BOOLEAN NOT NULL,
 unknown_since TIMESTAMP WITH TIME ZONE
);
INSERT INTO support_availability_watch(id,state,ever_online) VALUES(1,'UNKNOWN',FALSE);
CREATE TABLE support_availability_subscription (
 platform_user_id UUID PRIMARY KEY REFERENCES platform_user(id),
 enabled BOOLEAN NOT NULL,
 armed BOOLEAN NOT NULL,
 updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 notice_id UUID
);
CREATE TABLE support_notice (
 id UUID PRIMARY KEY,
 platform_user_id UUID REFERENCES platform_user(id),
 telegram_user_id BIGINT NOT NULL CHECK(telegram_user_id>0),
 kind VARCHAR(24) NOT NULL CHECK(kind IN ('SUPPORT_ADMIN','SUPPORT_REPLY','AVAILABILITY')),
 ticket_id UUID REFERENCES support_ticket(id),
 text VARCHAR(3000) NOT NULL,
 state VARCHAR(16) NOT NULL CHECK(state IN ('PENDING','SENDING','SENT','FAILED','UNCERTAIN','RETRY','CANCELLED')),
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
 attempt_token UUID,
 started_at TIMESTAMP WITH TIME ZONE,
 CHECK ((attempt_token IS NULL) = (started_at IS NULL))
);
CREATE INDEX ix_support_notice_pending ON support_notice(state,next_attempt_at,created_at);
UPDATE platform_infrastructure SET schema_version=17 WHERE id=1;
