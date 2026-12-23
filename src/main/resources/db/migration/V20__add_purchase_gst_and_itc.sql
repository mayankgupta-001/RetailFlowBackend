-- Purchase-side GST rate and input tax credit (ITC) eligibility.
--
-- Products now carry two independent GST rates:
--   * tax_rate          - baked into selling_price (customer-facing MRP)
--   * purchase_tax_rate - baked into cost_price (supplier invoice)
--
-- Both prices are tax-inclusive. For profit, the cost basis depends on
-- whether the input GST on the purchase can be claimed as ITC:
--   * ITC eligible   -> COGS is the GST-exclusive cost (input GST is
--                       recoverable, so it is not an expense)
--   * ITC not eligible -> COGS is the full GST-inclusive cost
--
-- Defaults keep existing products and existing sale lines on the safe
-- old behaviour: 0% purchase GST and no ITC, which makes cost basis equal
-- to the full GST-inclusive cost.

-- V19 is reserved for the reverted demo control migration. Keeping its
-- exact file here lets databases where that migration already ran pass
-- Flyway validation; this migration then removes the orphaned table.
DROP TABLE IF EXISTS demo_control;

ALTER TABLE products
    ADD COLUMN purchase_tax_rate NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN itc_eligible BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE products
    ADD CONSTRAINT chk_products_purchase_tax_rate
    CHECK (purchase_tax_rate >= 0 AND purchase_tax_rate <= 100);

-- Snapshot both fields per sale line, exactly like cost_price and the
-- selling-side GST fields, so later product edits never rewrite an
-- already-issued invoice's margin.
ALTER TABLE sale_items
    ADD COLUMN purchase_tax_rate NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN itc_eligible BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE sale_items
    ADD CONSTRAINT chk_sale_item_purchase_tax_rate
    CHECK (purchase_tax_rate >= 0 AND purchase_tax_rate <= 100);
