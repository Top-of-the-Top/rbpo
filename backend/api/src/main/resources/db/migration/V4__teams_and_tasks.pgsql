CREATE TABLE teams (
    id uuid PRIMARY KEY,
    name varchar(100) NOT NULL,
    creator_id uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE team_members (
    team_id uuid NOT NULL REFERENCES teams(id),
    user_id uuid NOT NULL REFERENCES users(id),
    PRIMARY KEY (team_id, user_id)
);
CREATE INDEX member_teams ON team_members(user_id, team_id);

CREATE TABLE tasks (
    id uuid PRIMARY KEY,
    team_id uuid NOT NULL REFERENCES teams(id),
    author_id uuid NOT NULL REFERENCES users(id),
    assignee_id uuid NOT NULL REFERENCES users(id),
    title varchar(200) NOT NULL,
    description varchar(10000) NOT NULL,
    priority varchar(10) NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('LOW','NORMAL','HIGH')),
    due_date date,
    recurrence varchar(10) NOT NULL DEFAULT 'NONE' CHECK (recurrence IN ('NONE','DAILY','WEEKLY','MONTHLY')),
    status varchar(12) NOT NULL DEFAULT 'TODO' CHECK (status IN ('TODO','IN_PROGRESS','IN_REVIEW','DONE')),
    version integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    completed_at timestamptz,
    deleted_at timestamptz,
    previous_task_id uuid UNIQUE REFERENCES tasks(id),
    CHECK (author_id <> assignee_id),
    CHECK (recurrence = 'NONE' OR due_date IS NOT NULL),
    CHECK ((status = 'DONE') = (completed_at IS NOT NULL))
);
CREATE INDEX task_board ON tasks(team_id, status, created_at DESC, id DESC) WHERE deleted_at IS NULL;
CREATE INDEX task_author_active ON tasks(team_id, author_id) WHERE status <> 'DONE' AND deleted_at IS NULL;
CREATE INDEX task_assignee_active ON tasks(team_id, assignee_id) WHERE status <> 'DONE' AND deleted_at IS NULL;

CREATE TABLE task_transitions (
    task_id uuid NOT NULL REFERENCES tasks(id),
    version integer NOT NULL,
    actor_id uuid NOT NULL REFERENCES users(id),
    from_status varchar(12) NOT NULL,
    to_status varchar(12) NOT NULL,
    reason varchar(2000),
    occurred_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(task_id, version),
    CHECK ((from_status = 'IN_REVIEW' AND to_status = 'IN_PROGRESS') = (reason IS NOT NULL))
);

CREATE TABLE subtasks (
    id uuid PRIMARY KEY,
    task_id uuid NOT NULL REFERENCES tasks(id),
    title varchar(200) NOT NULL,
    done boolean NOT NULL DEFAULT false,
    position integer NOT NULL,
    UNIQUE (task_id, position)
);

CREATE TABLE comments (
    id uuid PRIMARY KEY,
    task_id uuid NOT NULL REFERENCES tasks(id),
    author_id uuid NOT NULL REFERENCES users(id),
    body varchar(4000) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX task_comments ON comments(task_id, created_at DESC, id DESC);
CREATE TABLE comment_mentions (
    comment_id uuid NOT NULL REFERENCES comments(id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES users(id),
    PRIMARY KEY(comment_id, user_id)
);

CREATE TABLE action_log (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id uuid NOT NULL REFERENCES users(id),
    team_id uuid NOT NULL REFERENCES teams(id),
    task_id uuid REFERENCES tasks(id),
    action varchar(80) NOT NULL,
    subject_id uuid NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX team_action_log ON action_log(team_id, id DESC);
