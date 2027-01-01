# Data Model

PostgreSQL is the production database. Flyway owns the schema; Hibernate runs with `ddl-auto=validate` and never creates or alters tables. Tests use H2 in PostgreSQL compatibility mode and build the schema from the entities.

## Principles

- **Money** is `NUMERIC(12,2)` in rupees.
- **Snapshots over joins** — issued invoices copy product name, barcode, price, cost, purchase GST rate, ITC eligibility, selling tax rate, and HSN. Later product edits never rewrite history.
- **Audit rows plus cached counters** — `sale_returns` / `sale_return_items` are the return audit trail; counters on `sales` and `sale_items` are a read cache so invoice reads and reports stay net of refunds.
- **Forward-only migrations** - an applied migration is never edited; schema changes are new `V<n>__...sql` files.
- **Local time zone** — each connection runs `SET TIME ZONE 'Asia/Kolkata'`, so `TIMESTAMP` columns and report windows use IST.

## Relationships

```text
app_users (standalone)

products 1 ─── * inventory_logs
    │
    └────── 1 ─── * sale_items * ─── 1 sales
                                      │
                                      ├── * sale_payments
                                      │
                                      └── * sale_returns ─── * sale_return_items

discounts (standalone, referenced by checkout request)
store_settings (single row in practice)
checkout_idempotency 1 ─── 1 sales
invoice_counter, credit_note_counter (singleton rows)
demo_control (single row, opt-in demo write switch)
```

`sales → sale_items`, `sales → sale_payments`, and `sale_returns → sale_return_items` cascade on delete. `sale_items`, `sale_payments`, and `sale_return_items` are append-only history: sale items and payments snapshot the issued sale and are never rewritten, while `sale_items` and `sale_return_items` reference products/sales without cascade so history cannot silently disappear. Products with sales history are archived rather than deleted; products with no sales history can be hard-deleted after their `inventory_logs` rows are removed.

## Tables

### `app_users`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `username` | Unique, required. |
| `password_hash` | BCrypt hash. |
| `role` | `ADMIN` or `CASHIER` (`CHECK`). |

### `products`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `name` | Required. |
| `barcode` | Unique, required. Generated when the client omits it. |
| `selling_price` | `NUMERIC(12,2)`, tax-inclusive (selling GST), ≥ 0. |
| `cost_price` | `NUMERIC(12,2)`, nullable, tax-inclusive (purchase GST), ≥ 0 when present. |
| `stock` | Integer, ≥ 0. |
| `min_stock` | Integer, ≥ 0; drives low-stock views. |
| `category` | Optional. |
| `tax_rate` | Selling-side GST rate baked into `selling_price`, `NUMERIC(5,2)`, 0–100. |
| `purchase_tax_rate` | Purchase-side GST rate baked into `cost_price`, `NUMERIC(5,2)`, 0–100, default 0. Independent of `tax_rate`. |
| `itc_eligible` | Boolean, default false. When true, purchase GST is recoverable and margin reporting uses the GST-exclusive cost basis. |
| `hsn_code` | Up to 8 characters. |
| `archived` | Boolean, default false. Archived products are excluded from the active catalogue, barcode checkout lookup, and new sales, but stay in the database for historical references. |
| `archived_at` | Timestamp when archived; null while active. |
| `created_at`, `updated_at` | Timestamps. |

### `inventory_logs`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `product_id` | FK to `products`. |
| `type` | `STOCK_IN`, `STOCK_OUT`, `ADJUSTMENT`, or `DAMAGE`. |
| `quantity` | Positive integer; direction is implied by `type`. |
| `previous_stock`, `new_stock` | Stock before/after the change. |
| `reason` | Optional text (sale, return, supplier delivery, …). |
| `created_at` | Timestamp. |

`DAMAGE` is used for damaged returns: it records the audit event without changing stock.

