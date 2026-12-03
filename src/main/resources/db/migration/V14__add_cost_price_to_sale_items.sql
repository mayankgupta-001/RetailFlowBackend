-- Cost snapshot for margin reporting.
--
-- The product's cost price at the moment of the sale is copied onto the
-- line, exactly like price and the GST fields. Editing a product later
-- must not rewrite the profit of an invoice that has already been issued.
--
-- Nullable on purpose. Lines recorded before margin tracking existed have
-- no trustworthy historical cost (today's product cost is not the cost of
-- last month's sale), so reports skip them instead of inventing a number.
ALTER TABLE sale_items
    ADD COLUMN cost_price NUMERIC(12,2);

ALTER TABLE sale_items
    ADD CONSTRAINT chk_sale_item_cost_price_non_negative
    CHECK (cost_price IS NULL OR cost_price >= 0);
