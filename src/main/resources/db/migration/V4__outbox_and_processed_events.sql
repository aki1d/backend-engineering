CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    aggregate_type  VARCHAR(50)  NOT NULL,
    aggregate_id    VARCHAR(64)  NOT NULL,
    event_type      VARCHAR(50)  NOT NULL,
    payload         TEXT         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    published_at    TIMESTAMPTZ,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL
);
-- The relay only ever scans unpublished rows, so a partial index keeps that scan small.
CREATE INDEX ix_outbox_pending ON outbox_events (next_attempt_at) WHERE published_at IS NULL;

-- Consumer-side deduplication: Kafka delivers at least once.
CREATE TABLE processed_events (
    event_id      UUID PRIMARY KEY,
    consumer      VARCHAR(50) NOT NULL,
    processed_at  TIMESTAMPTZ NOT NULL
);
