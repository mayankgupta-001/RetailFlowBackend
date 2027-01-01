-- Store-specific product inventory (issue #61).
--
-- Products become a business-level shared catalogue while stock moves to
-- store_inventory. Existing installs are single-store after V23, so every
-- existing product belongs to the default business, its current stock moves
-- to the default store, and existing inventory logs are attributed to that
-- store. No stock quantity or log row is discarded.

ALTER TABLE products
    ADD COLUMN business_id BIGINT;

UPDATE products
SET business_id = (
    SELECT id
    FROM businesses
    ORDER BY id
    LIMIT 1
)
WHERE business_id IS NULL;

ALTER TABLE products
    ALTER COLUMN business_id SET NOT NULL;

ALTER TABLE products
    ADD CONSTRAINT fk_products_business
        FOREIGN KEY (business_id) REFERENCES businesses(id);

CREATE INDEX idx_products_business_id
    ON products(business_id);

CREATE TABLE store_inventory (
    id         BIGSERIAL PRIMARY KEY,
    store_id   BIGINT    NOT NULL REFERENCES stores(id),
    product_id BIGINT    NOT NULL REFERENCES products(id),
    stock      INTEGER   NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_store_inventory_store_product
        UNIQUE (store_id, product_id),
    CONSTRAINT chk_store_inventory_stock_non_negative
        CHECK (stock >= 0)
);

CREATE INDEX idx_store_inventory_product_id
    ON store_inventory(product_id);

INSERT INTO store_inventory (
    store_id,
    product_id,
    stock,
    created_at,
    updated_at
)
SELECT
    s.id,
    p.id,
    p.stock,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
FROM products p
CROSS JOIN (
    SELECT id
    FROM stores
    ORDER BY id
    LIMIT 1
) s;

ALTER TABLE inventory_logs
    ADD COLUMN store_id BIGINT;

UPDATE inventory_logs
SET store_id = (
    SELECT id
    FROM stores
    ORDER BY id
    LIMIT 1
)
WHERE store_id IS NULL;

ALTER TABLE inventory_logs
    ALTER COLUMN store_id SET NOT NULL;

ALTER TABLE inventory_logs
    ADD CONSTRAINT fk_inventory_logs_store
        FOREIGN KEY (store_id) REFERENCES stores(id);

CREATE INDEX idx_inventory_logs_store_id
    ON inventory_logs(store_id);

CREATE INDEX idx_inventory_logs_store_product
    ON inventory_logs(store_id, product_id);

-- Stock now lives exclusively in store_inventory. Drop the legacy column and
-- its check constraint last, after its values have been copied safely.
ALTER TABLE products
    DROP CONSTRAINT IF EXISTS chk_stock_non_negative;

ALTER TABLE products
    DROP COLUMN stock;
