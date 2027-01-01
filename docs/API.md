# API Reference

Base URL: `http://localhost:8080` (or your deployment URL). All request and response bodies are JSON unless noted.

## Conventions

- **Authentication** — send `Authorization: Bearer <token>` on every request except the public endpoints listed below.
- **Roles** — `ADMIN` and `CASHIER`. Most reads are open to any signed-in user; management, reporting, voiding, and return approval are `ADMIN`-only.
- **Errors** — failures return a JSON object with a single `error` message:

  ```json
  { "error": "Insufficient stock for product 12" }
  ```

  | Status | Meaning |
  |---|---|
  | `400` | Validation failure, malformed JSON, or a rejected business rule |
  | `401` | Missing, invalid, or expired token |
  | `403` | Signed in but not allowed to perform the action |
  | `404` | Referenced resource does not exist |
  | `409` | Unique/constraint conflict |

- **Pagination** — endpoints that paginate return:

  ```json
  { "content": [], "page": 0, "size": 20, "totalElements": 0, "totalPages": 0 }
  ```

  `page` starts at 0; `size` must be between 1 and 100.

- **Dates and times** — query parameters use ISO-8601 local date-time, e.g. `2026-12-01T00:00:00`. Database sessions run in `Asia/Kolkata`, and report windows are interpreted in that zone.
- **Idempotency** — `POST /api/sales/checkout` and `POST /api/sales/{saleId}/returns` accept an optional `Idempotency-Key` header (1–64 characters). Replaying the same key with the same payload returns the original resource; reusing it with a different payload is rejected with `400`.
- **Money** — amounts are decimal rupees with two fraction digits.

## Authentication

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/auth/login` | Public | Exchange credentials for a JWT. |
| `POST` | `/api/auth/register` | Admin | Create a user (`201`, empty body). |

### Login

```http
POST /api/auth/login
Content-Type: application/json

{ "username": "admin", "password": "secret" }
```

```json
{ "token": "eyJhbGci...", "username": "admin", "role": "ADMIN" }
```

### Register

```json
{ "username": "cashier1", "password": "min-6-chars", "role": "CASHIER" }
```

## Users

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/users` | Admin | List accounts, admins first. Never returns password hashes. |
| `PUT` | `/api/users/{id}` | Admin | Update an account's username, role, and optionally password. Returns the updated account without password hashes. |

### Update a user

```json
{
  "username": "priya",
  "role": "CASHIER",
  "password": "new-secret"
}
```

`username` and `role` are required. `password` is optional: omit it, send `null`, or send a blank string to keep the existing password hash. A non-blank password must be at least 6 characters and is encoded with BCrypt.

The response is a `UserResponse` (`id`, `username`, `role`) and never includes the password or password hash. Duplicate usernames, invalid roles, and short passwords return `400`; an unknown user ID returns `404`. The last remaining `ADMIN` cannot be demoted to `CASHIER` (`400`), so account management cannot be locked out.

## Stores

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/stores` | Business owner | Create a store (`201`). |
| `GET` | `/api/stores` | Business owner | List stores in the caller's business, including deactivated stores, sorted by name. |
| `GET` | `/api/stores/{id}` | Business owner | Get one store in the caller's business. |
| `PUT` | `/api/stores/{id}` | Business owner | Update a store's name, code, address, and phone. |
| `PATCH` | `/api/stores/{id}/status` | Business owner | Activate/deactivate with `{ "active": false }`. |

```json
{
  "name": "Main Store",
  "code": "MAIN",
  "address": "12 Main Street, Kolkata",
  "phone": "9876543210"
}
```

`name` (at most 255 characters) and `code` (at most 50 characters) are required. Inputs are trimmed, store codes are uppercased, and codes must be unique within the owner's business; another business can reuse the same code. `phone`, when present, must be 5-20 characters containing digits, spaces, `+`, `-`, or parentheses. Duplicate codes return `409` and validation failures return `400`.

Responses include `id`, `name`, `code`, `address`, `phone`, `active`, `createdAt`, and `updatedAt`. Store management is restricted to the owner of the business that owns the store: signed-in users without an owned business receive `403`, and stores belonging to another business return `404` so their existence is not disclosed. Deactivating a store only sets `active=false`; the store and its history are preserved and it can be reactivated. If an account owns more than one business, this API currently scopes to the first business by ID until business context selection is introduced by later multi-store work.

### Store memberships

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/stores/{storeId}/memberships` | Business owner or store admin | List memberships for one store, sorted by username. |
| `POST` | `/api/stores/{storeId}/memberships` | Business owner or store admin | Assign a user to the store with a role (`201`). |
| `PUT` | `/api/stores/{storeId}/memberships/{membershipId}` | Business owner or store admin | Change an existing membership's role. |
| `DELETE` | `/api/stores/{storeId}/memberships/{membershipId}` | Business owner or store admin | Remove a membership (`204`). |

