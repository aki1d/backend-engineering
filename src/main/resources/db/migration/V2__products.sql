CREATE TABLE products (
    id          BIGSERIAL PRIMARY KEY,
    sku         VARCHAR(64)    NOT NULL,
    name        VARCHAR(200)   NOT NULL,
    category    VARCHAR(64)    NOT NULL,
    price       NUMERIC(12, 2) NOT NULL CHECK (price >= 0),
    currency    VARCHAR(3)        NOT NULL,
    stock       INTEGER        NOT NULL CHECK (stock >= 0),
    active      BOOLEAN        NOT NULL DEFAULT TRUE,
    version     BIGINT         NOT NULL DEFAULT 0,
    updated_at  TIMESTAMPTZ    NOT NULL
);
CREATE UNIQUE INDEX ux_products_sku ON products (sku);
-- Supports the most common listing: active products of a category ordered by price.
CREATE INDEX ix_products_category_price ON products (category, price) WHERE active;
