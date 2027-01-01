# Features and Access

Feature guide for RetailFlow Backend. For endpoint payloads and status codes see [API Reference](API.md); for implementation details see [Architecture](ARCHITECTURE.md); for local setup see [Setup](SETUP.md).

## Access model

- `POST /api/auth/login` exchanges a username and password for a signed JWT, valid for 24 hours. Send it as `Authorization: Bearer <token>` on later requests. `GET /api/auth/me` returns the caller's account context and effective store memberships.
- Public endpoints are login and `/error`. Every other request, including product barcode images, requires a valid token.
- `ADMIN` and `CASHIER` remain legacy account roles in login/user responses. Authorization uses live store memberships (`BUSINESS_OWNER`, `STORE_ADMIN`, `CASHIER`, `STOCKER`) plus business ownership, loaded from the database on every request. Changes to memberships or store status take effect immediately without issuing a new token.
- Store-scoped endpoints accept an optional `X-Store-Id` header, `storeId` query parameter, or `storeId` path variable. Supplied IDs must agree and must identify an active authorized store; cross-store, cross-business, inactive, conflicting, or malformed IDs are rejected with `403`. With no ID supplied, the lowest-ID active authorized store is used. Every sale and return belongs permanently to its originating store; voiding, returning, direct reads, and reports must occur in that store, and a mismatch returns `403` without moving stock.
- Route guards and hidden buttons in the frontend are not a security boundary; the backend enforces every store and role rule.
- On first start, an `ADMIN` account is seeded from `ADMIN_USERNAME` / `ADMIN_PASSWORD` if that username does not already exist. Later accounts are created with `POST /api/auth/register` (business owner only). `GET /api/users` lists accounts without password hashes, and `PUT /api/users/{id}` updates an account's username, role, and optionally its password (blank/omitted keeps the existing hash; non-blank passwords must be at least 6 characters). The last remaining legacy `ADMIN` cannot be demoted, and password hashes are never returned.

| Capability | BUSINESS_OWNER | STORE_ADMIN | CASHIER | STOCKER |
|---|---|---|---|---|
| Browse/search products, view low-stock lists, look up barcodes, view barcode images | Yes | Yes | Yes | Yes |
| Read discounts and store settings | Yes | Yes | Yes | Yes |
| Checkout, look up/reprint invoices | Yes | Yes | Yes | No |
| Create returns and list returns for an invoice | Yes | Yes | Yes | No |
| Create, edit, delete, archive, restore, and list archived products | Yes | Yes | No | Yes |
| Adjust stock and view inventory history | Yes | Yes | No | Yes |
| Create, edit, enable/disable, and delete scheduled discounts | Yes | Yes | No | No |
| List, create, and update user accounts | Yes | No | No | No |
| Update store settings | Yes | Yes | No | No |
| View sales report, void sales, manage the returns queue, view/export return reports | Yes | Yes | No | No |
| Manage stores (`/api/stores`) | Owned business only | No | No | No |
| Manage store memberships | On owned stores | Assigned active store, `CASHIER`/`STOCKER` only | No | No |

## Products and barcodes

- Products form a shared catalogue for the caller's business. Every active store sees the same product definitions, barcodes, prices, tax settings, and `minStock`, while each store keeps its own stock quantity. Creating a product with initial `stock` sets that quantity only in the selected store; other stores see it at zero until stocked there.
- Business owners, store admins, and stockers create, update, delete, archive, and restore products. Any active store role can list the active catalogue, get by ID (archived products stay readable), or look up an active product by barcode (`GET /api/products/barcode/{barcode}`). The archived listing (`GET /api/products/archived`) is limited to owners, store admins, and stockers.
- `GET /api/products` is paginated (default 20, `size` 1-100), sorted by name, and returns the selected store's stock. `query` matches name, barcode, or category case-insensitively. `category=Uncategorized` selects products with no category. `lowStock=true` filters to products whose stock in the selected store is at or below `minStock`. `GET /api/products/low-stock` is a dedicated low-stock endpoint with the same query, category, and pagination options; a missing stock row for the selected store counts as zero. Archived products are excluded, and `GET /api/products/archived` uses the same query/category filters and pagination.
- Deleting a product with no sales history permanently removes it along with its per-store inventory rows and stock-adjustment logs. Deleting a product referenced by `sale_items` archives it instead (`archived=true`, `archivedAt` set): its row is kept so historical invoices, returns, reports, and inventory history keep working. Archived products are excluded from the active catalogue, barcode lookup, and new checkouts, and can be restored with `POST /api/products/{id}/restore`. `POST /api/products/{id}/archive` archives explicitly; both actions require an owner, store admin, or stocker role and are idempotent.
- Product responses include `archived`, `archivedAt`, `storeId` (the selected store), and `stock` for that store. Products from another business return `404` for reads and mutations.
- Prices are GST-inclusive. `sellingPrice` carries the selling-side `taxRate`; optional `costPrice` carries an independent purchase-side `purchaseTaxRate` and `itcEligible` flag. Both rates are 0-100 and default to 0; `hsnCode` is at most 8 characters.
- On product update, omitting `taxRate`, `purchaseTaxRate`, or `itcEligible` keeps the stored value. `barcode` is generated when omitted on create.
- `GET /api/products/{id}/barcode-image` returns a PNG barcode generated with ZXing for a product in the caller's business. It requires authentication and any active store role; the frontend should fetch it with the bearer token and render it through a blob URL. Products from another business return `404`.

