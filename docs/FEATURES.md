# Features and Access

Feature guide for RetailFlow Backend. For endpoint payloads and status codes see [API Reference](API.md); for implementation details see [Architecture](ARCHITECTURE.md); for local setup see [Setup](SETUP.md).

## Access model

- `POST /api/auth/login` exchanges a username and password for a signed JWT, valid for 24 hours. Send it as `Authorization: Bearer <token>` on later requests.
- Public endpoints are login, demo status (`GET /api/demo/status`, used by the login page), product barcode images (`GET /api/products/{id}/barcode-image`, loaded by browser `<img>` tags), and `/error`. Every other request requires a valid token.
- Roles are `ADMIN` and `CASHIER`. Route guards and hidden buttons in the frontend are not a security boundary; the backend enforces every role rule.
- On first start, an `ADMIN` account is seeded from `ADMIN_USERNAME` / `ADMIN_PASSWORD` if that username does not already exist. Later accounts are created with `POST /api/auth/register` (admin only). `GET /api/users` lists accounts without password hashes, and `PUT /api/users/{id}` updates an account's username, role, and optionally its password (blank/omitted keeps the existing hash; non-blank passwords must be at least 6 characters). The last remaining `ADMIN` cannot be demoted, and password hashes are never returned.

| Capability | CASHIER | ADMIN |
|---|---|---|
| Browse/search products, look up barcodes, view barcode images | Yes | Yes |
| Read discounts and store settings | Yes | Yes |
| Checkout, look up/reprint invoices, create return requests, list returns for an invoice | Yes | Yes |
| View a product's inventory history | Yes | Yes |
| Create, edit, delete, archive, restore, and list archived products | No | Yes |
| Adjust stock | No | Yes |
| Create, edit, enable/disable, and delete scheduled discounts | No | Yes |
| List, create, and update user accounts | No | Yes |
| Update store settings | No | Yes |
| View sales report, void sales, manage the returns queue, view/export return reports | No | Yes |
| Manage the opt-in demo workspace (pause writes, manual reset) | No | Owner account only |

## Products and barcodes

- Admins create, update, delete, archive, and restore products. Any signed-in user can list the active catalogue, get by ID (archived products stay readable), or look up an active product by barcode (`GET /api/products/barcode/{barcode}`). The archived listing (`GET /api/products/archived`) is admin-only.
- `GET /api/products` is paginated (default 20, `size` 1-100) and sorted by name. `query` matches name, barcode, or category case-insensitively. `category=Uncategorized` selects products with no category. Archived products are excluded; `GET /api/products/archived` uses the same filters and pagination.
- Deleting a product with no sales history permanently removes it and any stock-adjustment logs that would block the foreign key. Deleting a product referenced by `sale_items` archives it instead (`archived=true`, `archivedAt` set): its row is kept so historical invoices, returns, reports, and inventory history keep working. Archived products are excluded from the active catalogue, barcode lookup, and new checkouts, and can be restored with `POST /api/products/{id}/restore`. `POST /api/products/{id}/archive` archives explicitly; both actions are admin-only and idempotent.
- Product responses include `archived` and `archivedAt`.
- Prices are GST-inclusive. `sellingPrice` carries the selling-side `taxRate`; optional `costPrice` carries an independent purchase-side `purchaseTaxRate` and `itcEligible` flag. Both rates are 0-100 and default to 0; `hsnCode` is at most 8 characters.
- On product update, omitting `taxRate`, `purchaseTaxRate`, or `itcEligible` keeps the stored value. `barcode` is generated when omitted on create.
- `GET /api/products/{id}/barcode-image` returns a PNG barcode generated with ZXing and is public so it can be used directly in an `<img>` tag.

## Inventory

- Admins adjust stock with `POST /api/inventory/adjust` using `STOCK_IN` (add), `STOCK_OUT` (subtract), or `ADJUSTMENT` (set stock to the counted physical quantity). Quantity must be positive; stock can never go negative, and stock-in checks for integer overflow.
- Automatic stock movements are written to the inventory log on checkout, voiding, and approved returns. Approved returns with `restocked=false` write a `DAMAGE` log without changing stock.
- `GET /api/inventory/logs/product/{productId}` returns paginated stock history for any signed-in user, newest first (default 20, `size` 1-100), including type, quantity, previous/new stock, and reason.

## Scheduled discounts

- Admins manage discounts with `POST`, `PUT`, `PATCH /api/discounts/{id}/status`, and `DELETE /api/discounts/{id}`. Any signed-in user can read discounts (`GET /api/discounts`, `GET /api/discounts/{id}`).
- A discount is `FIXED` or `PERCENTAGE`, has a `startAt` / `endAt` validity window, and an `active` flag. The list is paginated and newest first.
- Checkout applies a scheduled discount only while it is active and the current time is inside its window. The backend resolves the value; the client cannot supply it along with `discountId`.

## Checkout, GST, and invoices

