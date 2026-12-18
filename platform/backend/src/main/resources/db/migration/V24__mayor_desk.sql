-- Serialized exchange and command acceptance. Independent of unrelated community traffic.
CREATE TABLE mayor_lock (id INTEGER PRIMARY KEY CHECK(id=1), cleaned_at BIGINT NOT NULL);
INSERT INTO mayor_lock(id,cleaned_at) VALUES (1,0);

CREATE TABLE mayor_desk (
 server_id VARCHAR(64) NOT NULL, city UUID NOT NULL, actor UUID NOT NULL,
 requested_at BIGINT NOT NULL, observed_at BIGINT NOT NULL, refresh_after BIGINT NOT NULL,
 payload TEXT, preferences TEXT, subscribed BOOLEAN NOT NULL DEFAULT FALSE,
 PRIMARY KEY (server_id,city,actor)
);
CREATE INDEX ix_mayor_refresh ON mayor_desk(server_id,refresh_after);

CREATE TABLE mayor_application (
 id UUID PRIMARY KEY, server_id VARCHAR(64) NOT NULL, city UUID NOT NULL,
 applicant UUID NOT NULL, message VARCHAR(160) NOT NULL, created_at BIGINT NOT NULL,
 decision UUID, resolved BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX ix_mayor_application ON mayor_application(server_id,city,resolved,created_at);

CREATE TABLE mayor_action (
 id UUID PRIMARY KEY, server_id VARCHAR(64) NOT NULL, city UUID NOT NULL,
 actor UUID NOT NULL, telegram_id BIGINT NOT NULL, author VARCHAR(16) NOT NULL,
 kind VARCHAR(32) NOT NULL, args TEXT NOT NULL, fingerprint VARCHAR(64) NOT NULL, label VARCHAR(240) NOT NULL,
 created_at BIGINT NOT NULL, status VARCHAR(32) NOT NULL, delivered BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX ix_mayor_action ON mayor_action(server_id,status,created_at);
CREATE INDEX ix_mayor_history ON mayor_action(server_id,city,created_at);

CREATE TABLE mayor_notice (
 id UUID PRIMARY KEY, server_id VARCHAR(64) NOT NULL, city UUID NOT NULL, actor UUID NOT NULL,
 section VARCHAR(32) NOT NULL, item UUID, message VARCHAR(500) NOT NULL, created_at BIGINT NOT NULL,
 state VARCHAR(16) NOT NULL, attempt_token UUID
);
CREATE INDEX ix_mayor_notice ON mayor_notice(server_id,state,created_at);
UPDATE platform_infrastructure SET schema_version=24 WHERE id=1;
