-- Product archiving (issue #41).
--
-- Products referenced by sale_items cannot be hard-deleted without
-- breaking historical invoices, returns, reports or audit records, and
-- sale_items.product_id intentionally has no ON DELETE CASCADE. Admins
-- archive those products instead: archived rows stay in the database so
-- every historical reference and snapshot remains intact, but they are
-- excluded from the active catalogue, barcode lookup and new checkouts.
--
-- Existing products default to active (archived = FALSE) so no data is
-- changed or lost during migration.

ALTER TABLE products
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN archived_at TIMESTAMP;

CREATE INDEX idx_products_archived ON products(archived);
