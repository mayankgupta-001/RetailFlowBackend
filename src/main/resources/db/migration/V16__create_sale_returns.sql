-- Returns and refunds (approval workflow).
--
-- A cashier opens a return request; stock and money move only when an
-- admin approves it. Pending requests reserve quantities so two
-- cashiers cannot promise the same unit back.
--
-- The return rows are the audit trail. The counters added to sales and
-- sale_items are a cache so invoice reads and reports do not have to
-- join the return tables.

CREATE TABLE sale_returns (
    id                  BIGSERIAL PRIMARY KEY,
    return_number       VARCHAR(64)  NOT NULL UNIQUE,
    credit_note_number  VARCHAR(64)  UNIQUE,
    sale_id             BIGINT       NOT NULL REFERENCES sales(id),
    status              VARCHAR(20)  NOT NULL,
    reason              VARCHAR(255),
    refund_method       VARCHAR(50)  NOT NULL,
    restocked           BOOLEAN      NOT NULL DEFAULT TRUE,
    refund_amount       NUMERIC(12,2) NOT NULL DEFAULT 0,
    taxable_amount      NUMERIC(12,2) NOT NULL DEFAULT 0,
    tax_amount          NUMERIC(12,2) NOT NULL DEFAULT 0,
    cgst_amount         NUMERIC(12,2) NOT NULL DEFAULT 0,
    sgst_amount         NUMERIC(12,2) NOT NULL DEFAULT 0,
    created_by          VARCHAR(100),
    created_at          TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_by         VARCHAR(100),
    reviewed_at         TIMESTAMP,
    rejection_reason    VARCHAR(255),
    CONSTRAINT chk_return_refund_non_negative CHECK (refund_amount >= 0)
);

CREATE INDEX idx_sale_returns_sale_id ON sale_returns(sale_id);
CREATE INDEX idx_sale_returns_status ON sale_returns(status);
CREATE INDEX idx_sale_returns_created_at ON sale_returns(created_at);

CREATE TABLE sale_return_items (
    id              BIGSERIAL PRIMARY KEY,
    return_id       BIGINT       NOT NULL REFERENCES sale_returns(id) ON DELETE CASCADE,
    sale_item_id    BIGINT       NOT NULL REFERENCES sale_items(id),
    quantity        INTEGER      NOT NULL,
    refund_amount   NUMERIC(12,2) NOT NULL DEFAULT 0,
    taxable_amount  NUMERIC(12,2) NOT NULL DEFAULT 0,
    tax_amount      NUMERIC(12,2) NOT NULL DEFAULT 0,
    cgst_amount     NUMERIC(12,2) NOT NULL DEFAULT 0,
    sgst_amount     NUMERIC(12,2) NOT NULL DEFAULT 0,
    CONSTRAINT chk_return_item_qty_positive CHECK (quantity > 0),
    CONSTRAINT chk_return_item_refund_non_negative CHECK (refund_amount >= 0)
);

CREATE INDEX idx_sale_return_items_return_id ON sale_return_items(return_id);
CREATE INDEX idx_sale_return_items_sale_item_id ON sale_return_items(sale_item_id);

-- Cached counters on sale lines.
ALTER TABLE sale_items ADD COLUMN returned_quantity INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN pending_return_quantity INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN refunded_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN refunded_taxable_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN refunded_tax_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN refunded_cgst_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN refunded_sgst_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN restocked_quantity INTEGER NOT NULL DEFAULT 0;

-- Pending money is tracked per line as well as per sale. The last
-- return of a line refunds the exact remainder, so it must know how
-- much earlier pending requests already reserved.
ALTER TABLE sale_items ADD COLUMN pending_refund_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN pending_taxable_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN pending_tax_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN pending_cgst_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sale_items ADD COLUMN pending_sgst_amount NUMERIC(12,2) NOT NULL DEFAULT 0;

-- Cached counters on the sale.
ALTER TABLE sales ADD COLUMN returned_total NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN pending_return_total NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN refunded_taxable_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN refunded_tax_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN refunded_cgst_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
ALTER TABLE sales ADD COLUMN refunded_sgst_amount NUMERIC(12,2) NOT NULL DEFAULT 0;
