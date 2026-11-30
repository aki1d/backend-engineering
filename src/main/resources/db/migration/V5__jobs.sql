CREATE TABLE jobs (
    id            UUID PRIMARY KEY,
    type          VARCHAR(64)  NOT NULL,
    payload       TEXT         NOT NULL,
    status        VARCHAR(20)  NOT NULL CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'DEAD')),
    attempts      INTEGER      NOT NULL DEFAULT 0,
    max_attempts  INTEGER      NOT NULL,
    run_at        TIMESTAMPTZ  NOT NULL,
    locked_until  TIMESTAMPTZ,
    last_error    VARCHAR(1000),
    created_at    TIMESTAMPTZ  NOT NULL,
    finished_at   TIMESTAMPTZ
);
CREATE INDEX ix_jobs_due ON jobs (run_at) WHERE status = 'PENDING';
CREATE INDEX ix_jobs_running ON jobs (locked_until) WHERE status = 'RUNNING';