- `POST /api/sales/checkout` creates a sale, deducts stock, writes inventory logs, and issues an invoice in one transaction.
- Request fields: `items` (`productId` and `quantity`), `payments` (one or more `{ "method", "amount" }` entries), optional legacy `paymentMethod` (`CASH`, `UPI`, `CARD`), optional manual `discount` with `discountType` (`FIXED` default, or `PERCENTAGE`), or optional scheduled `discountId`.
- Split payment: each payment entry must use `CASH`, `UPI`, or `CARD`, have an amount greater than `0` with at most two decimal places, and the amounts must sum exactly to the final sale total after discount and GST. Missing/empty payments, unknown methods, invalid amounts, underpayment, and overpayment are rejected with `400` before stock is touched.
- If `payments` and `paymentMethod` are both supplied, `payments` is authoritative. Legacy `paymentMethod` requests still work and record one payment equal to the final total (none for a zero-total sale). Each payment is persisted independently in `sale_payments` with method, amount, timestamp, and sale association; sale details, invoice reads, lookup results, void responses, and the sales report all include the payment breakdown. `paymentMethod` remains the single-method summary and is `null` for splits across multiple methods.
- The sale, payment rows, stock deductions, and inventory logs commit or roll back as one transaction.
- Manual and scheduled discounts are mutually exclusive. A manual discount must be non-negative and at most `MAX_DISCOUNT_AMOUNT` (default `5000.00`). A percentage cannot exceed 100%, and the discount cannot exceed the subtotal. For a scheduled discount, send `"discount": 0` and `"discountId": <id>`.
- Products are locked in ascending product-ID order and stock is validated inside the transaction, so concurrent checkouts cannot oversell. Archived products are rejected and cannot be added to a new sale, even when referenced directly by product ID.
- Prices are tax-inclusive. Per line, the backend splits the taxable value, tax, CGST, and SGST at the line's snapshot selling GST rate and rounds to paise. Sale lines snapshot product name, barcode, price, cost, purchase tax rate, ITC eligibility, selling tax rate, and HSN; later product edits never rewrite an issued invoice.
- Invoice numbers are consecutive per Indian financial year (April 1 to March 31) in the form `INV-<FY>-<serial>` (e.g. `INV-26-27-0001`), using a locked singleton counter so concurrent checkouts cannot share a serial. Existing documents are never renumbered.
- An optional `Idempotency-Key` header (1-64 characters) makes checkout retries safe. The same key with the same payload returns the original sale without creating duplicate payment rows; reusing it with a different cart, discount, or payment split is rejected with `400`. Split payment entries are hashed in canonical order, so reordered identical payments still replay the original sale.
- Signed-in users can look up invoices by partial invoice number (`GET /api/sales/lookup?query=`, up to 20 results), fetch a sale by ID, or fetch by invoice number for reprints. Supplier cost fields are omitted from these responses and included only in the admin sales report.

## Returns, refunds, and credit notes

- Any signed-in user creates a return on an invoice with `POST /api/sales/{saleId}/returns` and optional `Idempotency-Key`. Request fields: `items` (`saleItemId` and `quantity`), optional `reason`, `refundMethod` (`CASH`, `UPI`, `CARD`, `ORIGINAL`), and `restocked` (default `true`).
- A cashier's return is created as `PENDING` and moves no stock or money until an admin approves it. A return created by an admin is approved immediately in the same request.
- Quantities are reserved and validated against pending and approved returns, so a line cannot be over-returned and another cashier cannot reserve the same units.
- The refund is the post-discount, tax-inclusive value of the returned units with a proportional tax split, clamped to what remains so the last return of a line refunds the exact remaining amount.
- `restocked=false` is for damaged goods: the customer is still refunded, stock is not increased, a `DAMAGE` inventory log is written, and reporting treats the cost as unrecovered.
- `POST /api/returns/{id}/approve` restocks (or writes off damaged units) and assigns a credit note number `CN-<FY>-<serial>` (consecutive per financial year, e.g. `CN-26-27-0001`). `POST /api/returns/{id}/reject` releases the reservation; its optional body can carry `{ "reason": "..." }`.
- Signed-in users can list returns for a sale. Admins can search the paginated queue/history (`GET /api/returns?status=&query=&page=&size=`), view one return, approve, or reject. Returns cannot be approved or rejected twice.

## Voiding

- Admins void a sale with `POST /api/sales/{id}/void`. Voiding locks the sale, restores the stock it consumed, writes inventory logs, and marks the sale voided while keeping it in history.
- Voiding is refused when the sale has a `PENDING` or `APPROVED` return, because an approved return may already have restocked units. Voiding twice is also rejected.

## Reports and exports

- `GET /api/sales?from=&to=&page=&size=` (admin) returns sales newest first for an ISO-8601 window interpreted in `Asia/Kolkata`. Each line includes snapshot cost, purchase GST rate, and ITC eligibility so the frontend can compute GST-aware gross profit and margin:
  - Revenue is the GST-exclusive taxable value, net of refunded taxable value.
  - Cost basis is ITC-aware: GST-exclusive purchase cost when ITC is eligible, otherwise the full GST-inclusive cost, rounded to paise using `GstCalculator.costBasis`.