### `sales`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `invoice_number` | Unique; `INV-<FY>-<serial>`. |
| `subtotal`, `discount`, `total` | Non-negative amounts. |
| `payment_method` | Legacy summary, nullable. `CASH`, `UPI`, or `CARD` for single-method sales; `null` when the sale is split across multiple methods. The complete breakdown lives in `sale_payments`. |
| `created_at` | Timestamp. |
| `voided` | Defaults to false. |
| `sold_by` | Username snapshot; nullable for pre-attribution sales (backfilled in V13 when an admin exists). |
| `taxable_amount`, `tax_amount`, `cgst_amount`, `sgst_amount` | Nullable for pre-GST sales; totals otherwise. |
| `returned_total` | Cached total of approved refunds. |
| `pending_return_total` | Cached total of pending refunds. |
| `refunded_taxable_amount`, `refunded_tax_amount`, `refunded_cgst_amount`, `refunded_sgst_amount` | Cached tax refunded on approved returns. |

### `sale_items`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `sale_id` | FK to `sales`, cascades on delete. |
| `product_id` | FK to `products` (no cascade). |
| `product_name`, `barcode` | Snapshots. |
| `price`, `quantity`, `subtotal` | Line pricing at sale time. |
| `cost_price` | Snapshot, nullable for pre-margin lines. |
| `purchase_tax_rate`, `itc_eligible` | Purchase-side GST and ITC snapshot, defaulting to 0% and false for legacy lines. |
| `tax_rate`, `hsn_code` | Selling-side GST and HSN snapshots. |
| `taxable_amount`, `tax_amount`, `cgst_amount`, `sgst_amount` | Nullable for pre-GST lines. |
| `returned_quantity`, `pending_return_quantity`, `restocked_quantity` | Return counters. |
| `refunded_amount`, `refunded_taxable_amount`, `refunded_tax_amount`, `refunded_cgst_amount`, `refunded_sgst_amount` | Approved refunds. |
| `pending_refund_amount`, `pending_taxable_amount`, `pending_tax_amount`, `pending_cgst_amount`, `pending_sgst_amount` | Reservations held by pending returns. |

### `sale_payments`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `sale_id` | FK to `sales`, cascades on delete; indexed. |
| `payment_method` | `CASH`, `UPI`, or `CARD` (`CHECK`). |
| `amount` | `NUMERIC(12,2)`, greater than 0 (`CHECK`). |
| `created_at` | Timestamp. |

One row per payment applied to a sale. A split-payment checkout records multiple rows whose amounts sum to the final sale total after discount and GST. Legacy single-payment sales have one row equal to the total; zero-total legacy sales have none. V22 backfilled one row per historical sale with `total > 0`.

### `sale_returns`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `return_number` | Unique; `RR-<invoice>-<n>`. |
| `credit_note_number` | Unique, null until approval; `CN-<FY>-<serial>`. |
| `sale_id` | FK to `sales`. |
| `status` | `PENDING`, `APPROVED`, `REJECTED`. |
| `reason` | Optional customer reason (≤ 255). |
| `refund_method` | `CASH`, `UPI`, `CARD`, `ORIGINAL`. |
| `restocked` | False marks damaged goods. |
| `refund_amount`, `taxable_amount`, `tax_amount`, `cgst_amount`, `sgst_amount` | Refund totals. |
| `created_by`, `created_at` | Who requested it and when. |
| `reviewed_by`, `reviewed_at` | Who decided and when. |
| `rejection_reason` | Optional admin note. |
| `idempotency_key` | Nullable; unique when present (partial index). |
| `request_hash` | SHA-256 of the canonical request. |

### `sale_return_items`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `return_id` | FK to `sale_returns`, cascades on delete. |
| `sale_item_id` | FK to the returned sale line. |
| `quantity` | Positive. |
| `refund_amount`, `taxable_amount`, `tax_amount`, `cgst_amount`, `sgst_amount` | Line refund split. |

### `discounts`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `name` | Required. |
| `type` | `FIXED` or `PERCENTAGE`. |
| `discount_value` | Renamed from `value` in V9 because `value` is a reserved word. Non-negative. |
| `start_at`, `end_at` | Validity window; `end_at ≥ start_at`. |
| `active` | Defaults to true; indexed. |
| `created_at`, `updated_at` | Timestamps. |

