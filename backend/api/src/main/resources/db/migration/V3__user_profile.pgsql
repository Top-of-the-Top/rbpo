ALTER TABLE users
    ADD COLUMN display_name varchar(80) NOT NULL DEFAULT '',
    ADD COLUMN notifications_enabled boolean NOT NULL DEFAULT true,
    ADD COLUMN credential_version bigint NOT NULL DEFAULT 0;

UPDATE users SET display_name = username;
