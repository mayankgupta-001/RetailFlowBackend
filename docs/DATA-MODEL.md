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
app_users 0..1 ─── * businesses (owner_user_id)
app_users 1 ─── * store_memberships * ─── 1 stores * ─── 1 businesses

products 1 ─── * inventory_logs
    │
    └────── 1 ─── * sale_items * ─── 1 sales
                                      │
                                      ├── * sale_payments
                                      │
                                      └── * sale_returns ─── * sale_return_items

discounts (standalone, referenced by checkout request)
store_settings (legacy single-store identity; copied into the default store by V23)
checkout_idempotency 1 ─── 1 sales
invoice_counter, credit_note_counter (singleton rows)

V24 additions:
businesses 1 ── * products (shared catalogue)
products   1 ── * store_inventory * ── 1 stores
products   1 ── * inventory_logs    * ── 1 stores

V25 additions:
stores 1 ── * sales (store_id, originating/fulfilling store)
stores 1 ── * sale_returns (store_id, originating sale's store)
```

`sales → sale_items`, `sales → sale_payments`, and `sale_returns → sale_return_items` cascade on delete. `sale_items`, `sale_payments`, and `sale_return_items` are append-only history: sale items and payments snapshot the issued sale and are never rewritten, while `sale_items` and `sale_return_items` reference products/sales without cascade so history cannot silently disappear. Products with sales history are archived rather than deleted; products with no sales history can be hard-deleted after their `store_inventory` and `inventory_logs` rows are removed.

`businesses → stores → store_memberships` is the multi-store foundation (V23). V24 makes products business-scoped and moves stock into `store_inventory`, so the same product is shared by every store in a business while each store keeps an independent quantity. `inventory_logs.store_id` records which store each stock movement belongs to. V25 associates sales and sale returns with their originating store (`store_id`), so checkout, voiding, restocks, reports, and exports stay scoped to that store. Store settings remain a legacy global single-store identity for now. Purchase orders/receipts (issue #42) are not yet in the schema and must add required store associations when implemented; #62 does not duplicate purchasing tables.

## Tables

### `app_users`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `username` | Unique, required. |
| `password_hash` | BCrypt hash. |
| `role` | Legacy account role: `ADMIN` or `CASHIER` (`CHECK`). Kept for backward compatibility and account-management responses; runtime store authorization uses business ownership and `store_memberships`. |

### `businesses`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `name` | Required; non-blank (`CHECK`). |
| `owner_user_id` | Optional FK to `app_users`; indexed. The first existing `ADMIN` owns the default business after V23. Nullable for fresh databases until `AdminSeeder` links the seeded admin. |
| `created_at`, `updated_at` | Timestamps. |

### `stores`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `business_id` | Required FK to `businesses`. One business can own multiple stores. |
| `name` | Required; non-blank (`CHECK`). |
| `code` | Required, up to 50 characters, non-blank (`CHECK`); unique within a business via `UNIQUE (business_id, code)`. |
| `address`, `phone` | Optional store contact details. |
| `active` | Defaults to true; deactivating preserves historical data. |
| `created_at`, `updated_at` | Timestamps. |

V23 creates a default business and store from the first `store_settings` row. The store code is `DEFAULT`; the existing shop name, address, and phone are copied.

### `store_memberships`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `user_id` | Required FK to `app_users`, cascades on user delete. |
| `store_id` | Required FK to `stores`, cascades on store delete; indexed. |
| `role` | `BUSINESS_OWNER`, `STORE_ADMIN`, `CASHIER`, or `STOCKER` (`CHECK`). |
| `created_at`, `updated_at` | Timestamps. |

A user has at most one membership per store via `UNIQUE (user_id, store_id)`, while the same user can hold different roles at different stores. Existing accounts are migrated onto the default store: `ADMIN` becomes `BUSINESS_OWNER`, `CASHIER` becomes `CASHIER`. Creating a store through the stores API also creates a `BUSINESS_OWNER` membership for the business owner. Account-level legacy `app_users.role` stays unchanged.

Authorization reads memberships live rather than baking them into tokens. Business ownership through `businesses.owner_user_id` is authoritative and grants `BUSINESS_OWNER` on every store in that business even without a membership row; explicit membership roles grant the corresponding store role. Inactive stores (`stores.active = false`) remain readable in `/api/auth/me` context but cannot be selected for operational endpoints or store-admin membership management. These are runtime rules only; issue #60 requires no schema change.

### `products`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `business_id` | Required FK to `businesses`; indexed. Products are a shared catalogue within one business. |
| `name` | Required. |
| `barcode` | Unique, required. Generated when the client omits it. |
| `selling_price` | `NUMERIC(12,2)`, tax-inclusive (selling GST), ≥ 0. |
| `cost_price` | `NUMERIC(12,2)`, nullable, tax-inclusive (purchase GST), ≥ 0 when present. |
| `min_stock` | Integer, ≥ 0; shared low-stock threshold compared with each store's own stock. |
| `category` | Optional. |
| `tax_rate` | Selling-side GST rate baked into `selling_price`, `NUMERIC(5,2)`, 0–100. |
| `purchase_tax_rate` | Purchase-side GST rate baked into `cost_price`, `NUMERIC(5,2)`, 0–100, default 0. Independent of `tax_rate`. |
| `itc_eligible` | Boolean, default false. When true, purchase GST is recoverable and margin reporting uses the GST-exclusive cost basis. |
| `hsn_code` | Up to 8 characters. |
| `archived` | Boolean, default false. Archived products are excluded from the active catalogue, barcode checkout lookup, and new sales, but stay in the database for historical references. |
| `archived_at` | Timestamp when archived; null while active. |
| `created_at`, `updated_at` | Timestamps. |

### `store_inventory`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `store_id` | Required FK to `stores`. |
| `product_id` | Required FK to `products`; indexed. |
| `stock` | Integer, ≥ 0 (`CHECK`), default 0. A missing row for a store/product pair means stock 0. |
| `created_at`, `updated_at` | Timestamps. |

One row per store/product via `UNIQUE (store_id, product_id)`. Stock belongs to the store, not the shared product, so adjustments and checkouts affect only the selected store. V24 copies each legacy `products.stock` value into the default store's row before dropping `products.stock`, preserving existing quantities. Hard-deleting a product removes its `store_inventory` rows first.

### `inventory_logs`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `product_id` | FK to `products`. |
| `store_id` | Required FK to `stores`; indexed, and indexed with `product_id` for per-store history queries. |
| `type` | `STOCK_IN`, `STOCK_OUT`, `ADJUSTMENT`, or `DAMAGE`. |
| `quantity` | Positive integer; direction is implied by `type`. |
| `previous_stock`, `new_stock` | Stock before/after the change. |
| `reason` | Optional text (sale, return, supplier delivery, …). |
| `created_at` | Timestamp. |

`DAMAGE` is used for damaged returns: it records the audit event without changing stock. Each log belongs to the store whose stock moved; V24 backfills existing legacy logs to the default store.

### `sales`

| Column | Notes |
|---|---|
| `id` | `BIGSERIAL` primary key. |
| `invoice_number` | Unique; `INV-<FY>-<serial>`, installation-wide series shared across stores. |
| `store_id` | Required FK to `stores`; indexed alone and with `created_at`. The store that fulfilled the sale and owns any void/return restock. V25 backfills historical sales to the default store (lowest store ID). |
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
| `credit_note_number` | Unique, null until approval; `CN-<FY>-<serial>`, installation-wide series shared across stores. |
| `sale_id` | FK to `sales`. |
| `store_id` | Required FK to `stores`; indexed alone and with `created_at`. Retains the originating sale's store; approval restocks/writes off units in this store. V25 backfills historical returns from their sale's migrated store, with the default store as fallback. |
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

Both tables are seeded with the current financial year, so the first document after deployment only bumps the row. The series restarts automatically on April 1.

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
| V23 | `businesses`, `stores`, and `store_memberships` tables with constraints/indexes; seeds a default business/store and migrates existing users into default-store memberships |
| V24 | Adds `products.business_id`, creates `store_inventory`, adds `inventory_logs.store_id`, migrates legacy stock and logs to the default store, and drops `products.stock` |
| V25 | Adds required `store_id` associations and indexes to `sales` and `sale_returns`, backfills historical sales to the default store and historical returns from their sale's store with default fallback, and enforces `NOT NULL`/foreign keys |

Older migrations are PostgreSQL-specific (`pg_trgm`, `EXTRACT`, `to_char`), which is why most tests use Hibernate-generated H2 schemas instead of running Flyway. `MultiStoreMigrationTest` baselines H2 at V22 and runs the actual V23, V24, and V25 scripts against a legacy schema to guard their data migration and constraints.

## Invariants enforced by the database

- Unique: `products.barcode`, `sales.invoice_number`, `sale_returns.return_number`, `sale_returns.credit_note_number`, `app_users.username`, `checkout_idempotency.sale_id`, non-null `sale_returns.idempotency_key`, `stores (business_id, code)`, `store_memberships (user_id, store_id)`, and `store_inventory (store_id, product_id)`.
- Required store associations: `sales.store_id` and `sale_returns.store_id` are non-null foreign keys to `stores` (V25); a sale or return row cannot be inserted without an existing store.
- Non-negative checks on prices, totals, refunds, stock, counters, and discount values.
- Non-blank checks on business, store name, and store code.
- Positive checks on sale/return quantities and `sale_payments.amount`; `sale_payments.payment_method` is limited to `CASH`/`UPI`/`CARD`.
- `discounts.end_at >= start_at`.
- `app_users.role` limited to `ADMIN`/`CASHIER` (legacy compatibility); `store_memberships.role` limited to `BUSINESS_OWNER`/`STORE_ADMIN`/`CASHIER`/`STOCKER`.
- Singleton counters: `id = 1`.

Business rules that need more context — stock availability, over-return prevention, void guards, refund math — live in the service layer and are covered by tests.
