-- Who rang the sale up.
--
-- The username is snapshotted instead of being a foreign key: a receipt
-- should keep naming the person who took the money even if the account
-- is later renamed or removed, exactly like the invoice number snapshot.
--
-- Nullable on purpose. Sales recorded before this column existed have no
-- cashier, and the analytics view groups them as "Unattributed" rather
-- than inventing a name.
ALTER TABLE sales ADD COLUMN sold_by VARCHAR(100);

CREATE INDEX idx_sales_sold_by
    ON sales (sold_by);