```json
{
  "username": "priya",
  "role": "STORE_ADMIN"
}
```

`username` and `role` are required. Roles are `BUSINESS_OWNER`, `STORE_ADMIN`, `CASHIER`, and `STOCKER`, and one user can hold different roles at different stores. Creating a store through `POST /api/stores` automatically creates a `BUSINESS_OWNER` membership for its owner. A business owner may manage `STORE_ADMIN`, `CASHIER`, and `STOCKER` memberships on their stores. A store admin may manage only `CASHIER` and `STOCKER` memberships on the store they administer. The `BUSINESS_OWNER` role is tied to business ownership: grant, change, and removal attempts return `403`, and store admins cannot grant `STORE_ADMIN` or modify/remove admin or owner rows. Removing a membership only deletes the assignment; the user account and its legacy account-level role remain unchanged.

Membership responses include `id`, `storeId`, `userId`, `username`, `role`, `createdAt`, and `updatedAt`. Duplicate assignments return `409`, an unknown user or store returns `404`, and anonymous or non-member callers are rejected (`403` for cashiers/stockers of the store, `404` for stores outside the caller's scope).

## Products

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/products` | Admin | Create a product (`201`). |
| `GET` | `/api/products?query=&category=&page=&size=` | Signed-in | Paginated active products, sorted by name. Archived products are excluded. |
| `GET` | `/api/products/archived?query=&category=&page=&size=` | Admin | Paginated archived products, sorted by name. |
| `GET` | `/api/products/{id}` | Signed-in | Get one product (archived products remain readable). |
| `GET` | `/api/products/barcode/{barcode}` | Signed-in | Find an active product by barcode; archived products return `404`. |
| `GET` | `/api/products/{id}/barcode-image` | Public | PNG barcode image (usable in `<img>` without a token). |
| `PUT` | `/api/products/{id}` | Admin | Update a product. |
| `POST` | `/api/products/{id}/archive` | Admin | Archive a product (`200`, returns the updated product). Idempotent. |
| `POST` | `/api/products/{id}/restore` | Admin | Restore an archived product to the active catalogue (`200`, returns the updated product). Idempotent. |
| `DELETE` | `/api/products/{id}` | Admin | Permanently delete a product with no sales history (`204`); a product referenced by sales history is archived instead (`204`). |

```json
{
  "name": "Cotton Shirt",
  "barcode": "8901234567890",
  "sellingPrice": 899.00,
  "costPrice": 540.00,
  "stock": 25,
  "minStock": 5,
  "category": "Apparel",
  "taxRate": 5.00,
  "purchaseTaxRate": 12.00,
  "itcEligible": true,
  "hsnCode": "6205"
}
```

`barcode` is generated when omitted. `sellingPrice` and `costPrice` are GST-inclusive; `costPrice`, when supplied, must be greater than zero. `taxRate` is the selling-side GST rate baked into `sellingPrice`; `purchaseTaxRate` is the independent purchase-side GST rate baked into `costPrice`. Both rates are 0–100, default to 0, and `itcEligible` defaults to false. On update (`PUT`), omitting `taxRate`, `purchaseTaxRate`, or `itcEligible` keeps the stored value. `hsnCode` is at most 8 characters.

Product responses also include `archived` (`false` for the active catalogue) and `archivedAt` (`null` until archived).

`GET /api/products` returns a `PageResponse`. `query` matches product name, barcode, or category (case-insensitive), and `category` narrows to one category (`Uncategorized` selects products with no category). `GET /api/products/archived` accepts the same filters and is admin-only.

Deleting a product with no sales history removes it permanently (along with any stock-adjustment logs for that product). Deleting a product referenced by `sale_items` archives it instead, preserving its row for historical invoices, returns, reports, and inventory history; archived products cannot be looked up by barcode for checkout or included in new sales. Use `POST /api/products/{id}/restore` to return it to the active catalogue.

## Inventory

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/inventory/adjust` | Admin | Apply a stock adjustment (`204`). |
| `GET` | `/api/inventory/logs/product/{productId}?page=&size=` | Signed-in | Paginated stock history for one product, newest first. |

```json
{
  "productId": 12,
  "type": "STOCK_IN",
  "quantity": 40,
  "reason": "Supplier delivery"
}
```

`type` is `STOCK_IN`, `STOCK_OUT`, `ADJUSTMENT`, or `DAMAGE`. Quantity must be positive.

## Discounts

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/discounts?page=&size=` | Signed-in | Paginated discounts, newest first. |
| `GET` | `/api/discounts/{id}` | Signed-in | Get one discount. |
| `POST` | `/api/discounts` | Admin | Create a scheduled discount (`201`). |
| `PUT` | `/api/discounts/{id}` | Admin | Replace a discount. |
| `PATCH` | `/api/discounts/{id}/status` | Admin | Enable/disable with `{ "active": false }`. |
| `DELETE` | `/api/discounts/{id}` | Admin | Delete a discount (`204`). |

```json
{
  "name": "Weekend sale",
  "type": "PERCENTAGE",
  "value": 10.00,
  "startAt": "2026-12-05T00:00:00",
  "endAt": "2026-12-08T23:59:59",
  "active": true
}
```

`type` is `FIXED` or `PERCENTAGE`. A discount applies at checkout only while `active` is true and the current time is inside the schedule.

## Sales and checkout

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/sales/checkout` | Signed-in | Create a sale, deduct stock, and issue an invoice. |
| `GET` | `/api/sales/lookup?query=` | Signed-in | Find up to 20 invoices by partial invoice number. |
| `GET` | `/api/sales/{id}` | Signed-in | Get a sale by ID. |
| `GET` | `/api/sales/invoice/{invoiceNumber}` | Signed-in | Get a sale by invoice number (for reprints). |
| `GET` | `/api/sales?from=&to=&page=&size=` | Admin | Paginated sales report, newest first. |
| `POST` | `/api/sales/{id}/void` | Admin | Void a sale and restore its stock. |

### Checkout

```http
POST /api/sales/checkout
Authorization: Bearer <token>
Content-Type: application/json
Idempotency-Key: 3f6c1d2e-8b4a-4c1f-9d7e-2a5b6c7d8e9f

{
  "items": [
    { "productId": 1, "quantity": 2 },
    { "productId": 5, "quantity": 1 }
  ],
  "discount": 25.00,
  "discountType": "FIXED",
  "payments": [
    { "method": "CASH", "amount": 500.00 },
    { "method": "UPI", "amount": 300.00 },
    { "method": "CARD", "amount": 200.00 }
  ]
}
```

- `discountType` is `FIXED` or `PERCENTAGE`; the default is `FIXED`.
- A manual `discount` must be non-negative, at most `MAX_DISCOUNT_AMOUNT`, and cannot be combined with `discountId`.
- To apply a scheduled discount, send `"discount": 0, "discountId": 3`. The backend resolves and validates the value; the client cannot dictate it.
- `payments` accepts one or more entries, each with `method` (`CASH`, `UPI`, or `CARD`) and `amount`. Every amount must be greater than `0` with at most two decimal places, and the sum must equal the final sale total after discount and GST. Missing, empty, invalid, underpaid, or overpaid payment lists return `400`.
- Legacy single-payment checkout is still supported: send `"paymentMethod": "CASH"` (or `UPI`/`CARD`) instead of `payments`. If both are supplied, `payments` is authoritative. Each legacy request records one payment equal to the final total; zero-total sales record no payment row.
- Every payment entry is persisted independently in `sale_payments` with its method, amount, creation timestamp, and sale association.

The response is a `SaleResponse` with `id`, `invoiceNumber`, totals, GST split, `paymentMethod`, `payments`, `soldBy`, `createdAt`, `voided`, return counters, and line items. `payments` contains each stored payment's `id`, `method`, `amount`, and `createdAt` in creation order. `paymentMethod` is the legacy summary: it holds the method for single-method sales and is `null` when a sale is split across multiple methods. Supplier cost fields (`costPrice`, `purchaseTaxRate`, `itcEligible`) are intentionally omitted here and included only in the admin sales report.

### Sales report

```http
GET /api/sales?from=2026-12-01T00:00:00&to=2026-12-31T23:59:59&page=0&size=50
Authorization: Bearer <admin-token>
```

Returns a `PageResponse` of sales. Each line includes `costPrice`, `purchaseTaxRate`, and `itcEligible` so the frontend can compute GST-aware gross profit and margin, and includes the full `payments` breakdown:

- Revenue is the GST-exclusive taxable value (`taxableAmount` net of refunded taxable value).
- Cost basis is ITC-aware: when `itcEligible` is true, cost is the GST-exclusive portion of the line's GST-inclusive cost at `purchaseTaxRate`; otherwise the full GST-inclusive cost is used.
- The split is applied to the line's total inclusive cost, not per unit, and rounded to paise using `GstCalculator.costBasis`.

### Voiding

Voiding is refused while the sale has a `PENDING` or `APPROVED` return, because an approved return may already have restocked units.

## Returns and refunds

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/sales/{saleId}/returns` | Signed-in | Create a return. Cashier → `PENDING`; admin → auto-approved. |
| `GET` | `/api/sales/{saleId}/returns` | Signed-in | List returns for one invoice. |
| `GET` | `/api/returns?status=&query=&page=&size=` | Admin | Approval queue/history, newest first. |
| `GET` | `/api/returns/report?from=&to=` | Admin | Aggregated returns report. |
| `GET` | `/api/returns/export?from=&to=&status=` | Admin | Full return list for CSV export (not paginated). |
| `GET` | `/api/returns/{id}` | Admin | Return / credit-note detail. |
| `POST` | `/api/returns/{id}/approve` | Admin | Move stock and money, issue a credit note. |
| `POST` | `/api/returns/{id}/reject` | Admin | Reject and release the reservation. |

### Create a return

```http
POST /api/sales/41/returns
Authorization: Bearer <token>
Content-Type: application/json

{
  "items": [
    { "saleItemId": 212, "quantity": 1 }
  ],
  "reason": "Wrong size",
  "refundMethod": "CASH",
  "restocked": true
}
```

- `refundMethod` is `CASH`, `UPI`, `CARD`, or `ORIGINAL`.
- `restocked` defaults to `true`. Set it to `false` for damaged goods: the customer is refunded but the units never return to stock.
- Quantities are validated against approved and pending returns, so a line cannot be over-returned.
- The refund is the post-discount, tax-inclusive value of the returned units, with the last return of a line refunding the exact remaining amount.

### Approve or reject

```http
POST /api/returns/57/approve
```

Approval restocks by default, writes off damaged units, and assigns a credit note number in the form `CN-<FY>-<serial>` (e.g. `CN-26-27-0001`).

```http
POST /api/returns/57/reject
Content-Type: application/json

{ "reason": "Item was not purchased here" }
```

The reject body is optional.

### Returns report

```http
GET /api/returns/report?from=2026-12-01T00:00:00&to=2026-12-31T23:59:59
Authorization: Bearer <admin-token>
```

Returns:

```json
{
  "from": "2026-12-01T00:00:00",
  "to": "2026-12-31T23:59:59",
  "summary": {
    "totalReturns": 12,
    "approvedReturns": 9,
    "pendingReturns": 2,
    "rejectedReturns": 1,
    "refundedUnits": 14,
    "damagedUnits": 2,
    "damagedCostedUnits": 2,
    "refundTotal": 8420.00,
    "refundedTaxable": 8000.00,
    "refundedTax": 420.00,
    "damagedRefundTotal": 1200.00,
    "damagedCost": 720.00,
    "soldUnits": 420,
    "returnRatePct": 3.33
  },
  "byMethod": [],
  "byReason": [],
  "byProduct": [],
  "byCashier": [],
  "byDay": []
}
```

Notes:

- Returns are filtered by request date (`createdAt`). Only `APPROVED` rows contribute money and units; pending and rejected rows contribute counts.
- `soldUnits` comes from non-voided sale lines in the same window.
- `returnRatePct` is `returnedUnits ÷ soldUnits × 100`, or `null` when nothing was sold.
- `damagedCost` is the ITC-aware cost basis for approved, non-restocked units: `GstCalculator.costBasis(costPrice, quantity, purchaseTaxRate, itcEligible)`. That is the GST-exclusive purchase cost when ITC is eligible, and the full GST-inclusive cost otherwise. `damagedCostedUnits` counts only lines that carried a cost snapshot.
- `byProduct` includes per-product `returnedUnits`, `soldUnits`, `returnRatePct`, `damagedUnits`, `damagedCost`, and `refundAmount`.

## Store settings

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/settings/store` | Signed-in | Shop name, address, phone, state code, GSTIN. |
| `PUT` | `/api/settings/store` | Admin | Update shop details. |

```json
{
  "shopName": "RetailFlow Demo Store",
  "address": "12 Market Road, Mathura",
  "phone": "+91 98765 43210",
  "stateCode": "09",
  "gstin": "09ABCDE1234F1Z5"
}
```

`stateCode` must be two digits or empty. An empty GSTIN makes invoices render as "Invoice" instead of "Tax Invoice"; the response exposes `gstRegistered` so clients do not re-implement the rule.

## Enumerations

| Enum | Values |
|---|---|
| `Role` | `ADMIN`, `CASHIER` |
| `PaymentMethod` | `CASH`, `UPI`, `CARD` |
| `RefundMethod` | `CASH`, `UPI`, `CARD`, `ORIGINAL` |
| `DiscountType` | `FIXED`, `PERCENTAGE` |
| `InventoryTransactionType` | `STOCK_IN`, `STOCK_OUT`, `ADJUSTMENT`, `DAMAGE` |
| `SaleReturnStatus` | `PENDING`, `APPROVED`, `REJECTED` |

There is no OpenAPI/Swagger dependency; this document is the endpoint reference.