## Inventory

- Business owners, store admins, and stockers adjust stock with `POST /api/inventory/adjust` using `STOCK_IN` (add), `STOCK_OUT` (subtract), or `ADJUSTMENT` (set stock to the counted physical quantity). Adjustments affect only the selected store's inventory for that product; other stores stay unchanged. If the selected store has no inventory row yet, it starts from zero. Quantity must be positive; stock can never go negative, and stock-in checks for integer overflow.
- Automatic stock movements are written to the inventory log on checkout, voiding, and approved returns for the sale's originating store. Approved returns with `restocked=false` write a `DAMAGE` log against that store without changing stock.
- `GET /api/inventory/logs/product/{productId}` returns paginated stock history for business owners, store admins, and stockers, newest first (default 20, `size` 1-100), including type, quantity, previous/new stock, reason, and `storeId`. Logs are filtered to the selected store, so one store's movements are not mixed into another's history.
- Purchase orders and receipts (#42) are not yet implemented; #62 intentionally does not duplicate purchasing. When #42 lands, purchase orders/receipts must carry a required receiving store association and post receipts as selected-store `STOCK_IN` adjustments into that store only. Until then, stock received outside the system is recorded with `POST /api/inventory/adjust`.

## Scheduled discounts

- Business owners and store admins manage discounts with `POST`, `PUT`, `PATCH /api/discounts/{id}/status`, and `DELETE /api/discounts/{id}`. Any active store role can read discounts (`GET /api/discounts`, `GET /api/discounts/{id}`).
- A discount is `FIXED` or `PERCENTAGE`, has a `startAt` / `endAt` validity window, and an `active` flag. The list is paginated and newest first.
- Checkout applies a scheduled discount only while it is active and the current time is inside its window. The backend resolves the value; the client cannot supply it along with `discountId`.

## Checkout, GST, and invoices

- `POST /api/sales/checkout` creates a sale associated with the selected store, validates and deducts stock from that store, writes store-specific inventory logs, and issues an invoice in one transaction. Sale responses include `storeId`, `storeName`, and `storeCode`.
- Request fields: `items` (`productId` and `quantity`), `payments` (one or more `{ "method", "amount" }` entries), optional legacy `paymentMethod` (`CASH`, `UPI`, `CARD`), optional manual `discount` with `discountType` (`FIXED` default, or `PERCENTAGE`), or optional scheduled `discountId`.
- Split payment: each payment entry must use `CASH`, `UPI`, or `CARD`, have an amount greater than `0` with at most two decimal places, and the amounts must sum exactly to the final sale total after discount and GST. Missing/empty payments, unknown methods, invalid amounts, underpayment, and overpayment are rejected with `400` before stock is touched.
- If `payments` and `paymentMethod` are both supplied, `payments` is authoritative. Legacy `paymentMethod` requests still work and record one payment equal to the final total (none for a zero-total sale). Each payment is persisted independently in `sale_payments` with method, amount, timestamp, and sale association; sale details, invoice reads, lookup results, void responses, and the sales report all include the payment breakdown. `paymentMethod` remains the single-method summary and is `null` for splits across multiple methods.
- The sale, payment rows, stock deductions, and inventory logs commit or roll back as one transaction.
- Manual and scheduled discounts are mutually exclusive. A manual discount must be non-negative and at most `MAX_DISCOUNT_AMOUNT` (default `5000.00`). A percentage cannot exceed 100%, and the discount cannot exceed the subtotal. For a scheduled discount, send `"discount": 0` and `"discountId": <id>`.
- Products are locked in ascending product-ID order, each selected store's inventory row is locked when stock moves, and selected-store stock is validated inside the transaction, so concurrent checkouts cannot oversell. A product with enough stock only in another store is rejected with `400`. Products from another business return `404`, and archived products cannot be added to a new sale even when referenced directly by product ID.
- Prices are tax-inclusive. Per line, the backend splits the taxable value, tax, CGST, and SGST at the line's snapshot selling GST rate and rounds to paise. Sale lines snapshot product name, barcode, price, cost, purchase tax rate, ITC eligibility, selling tax rate, and HSN; later product edits never rewrite an issued invoice.
- Invoice numbers are consecutive per Indian financial year (April 1 to March 31) in the form `INV-<FY>-<serial>` (e.g. `INV-26-27-0001`), using a locked singleton counter so concurrent checkouts cannot share a serial. The series is installation-wide and shared across all stores, not per-store. Existing documents are never renumbered.
- An optional `Idempotency-Key` header (1-64 characters) makes checkout retries safe. The request hash includes the resolved store ID: the same key with the same payload from the same store returns the original sale without creating duplicate payment rows; replaying it from another store returns `403`; reusing it with a different cart, discount, or payment split is rejected with `400`. Split payment entries are hashed in canonical order, so reordered identical payments still replay the original sale.
- Business owners, store admins, and cashiers can look up invoices by partial invoice number (`GET /api/sales/lookup?query=`, up to 20 results), fetch a sale by ID, or fetch by invoice number for reprints. Lookup results are scoped to the selected store, and fetching a sale from another store returns `403`. Supplier cost fields are omitted from these responses and included only in the owner/store-admin sales report.

## Returns, refunds, and credit notes

- Business owners, store admins, and cashiers create a return on an invoice with `POST /api/sales/{saleId}/returns` and optional `Idempotency-Key`. Request fields: `items` (`saleItemId` and `quantity`), optional `reason`, `refundMethod` (`CASH`, `UPI`, `CARD`, `ORIGINAL`), and `restocked` (default `true`). The return permanently retains the sale's originating store and responses include `storeId`, `storeName`, and `storeCode`.
- Creating or replaying a return while another store is selected returns `403` before any quantity or refund is reserved.
- A cashier's return is created as `PENDING` and moves no stock or money until an owner or store admin approves it. A return created by an owner or store admin is approved immediately in the same request.
- Quantities are reserved and validated against pending and approved returns, so a line cannot be over-returned and another cashier cannot reserve the same units.
- The refund is the post-discount, tax-inclusive value of the returned units with a proportional tax split, clamped to what remains so the last return of a line refunds the exact remaining amount.
- `restocked=false` is for damaged goods: the customer is still refunded, stock is not increased, a `DAMAGE` inventory log is written for the originating store, and reporting treats the cost as unrecovered. Restocked returns add stock to the originating store's inventory.
- `POST /api/returns/{id}/approve` restocks (or writes off damaged units) in the originating store and assigns a credit note number `CN-<FY>-<serial>` (installation-wide series consecutive per financial year and shared across all stores, e.g. `CN-26-27-0001`). `POST /api/returns/{id}/reject` releases the reservation; its optional body can carry `{ "reason": "..." }`.
- Approval and rejection require the selected store to match the return's originating store; a mismatch returns `403` and leaves the return pending with no stock or status change.
- Business owners, store admins, and cashiers can list returns for a sale in its originating store. Owners and store admins can search the paginated queue/history (`GET /api/returns?status=&query=&page=&size=`), view one return, approve, or reject; these reads and reports are scoped to the selected store, and viewing another store's return returns `403`. Returns cannot be approved or rejected twice.

## Voiding

- Business owners and store admins void a sale with `POST /api/sales/{id}/void`. Voiding must be requested in the sale's originating store; selecting another store returns `403` and moves no stock in either store. Voiding locks the sale, restores the originating store's stock, writes store-specific inventory logs, and marks the sale voided while keeping it in history.
- Voiding is refused when the sale has a `PENDING` or `APPROVED` return, because an approved return may already have restocked units. Voiding twice is also rejected.

## Reports and exports

- `GET /api/sales?from=&to=&page=&size=` (business owner or store admin) returns the selected store's sales newest first for an ISO-8601 window interpreted in `Asia/Kolkata`. Each line includes store fields, snapshot cost, purchase GST rate, and ITC eligibility so the frontend can compute GST-aware gross profit and margin:
  - Revenue is the GST-exclusive taxable value, net of refunded taxable value.
  - Cost basis is ITC-aware: GST-exclusive purchase cost when ITC is eligible, otherwise the full GST-inclusive cost, rounded to paise using `GstCalculator.costBasis`.
- `GET /api/returns/report?from=&to=` (business owner or store admin) aggregates the selected store's returns by method, reason, product, cashier, and day, with refund totals, taxable/tax splits, returned and damaged units, return rate, and damaged cost. Only `APPROVED` returns contribute refund money and units; pending and rejected returns contribute counts. Sold units come only from the selected store's non-voided sales in the same window. Return rate is `null` when nothing was sold in the window.
- `GET /api/returns/export?from=&to=&status=` (business owner or store admin) returns the full, unpaginated selected-store return list for CSV export.

## Store settings and GST registration

- Any active store role can read store settings (`GET /api/settings/store`) for receipts; only business owners and store admins can update them (`PUT /api/settings/store`).
- Fields: `shopName` (required), optional `address` and `phone`, `stateCode`, and `gstin`.
- `stateCode` must be two digits or empty. When both are supplied, the state code must match the first two characters of the GSTIN. A GSTIN must match the standard 15-character format and is normalized to uppercase.
- An empty GSTIN means the store is unregistered: the response exposes `gstRegistered` as `false`, and documents are labelled "Invoice" instead of "Tax Invoice".

## Stores and memberships

- Business owners manage stores through `/api/stores` and assign `STORE_ADMIN`, `CASHIER`, or `STOCKER` roles through `/api/stores/{storeId}/memberships`. Store admins can manage only cashier and stocker assignments on their assigned active store. `BUSINESS_OWNER` is tied to business ownership and cannot be granted through the membership API.
- Deactivated stores deny operational requests and store-admin membership management. Owners can still view, update, and reactivate them; deactivation preserves store data and history.

## Consistency guarantees

| Concern | Mechanism |
|---|---|
| Double checkout or double return request | `Idempotency-Key`, request hash including resolved store ID, and database unique constraints |
| Cross-store sale/return access | Selected store must match originating store; mismatch returns `403` before stock or reservation changes |
| Concurrent stock changes | Pessimistic row locks on products in sorted ID order, then the selected store's inventory row |
| Duplicate invoice or credit-note serial | Locked singleton counter row held until commit |
| Over-returning or approving twice | Reserved quantities, cached return counters, row locks, and status checks |
| Void racing a return | Sale row lock and pending/approved return guard |
| Historical accuracy | Product/tax snapshots on sale lines and audit rows for returns |
| Schema consistency | Flyway migrations and Hibernate `ddl-auto=validate` |

## API conventions and testing

- Errors return a single JSON `error` message with status `400` (validation or rejected business rule), `401` (invalid login credentials), `403` (missing/invalid token, wrong role, or unauthorized/inactive store), `404` (missing resource), or `409` (unique/constraint conflict).
- Paginated endpoints use `page` (0-based) and `size` (1-100). Dates use ISO-8601 local date-time in `Asia/Kolkata`; money is decimal rupees with two fraction digits.
- See [API Reference](API.md) for every endpoint and payload, [Data Model](DATA-MODEL.md) for tables and invariants, and [Operations](OPERATIONS.md) for builds and deployment.
- Run the suite with `./mvnw test` (Windows: `.\mvnw.cmd test`). Tests use H2 in PostgreSQL mode and need no external database; see [Setup](SETUP.md) for details and [Contributing](../CONTRIBUTING.md) for workflow rules.
- If something is missing, unclear, or not working as described here, read the [issue guidelines](ISSUES.md) and open an issue with the matching template.
