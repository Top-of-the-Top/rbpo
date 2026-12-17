CREATE TABLE attachments (
    id uuid PRIMARY KEY,
    task_id uuid NOT NULL REFERENCES tasks(id),
    uploader_id uuid NOT NULL REFERENCES users(id),
    file_name varchar(150) NOT NULL,
    file_size bigint NOT NULL CHECK (file_size BETWEEN 1 AND 268435456),
    upload_id text NOT NULL,
    state varchar(10) NOT NULL CHECK (state IN ('OPEN', 'READY', 'DISCARD')),
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX task_attachments ON attachments(task_id, state, created_at);
CREATE INDEX attachment_expiry ON attachments(expires_at) WHERE state <> 'READY';

CREATE TABLE attachment_parts (
    attachment_id uuid NOT NULL REFERENCES attachments(id) ON DELETE CASCADE,
    number integer NOT NULL CHECK (number BETWEEN 1 AND 32),
    checksum varchar(44) NOT NULL,
    PRIMARY KEY (attachment_id, number)
);
