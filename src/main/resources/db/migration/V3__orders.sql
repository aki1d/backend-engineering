CREATE TABLE orders (
    id           UUID PRIMARY KEY,
    customer_id  UUID           NOT NULL REFERENCES users (id),
    status       VARCHAR(20)    NOT NULL CHECK (status IN ('PLACED', 'PAID', 'CANCELLED')),
    total        NUMERIC(14, 2) NOT NULL,
    currency     VARCHAR(3)        NOT NULL,
    version      BIGINT         NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ    NOT NULL
);
CREATE INDEX ix_orders_customer_created ON orders (customer_id, created_at DESC);

CREATE TABLE order_lines (
    id          BIGSERIAL PRIMARY KEY,
    order_id    UUID           NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id  BIGINT         NOT NULL REFERENCES products (id),
    quantity    INTEGER        NOT NULL CHECK (quantity > 0),
    unit_price  NUMERIC(12, 2) NOT NULL
);
CREATE INDEX ix_order_lines_order ON order_lines (order_id);

-- One row per (user, Idempotency-Key). The primary key is what makes concurrent retries safe.
CREATE TABLE idempotency_keys (
    user_id         UUID         NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    VARCHAR(64)     NOT NULL,
    -- Deferred so the key can be claimed first (blocking concurrent duplicates) and the order
    -- inserted afterwards in the same transaction.
    order_id        UUID         NOT NULL REFERENCES orders (id) DEFERRABLE INITIALLY DEFERRED,
    created_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (user_id, idempotency_key)
);
