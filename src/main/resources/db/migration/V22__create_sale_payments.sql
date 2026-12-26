-- Split payments (issue #39).
--
-- Each payment applied to a sale is stored as its own row instead of a
-- single column on sales. Existing sales are backfilled as one payment
-- equal to the invoice total, so historical invoices and reports still
-- show a complete payment breakdown. Zero-total sales (e.g. a 100%
-- discount) have no money movement and therefore no payment row.
--
-- sales.payment_method is kept as a legacy summary for backward
-- compatibility. It is populated for single-method sales and left null
-- when a sale is split across multiple methods.
CREATE TABLE sale_payments (
    id              BIGSERIAL PRIMARY KEY,
    sale_id         BIGINT NOT NULL REFERENCES sales(id) ON DELETE CASCADE,
    payment_method  VARCHAR(50) NOT NULL,
    amount          NUMERIC(12, 2) NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_sale_payment_amount_positive CHECK (amount > 0),
    CONSTRAINT chk_sale_payment_method_supported
        CHECK (payment_method IN ('CASH', 'UPI', 'CARD'))
);

CREATE INDEX idx_sale_payments_sale_id ON sale_payments(sale_id);

INSERT INTO sale_payments (sale_id, payment_method, amount, created_at)
SELECT id, payment_method, total, created_at
FROM sales
WHERE total > 0;

ALTER TABLE sales ALTER COLUMN payment_method DROP NOT NULL;
