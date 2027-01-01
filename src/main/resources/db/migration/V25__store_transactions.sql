-- Store-associated sales and returns (issue #62).
--
-- Existing single-store installations are single-store after V23/V24, so
-- every historical sale belongs to the default store. Historical returns
-- inherit their originating sale's migrated store, with the default store
-- as a safety fallback so no return row is discarded. New sales and returns
-- always carry the authoritative store selected by the server.

ALTER TABLE sales
    ADD COLUMN store_id BIGINT;

UPDATE sales
SET store_id = (
    SELECT id
    FROM stores
    ORDER BY id
    LIMIT 1
)
WHERE store_id IS NULL;

ALTER TABLE sales
    ALTER COLUMN store_id SET NOT NULL;

ALTER TABLE sales
    ADD CONSTRAINT fk_sales_store
        FOREIGN KEY (store_id) REFERENCES stores(id);

CREATE INDEX idx_sales_store_id
    ON sales(store_id);

CREATE INDEX idx_sales_store_created_at
    ON sales(store_id, created_at);

ALTER TABLE sale_returns
    ADD COLUMN store_id BIGINT;

UPDATE sale_returns
SET store_id = (
    SELECT s.store_id
    FROM sales s
    WHERE s.id = sale_returns.sale_id
)
WHERE store_id IS NULL
  AND sale_id IS NOT NULL;

UPDATE sale_returns
SET store_id = (
    SELECT id
    FROM stores
    ORDER BY id
    LIMIT 1
)
WHERE store_id IS NULL;

ALTER TABLE sale_returns
    ALTER COLUMN store_id SET NOT NULL;

ALTER TABLE sale_returns
    ADD CONSTRAINT fk_sale_returns_store
        FOREIGN KEY (store_id) REFERENCES stores(id);

CREATE INDEX idx_sale_returns_store_id
    ON sale_returns(store_id);

CREATE INDEX idx_sale_returns_store_created_at
    ON sale_returns(store_id, created_at);