- `GET /api/returns/report?from=&to=` (admin) aggregates returns by method, reason, product, cashier, and day, with refund totals, taxable/tax splits, returned and damaged units, return rate, and damaged cost. Only `APPROVED` returns contribute refund money and units; pending and rejected returns contribute counts. Return rate is `null` when nothing was sold in the window.
- `GET /api/returns/export?from=&to=&status=` (admin) returns the full, unpaginated return list for CSV export.

## Store settings and GST registration

- Any signed-in user can read store settings (`GET /api/settings/store`) for receipts; only admins can update them (`PUT /api/settings/store`).
- Fields: `shopName` (required), optional `address` and `phone`, `stateCode`, and `gstin`.
- `stateCode` must be two digits or empty. When both are supplied, the state code must match the first two characters of the GSTIN. A GSTIN must match the standard 15-character format and is normalized to uppercase.
- An empty GSTIN means the store is unregistered: the response exposes `gstRegistered` as `false`, and documents are labelled "Invoice" instead of "Tax Invoice".

## Public demo workspace (opt-in)

- Demo mode is off by default. Setting `DEMO_MODE=true` enables demo endpoints and provisions the demo login account from `DEMO_USERNAME` / `DEMO_PASSWORD`. The demo login must differ from `ADMIN_USERNAME`; it is created as an `ADMIN` so visitors can explore every workflow.
- Startup provisions only the owner account and the demo account. It does not seed products, sales, returns, discounts, store settings, or any other business data. There is no built-in demo content: the workspace starts empty.
- Nothing resets automatically. There is no reset at startup, no scheduled reset, and no reset when the workspace is empty. `DemoDataService.reset()` runs only when the owner calls `POST /api/demo/reset`.
- `GET /api/demo/status` is public so the login page can show the demo credentials. It returns `enabled`, `username`, `password`, `writesEnabled`, and `canManage`; credentials are `null` when demo mode is off, and there is no reset interval field.
- The owner is the account named by `ADMIN_USERNAME`, not merely any `ADMIN`. Only the owner can pause or resume visitor writes (`PATCH /api/demo/writes` with `{ "enabled": true|false }`) and trigger a manual reset (`POST /api/demo/reset`). Other accounts, including the demo `ADMIN`, receive `403`; management calls when demo mode is off receive `404`.
- While writes are paused, `DemoWriteInterceptor` rejects every non-safe API request (`POST`, `PUT`, `PATCH`, `DELETE`) from non-owner accounts with `403`, regardless of role. Reads remain available, and the owner can always write so editing can be resumed.
- A manual reset permanently deletes checkout idempotency rows, sale return items, returns, sale payments, sale items, sales, inventory logs, discounts, products, invoice and credit-note counters, store settings, and every user except the owner and demo accounts. It returns counts for products, sales, returns, discounts, and removed users. The `demo_control` write switch is stored outside business data and survives the reset, as do the owner and demo accounts; the demo account is re-ensured afterwards. No sample data is created, so the workspace remains empty.
- The write switch is persisted in `demo_control` by `V23__restore_demo_control.sql` and is read from the database on every non-owner mutation.

## Consistency guarantees

| Concern | Mechanism |
|---|---|
| Double checkout or double return request | `Idempotency-Key`, request hash, and database unique constraints |
| Concurrent stock changes | Pessimistic row locks on products in sorted ID order |
| Duplicate invoice or credit-note serial | Locked singleton counter row held until commit |
| Over-returning or approving twice | Reserved quantities, cached return counters, row locks, and status checks |
| Void racing a return | Sale row lock and pending/approved return guard |
| Historical accuracy | Product/tax snapshots on sale lines and audit rows for returns |
| Schema consistency | Flyway migrations and Hibernate `ddl-auto=validate` |

## API conventions and testing

- Errors return a single JSON `error` message with status `400` (validation or rejected business rule), `401` (missing/invalid/expired token), `403` (wrong role), `404` (missing resource), or `409` (unique/constraint conflict).
- Paginated endpoints use `page` (0-based) and `size` (1-100). Dates use ISO-8601 local date-time in `Asia/Kolkata`; money is decimal rupees with two fraction digits.
- See [API Reference](API.md) for every endpoint and payload, [Data Model](DATA-MODEL.md) for tables and invariants, and [Operations](OPERATIONS.md) for builds and deployment.
- Run the suite with `./mvnw test` (Windows: `.\mvnw.cmd test`). Tests use H2 in PostgreSQL mode and need no external database; see [Setup](SETUP.md) for details and [Contributing](../CONTRIBUTING.md) for workflow rules.
- If something is missing, unclear, or not working as described here, read the [issue guidelines](ISSUES.md) and open an issue with the matching template.
