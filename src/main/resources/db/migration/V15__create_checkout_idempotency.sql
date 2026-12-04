-- Checkout idempotency (double-submit protection).
--
-- A POS retry - a double click, a flaky network, a refresh after the
-- request actually committed - must not deduct stock or issue a second
-- invoice. The client sends an opaque Idempotency-Key per cart; the
-- first successful checkout stores it with the sale it produced, and
-- every replay returns that same sale.
--
-- request_hash is the SHA-256 of the canonical request (sorted lines,
-- discount, payment, cashier). Reusing a key for a different cart is a
-- client bug, so it is rejected instead of silently returning a sale
-- that does not match what was just submitted.
CREATE TABLE checkout_idempotency (
    idempotency_key VARCHAR(64) PRIMARY KEY,
    sale_id         BIGINT      NOT NULL UNIQUE
                                REFERENCES sales(id) ON DELETE CASCADE,
    request_hash    VARCHAR(64) NOT NULL,
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);
