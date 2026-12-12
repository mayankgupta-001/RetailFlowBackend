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

## Products

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/products` | Admin | Create a product (`201`). |
| `GET` | `/api/products` | Signed-in | List all products (not paginated). |
| `GET` | `/api/products/{id}` | Signed-in | Get one product. |
| `GET` | `/api/products/barcode/{barcode}` | Signed-in | Find a product by barcode. |
| `GET` | `/api/products/{id}/barcode-image` | Public | PNG barcode image (usable in `<img>` without a token). |
| `PUT` | `/api/products/{id}` | Admin | Update a product. |
| `DELETE` | `/api/products/{id}` | Admin | Delete a product (`204`). |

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
  "hsnCode": "6205"
}
```

`barcode` is generated when omitted. `sellingPrice` must be greater than zero; `costPrice`, when supplied, must be greater than zero. `taxRate` is 0–100 and `hsnCode` is at most 8 characters.

## Inventory

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/inventory/adjust` | Admin | Apply a stock adjustment (`204`). |
| `GET` | `/api/inventory/logs/product/{productId}` | Signed-in | Stock history for one product, newest first. |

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
| `GET` | `/api/discounts` | Signed-in | List discounts. |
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
  "paymentMethod": "CASH"
}
```

- `discountType` is `FIXED` or `PERCENTAGE`; the default is `FIXED`.
- A manual `discount` must be non-negative, at most `MAX_DISCOUNT_AMOUNT`, and cannot be combined with `discountId`.
- To apply a scheduled discount, send `"discount": 0, "discountId": 3`. The backend resolves and validates the value; the client cannot dictate it.
- `paymentMethod` is `CASH`, `UPI`, or `CARD`.

The response is a `SaleResponse` with `id`, `invoiceNumber`, totals, GST split, payment method, `soldBy`, `createdAt`, `voided`, return counters, and line items. Supplier `costPrice` is intentionally omitted here and included only in the admin sales report.

### Sales report

```http
GET /api/sales?from=2026-12-01T00:00:00&to=2026-12-31T23:59:59&page=0&size=50
Authorization: Bearer <admin-token>
```

Returns a `PageResponse` of sales. `costPrice` is included per line so the frontend can compute gross profit and margin.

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
- `damagedCost` is `costPrice × quantity` for approved, non-restocked units. `damagedCostedUnits` counts only lines that carried a cost snapshot.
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

## Demo

These endpoints exist only when the deployment runs with `DEMO_MODE=true`. When it is off, `GET /api/demo/status` returns `enabled: false` and the two owner endpoints return `404`.

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/demo/status` | Public | Whether the demo is on, the demo credentials, whether writes are allowed, the reset interval, and whether the caller can manage it. |
| `PATCH` | `/api/demo/writes` | Owner | Pause or resume editing for every non-owner account. |
| `POST` | `/api/demo/reset` | Owner | Rebuild the seeded workspace immediately. |

`canManage` is `true` only for the account named by `ADMIN_USERNAME`; the backend derives it from the bearer token, so the frontend never has to know the owner's name.

```json
// GET /api/demo/status
{
  "enabled": true,
  "username": "demo",
  "password": "demo1234",
  "writesEnabled": true,
  "resetIntervalHours": 6,
  "canManage": false
}
```

```json
// PATCH /api/demo/writes
{ "enabled": false }
```

While `writesEnabled` is `false`, a `HandlerInterceptor` rejects every mutating request (`POST`, `PUT`, `PATCH`, `DELETE`) from a non-owner account with `403` and a JSON body. The owner can still write and resume editing. `POST /api/demo/reset` returns the row counts it built:

```json
{
  "message": "Demo workspace reset",
  "products": 23,
  "sales": 812,
  "returns": 71,
  "discounts": 4,
  "durationMs": 4187,
  "resetAt": "2026-12-12T18:00:04.512"
}
```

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
