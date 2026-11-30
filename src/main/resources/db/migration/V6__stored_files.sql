CREATE TABLE stored_files (
    id             UUID PRIMARY KEY,
    owner_id       UUID         NOT NULL REFERENCES users (id),
    original_name  VARCHAR(255) NOT NULL,
    content_type   VARCHAR(100) NOT NULL,
    size_bytes     BIGINT       NOT NULL,
    sha256         VARCHAR(64)     NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_stored_files_owner ON stored_files (owner_id, created_at DESC);
