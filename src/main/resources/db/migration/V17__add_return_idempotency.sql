-- Return request idempotency (double-submit protection).
--
-- A cashier double-click or a retried request must not reserve the same
-- units twice or create two return requests. The client sends an opaque
-- Idempotency-Key; the first committed return stores it together with a
-- SHA-256 hash of the request. A replay returns the original return and
-- a reused key with a different payload is rejected.
--
-- The key is nullable: older clients and admin-created returns may not
-- send one. The partial unique index enforces uniqueness only for rows
-- that actually carry a key.
ALTER TABLE sale_returns ADD COLUMN idempotency_key VARCHAR(64);
ALTER TABLE sale_returns ADD COLUMN request_hash VARCHAR(64);

CREATE UNIQUE INDEX idx_sale_returns_idempotency_key
    ON sale_returns(idempotency_key)
    WHERE idempotency_key IS NOT NULL;