### `store_settings`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key; one row is created by V10 and used in practice. |
| `shop_name` | Required. |
| `address`, `phone` | Optional. |
| `state_code` | Two digits (or empty). |
| `gstin` | Up to 15 characters; empty means unregistered. |
| `updated_at` | Timestamp. |

`StoreSettingsResponse` derives `gstRegistered` from the presence of a GSTIN; invoices render as "Tax Invoice" only then.

### `checkout_idempotency`

| Column | Notes |
|---|---|
| `idempotency_key` | `VARCHAR(64)` primary key. |
| `sale_id` | Unique; FK to `sales`, cascades on delete. |
| `request_hash` | SHA-256 of the canonical request. |
| `created_at` | Timestamp. |

### `invoice_counter` and `credit_note_counter`

| Column | Notes |
|---|---|
| `id` | Always `1`, enforced by `CHECK (id = 1)`. |
| `financial_year` | `VARCHAR(7)`, e.g. `26-27`. |
| `last_number` | Non-negative; incremented under a pessimistic row lock. |

Both tables are seeded with the current financial year, so the first document after deployment only bumps the row. The series restarts automatically on April 1. A manual demo reset deletes both rows; the next document recreates the current-year row.

### `demo_control`

| Column | Notes |
|---|---|
| `id` | Always `1`, enforced by `CHECK (id = 1)`. |
| `writes_enabled` | Boolean, default true. When false, non-owner mutating API calls are rejected while demo mode is on. |
| `updated_at` | Timestamp of the last switch change. |
| `updated_by` | Username that last changed the switch, or `system`. |

The opt-in demo feature uses this single row as the owner's pause/resume switch. It is intentionally outside business data: a manual reset and an application restart leave the switch untouched. Demo mode itself creates no business rows, and startup only ensures the demo account exists.

## Flyway history

| Version | Purpose |
|---|---|
| V1 | `products` table |
| V2 | `inventory_logs` table |
| V3 | `sales` table |
| V4 | `sale_items` table and indexes |
| V5 | `sales.voided` |
| V6 | `app_users` table |
| V7 | Sales performance indexes, including the `pg_trgm` GIN index for invoice search |
| V8 | `discounts` table |
| V9 | Rename `discounts.value` → `discount_value` |
| V10 | GST columns, `store_settings` table and seed row |
| V11 | `invoice_counter` table and financial-year seed |
| V12 | `sales.sold_by` and index |
| V13 | Backfill `sold_by` for pre-attribution sales |
| V14 | `sale_items.cost_price` snapshot |
| V15 | `checkout_idempotency` table |
| V16 | `sale_returns`, `sale_return_items`, and cached return counters |
| V17 | Return idempotency columns and partial unique index |
| V18 | `credit_note_counter` table and financial-year seed |
| V19 | Original demo control table (reverted feature; file kept so already-migrated databases validate) |
| V20 | Drop orphaned `demo_control`; purchase-side GST rate and ITC eligibility on products and sale-item snapshots |
| V21 | Product archiving columns (`archived`, `archived_at`) and index; existing products default to active |
| V22 | `sale_payments` table and index; backfills historical payments from `sales` and makes `sales.payment_method` nullable |
| V23 | Restore `demo_control` for the opt-in demo write switch (`V20` dropped the original table); seeds the single `id = 1` row |

Migrations are PostgreSQL-specific (`pg_trgm`, `EXTRACT`, `to_char`), which is why tests use Hibernate-generated H2 schemas instead of running Flyway.

## Invariants enforced by the database

- Unique: `products.barcode`, `sales.invoice_number`, `sale_returns.return_number`, `sale_returns.credit_note_number`, `app_users.username`, `checkout_idempotency.sale_id`, and non-null `sale_returns.idempotency_key`.
- Non-negative checks on prices, totals, refunds, stock, counters, and discount values.
- Positive checks on sale/return quantities and `sale_payments.amount`; `sale_payments.payment_method` is limited to `CASH`/`UPI`/`CARD`.
- `discounts.end_at >= start_at`.
- `role` limited to `ADMIN`/`CASHIER`.
- Singleton counters and `demo_control`: `id = 1`.

Business rules that need more context — stock availability, over-return prevention, void guards, refund math — live in the service layer and are covered by tests.
