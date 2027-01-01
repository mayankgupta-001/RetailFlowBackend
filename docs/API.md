# API Reference

Base URL: `http://localhost:8080` (or your deployment URL). All request and response bodies are JSON unless noted.

## Conventions

- **Authentication** — send `Authorization: Bearer <token>` on every request except the public endpoints listed below.
- **Store context** - product, inventory, sales, returns, discount, and settings endpoints are store-scoped. Select a store with an optional `X-Store-Id` header, a `storeId` query parameter, or a `storeId` path variable. If more than one is supplied they must agree. Every supplied ID must identify an active store the signed-in account is authorized to use; cross-store, cross-business, inactive, or malformed IDs return `403`. When no ID is supplied, the lowest-ID active authorized store is selected deterministically. Product definitions form a shared business-level catalogue, while stock quantities, low-stock checks, stock adjustments, inventory logs, and checkout deductions always use the selected store.
- **Store-owned sales and returns** - every sale and sale return is permanently associated with its originating store. Checkout, voiding, return creation, approval, rejection, and direct document reads must use that same store; a selected-store mismatch returns `403` without reserving quantities or moving stock. List, lookup, report, and export queries return only rows belonging to the selected store. Responses include `storeId`, `storeName`, and `storeCode`.
- **Roles** — `ADMIN` and `CASHIER` remain legacy account roles in the login response for compatibility. Authorization uses the signed-in account's live store memberships and roles (`BUSINESS_OWNER`, `STORE_ADMIN`, `CASHIER`, `STOCKER`). See [Store-level authorization](#store-level-authorization).
- **Errors** — failures return a JSON object with a single `error` message:

  ```json
  { "error": "Insufficient stock for product 12" }
  ```

  | Status | Meaning |
  |---|---|
  | `400` | Validation failure, malformed JSON, or a rejected business rule |
  | `401` | Invalid username or password on login |
  | `403` | Missing/invalid/expired token, insufficient role, unauthorized store, inactive store, or authenticated but not allowed |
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
| `GET` | `/api/auth/me` | Signed-in | Live account context and effective store memberships. |
| `POST` | `/api/auth/register` | Business owner | Create a user (`201`, empty body). |

### Login

```http
POST /api/auth/login
Content-Type: application/json

{ "username": "admin", "password": "secret" }
```

```json
{ "token": "eyJhbGci...", "username": "admin", "role": "ADMIN" }
```

The token identifies the account; its legacy `role` claim does not grant
store-level permissions. Roles and memberships are resolved from the
database on every request.

### Session context

```http
GET /api/auth/me
Authorization: Bearer <token>
```

```json
{
  "userId": 2,
  "username": "priya",
  "role": "CASHIER",
  "businessOwner": false,
  "stores": [
    {
      "storeId": 4,
      "storeName": "Main Store",
      "storeCode": "MAIN",
      "businessId": 1,
      "role": "STORE_ADMIN",
      "active": true
    }
  ]
}
```

`stores` lists the caller's effective store memberships sorted by store ID,
including inactive stores with `active: false`. Business ownership grants an
implicit `BUSINESS_OWNER` entry for every store in that business. Because the
list is live, revoked memberships, role changes, and store deactivations are
reflected immediately for an already-issued token.

### Register

```json
{ "username": "cashier1", "password": "min-6-chars", "role": "CASHIER" }
```

Registration is business-owner only. The new account can then be assigned to
a store through the membership APIs.

## Store-level authorization

- **Effective role** — the caller's role on the selected active store. A store
  membership supplies `STORE_ADMIN`, `CASHIER`, `STOCKER`, or a legacy
  `BUSINESS_OWNER`; owning a business also grants `BUSINESS_OWNER` on every
  store in that business even without a membership row.
- **Strict live checks** — real JWT requests always resolve the authenticated
  account and memberships from the database. Token role claims and a supplied
  store ID are never trusted on their own. Changes to memberships or store
  status take effect on the next request without requiring a new token.
- **Cross-store protection** — supplying another store's ID through the
  header, query, or path cannot widen access. Conflicting IDs, unauthorized
  stores, and inactive stores return `403`.
- **Deactivated stores** — operational endpoints and store-admin membership
  management are denied while a store is inactive. Business owners can still
  view, update, and reactivate their stores, and retain business-level
  account management.
- **Revoked memberships** — an account with no membership and no owned
  business cannot use store-scoped endpoints, even if its legacy account role
  is `ADMIN`.

| Capability | BUSINESS_OWNER | STORE_ADMIN | CASHIER | STOCKER |
|---|---|---|---|---|
| Read products, discounts, and store settings | Yes | Yes | Yes | Yes |
| Create/update/archive/restore/delete products; list archived products | Yes | Yes | No | Yes |
| Adjust inventory and read inventory logs | Yes | Yes | No | Yes |
| Checkout, invoice lookup/detail/reprint | Yes | Yes | Yes | No |
| Sales report and void sale | Yes | Yes | No | No |
| Create returns and list returns for a sale | Yes | Yes | Yes | No |
| Return queue, detail, report, export, approve, reject | Yes | Yes | No | No |
| Create/update/status/delete discounts | Yes | Yes | No | No |
| Update store settings | Yes | Yes | No | No |
| User management and registration | Yes | No | No | No |
| Store management (`/api/stores`) | Owned business only | No | No | No |
| Membership management | On owned stores | Assigned store, only `CASHIER` and `STOCKER` | No | No |

## Users

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/users` | Business owner | List accounts, admins first. Never returns password hashes. |
| `PUT` | `/api/users/{id}` | Business owner | Update an account's username, role, and optionally password. Returns the updated account without password hashes. |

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
| `POST` | `/api/products` | Business owner, store admin, stocker | Create a product (`201`). |
| `GET` | `/api/products?query=&category=&lowStock=&page=&size=` | Any active store role | Paginated active products for the caller's business, sorted by name. Stock and optional `lowStock` filtering use the selected store. Archived products are excluded. |
| `GET` | `/api/products/low-stock?query=&category=&page=&size=` | Any active store role | Paginated active products at or below their minimum stock in the selected store. |
| `GET` | `/api/products/archived?query=&category=&page=&size=` | Business owner, store admin, stocker | Paginated archived products, sorted by name. |
| `GET` | `/api/products/{id}` | Any active store role | Get one product (archived products remain readable). |
| `GET` | `/api/products/barcode/{barcode}` | Any active store role | Find an active product by barcode; archived products return `404`. |
| `GET` | `/api/products/{id}/barcode-image` | Any active store role | PNG barcode image for a product in the caller's business. Requires the bearer token (fetch as a blob for `<img>` use). |
| `PUT` | `/api/products/{id}` | Business owner, store admin, stocker | Update a product. |
| `POST` | `/api/products/{id}/archive` | Business owner, store admin, stocker | Archive a product (`200`, returns the updated product). Idempotent. |
| `POST` | `/api/products/{id}/restore` | Business owner, store admin, stocker | Restore an archived product to the active catalogue (`200`, returns the updated product). Idempotent. |
| `DELETE` | `/api/products/{id}` | Business owner, store admin, stocker | Permanently delete a product with no sales history (`204`); a product referenced by sales history is archived instead (`204`). |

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

Product responses also include `archived` (`false` for the active catalogue), `archivedAt` (`null` until archived), `stock` for the selected store, and `storeId` for that selected store. A product is shared across every store in its business, but its `stock` is independent per store. Creating a product with `stock` sets only the selected store's opening stock; other stores see the shared product with stock `0` until adjusted or restocked there.

`GET /api/products` returns a `PageResponse`. `query` matches product name, barcode, or category (case-insensitive), and `category` narrows to one category (`Uncategorized` selects products with no category). `lowStock=true` filters the same listing to products whose stock in the selected store is less than or equal to their shared `minStock` threshold; a missing stock row is treated as `0`. `GET /api/products/low-stock` is a convenience endpoint for the same check and accepts the same `query`, `category`, and pagination parameters. `GET /api/products/archived` accepts the query/category filters and is limited to business owners, store admins, and stockers.

Deleting a product with no sales history removes it permanently (along with its per-store inventory rows and any stock-adjustment logs for that product). Deleting a product referenced by `sale_items` archives it instead, preserving its row for historical invoices, returns, reports, and inventory history; archived products cannot be looked up by barcode for checkout or included in new sales. Use `POST /api/products/{id}/restore` to return it to the active catalogue.

## Inventory

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/inventory/adjust` | Business owner, store admin, stocker | Apply a stock adjustment to the selected store (`204`). |
| `GET` | `/api/inventory/logs/product/{productId}?page=&size=` | Business owner, store admin, stocker | Paginated stock history for one product in the selected store, newest first. |

```json
{
  "productId": 12,
  "type": "STOCK_IN",
  "quantity": 40,
  "reason": "Supplier delivery"
}
```

`type` is `STOCK_IN`, `STOCK_OUT`, `ADJUSTMENT`, or `DAMAGE`. Quantity must be positive. Adjustments affect only the selected store's stock for that product; the shared product definition is unchanged and other stores' stock is untouched. An adjustment creates the selected store's inventory row when it does not exist yet (starting from stock `0`). Stock-in from purchase receipts must post through this selected-store inventory path so received quantities land in the receiving store only.

Each log entry includes `storeId`, the store whose stock moved. `GET /api/inventory/logs/product/{productId}` returns only logs for that product and the selected store. A product outside the caller's business returns `404`.

## Discounts

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `GET` | `/api/discounts?page=&size=` | Any active store role | Paginated discounts, newest first. |
| `GET` | `/api/discounts/{id}` | Any active store role | Get one discount. |
| `POST` | `/api/discounts` | Business owner, store admin | Create a scheduled discount (`201`). |
| `PUT` | `/api/discounts/{id}` | Business owner, store admin | Replace a discount. |
| `PATCH` | `/api/discounts/{id}/status` | Business owner, store admin | Enable/disable with `{ "active": false }`. |
| `DELETE` | `/api/discounts/{id}` | Business owner, store admin | Delete a discount (`204`). |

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
| `POST` | `/api/sales/checkout` | Business owner, store admin, cashier | Create a sale, deduct stock, and issue an invoice. |
| `GET` | `/api/sales/lookup?query=` | Business owner, store admin, cashier | Find up to 20 invoices by partial invoice number. |
| `GET` | `/api/sales/{id}` | Business owner, store admin, cashier | Get a sale by ID. |
| `GET` | `/api/sales/invoice/{invoiceNumber}` | Business owner, store admin, cashier | Get a sale by invoice number (for reprints). |
| `GET` | `/api/sales?from=&to=&page=&size=` | Business owner, store admin | Paginated sales report, newest first. |
| `POST` | `/api/sales/{id}/void` | Business owner, store admin | Void a sale and restore its stock. |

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
- Every payment entry is persisted independently in `sale_payments` with its method, amount, creation timestamp, and sale association. Stock validation and deduction use the selected store's inventory only; a product with insufficient stock in that store is rejected with `400`, even if another store has stock available.
- The sale is permanently associated with the selected store (`sales.store_id`). `SaleResponse` includes `storeId`, `storeName`, and `storeCode` for that originating store.
- Checkout idempotency hashes the resolved store ID together with the canonical request. Replaying an `Idempotency-Key` from another store returns `403` and never returns or mutates the original store's sale.
- Invoice numbers `INV-<FY>-<serial>` (e.g. `INV-26-27-0001`) are an installation-wide series consecutive per Indian financial year (April 1 to March 31). The series is shared across all stores in the installation rather than restarting per store; a locked singleton counter prevents concurrent checkouts from sharing a serial.

The response is a `SaleResponse` with `id`, `invoiceNumber`, `storeId`, `storeName`, `storeCode`, totals, GST split, `paymentMethod`, `payments`, `soldBy`, `createdAt`, `voided`, return counters, and line items. `payments` contains each stored payment's `id`, `method`, `amount`, and `createdAt` in creation order. `paymentMethod` is the legacy summary: it holds the method for single-method sales and is `null` when a sale is split across multiple methods. Supplier cost fields (`costPrice`, `purchaseTaxRate`, `itcEligible`) are intentionally omitted here and included only in the owner/store-admin sales report.

### Sales report

```http
GET /api/sales?from=2026-12-01T00:00:00&to=2026-12-31T23:59:59&page=0&size=50
Authorization: Bearer <admin-token>
```

Returns a `PageResponse` of sales for the selected store. Lookup results are store-scoped too. Fetching a sale by ID or invoice number from another store returns `403`. Each line includes `storeId`, `storeName`, and `storeCode`, plus `costPrice`, `purchaseTaxRate`, and `itcEligible` so the frontend can compute GST-aware gross profit and margin, and includes the full `payments` breakdown:

- Revenue is the GST-exclusive taxable value (`taxableAmount` net of refunded taxable value).
- Cost basis is ITC-aware: when `itcEligible` is true, cost is the GST-exclusive portion of the line's GST-inclusive cost at `purchaseTaxRate`; otherwise the full GST-inclusive cost is used.
- The split is applied to the line's total inclusive cost, not per unit, and rounded to paise using `GstCalculator.costBasis`.

### Voiding

Voiding must be requested while the sale's originating store is selected. Voiding a sale from another selected store returns `403` and moves no stock in either store. Voiding restores stock to the sale's originating store and writes its inventory logs there. It is refused while the sale has a `PENDING` or `APPROVED` return, because an approved return may already have restocked units.

## Returns and refunds

| Method | Endpoint | Access | Description |
|---|---|---|---|
| `POST` | `/api/sales/{saleId}/returns` | Business owner, store admin, cashier | Create a return in the sale's store. Cashier → `PENDING`; owner/store admin → auto-approved. |
| `GET` | `/api/sales/{saleId}/returns` | Business owner, store admin, cashier | List returns for one invoice in the sale's store. |
| `GET` | `/api/returns?status=&query=&page=&size=` | Business owner, store admin | Selected-store approval queue/history, newest first. |
| `GET` | `/api/returns/report?from=&to=` | Business owner, store admin | Aggregated returns report for the selected store. |
| `GET` | `/api/returns/export?from=&to=&status=` | Business owner, store admin | Full return list for CSV export (not paginated), selected store only. |
| `GET` | `/api/returns/{id}` | Business owner, store admin | Return / credit-note detail; other store's return returns `403`. |
| `POST` | `/api/returns/{id}/approve` | Business owner, store admin | Move stock and money into the originating store and issue a credit note. |
| `POST` | `/api/returns/{id}/reject` | Business owner, store admin | Reject and release the reservation in the originating store. |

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
- A return permanently retains the originating store of its sale (`sale_returns.store_id`). Creating or replaying a return while another store is selected returns `403` before any quantity or refund is reserved.
- Quantities are validated against approved and pending returns, so a line cannot be over-returned.
- The refund is the post-discount, tax-inclusive value of the returned units, with the last return of a line refunding the exact remaining amount.
- `ReturnResponse` includes `storeId`, `storeName`, and `storeCode` for the originating store.

### Approve or reject

```http
POST /api/returns/57/approve
```

Approval restocks by default into the return's originating sale store, writes off damaged units there, and assigns a credit note number in the form `CN-<FY>-<serial>` (e.g. `CN-26-27-0001`). Both approval and rejection require the selected store to match that originating store; a mismatch returns `403` and leaves the return pending with no stock or money movement. Credit-note numbering is one installation-wide series consecutive per financial year, shared across all stores rather than per-store. The inventory log identifies the originating store.

Reading, listing, reporting, and exporting returns are store-scoped. `GET /api/returns/{id}` for a return owned by another store returns `403`; `GET /api/returns`, `GET /api/returns/report`, and `GET /api/returns/export` include only rows for the selected store.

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
| `GET` | `/api/settings/store` | Any active store role | Shop name, address, phone, state code, GSTIN. |
| `PUT` | `/api/settings/store` | Business owner, store admin | Update shop details. |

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

## Purchasing (issue #42, not yet implemented)

There are no purchase-order or purchase-receipt endpoints in this release. Issue #62 intentionally does not duplicate the purchasing module from issue #42. When #42 is implemented, purchase orders and receipts must carry a required originating/receiving store association and receipt posting must write `STOCK_IN` to the receiving store's `store_inventory` through the selected-store inventory path. Until then, stock received outside the system is entered with `POST /api/inventory/adjust` for the selected store.

## Enumerations

| Enum | Values |
|---|---|
| `Role` | `ADMIN`, `CASHIER` (legacy account roles) |
| `StoreRole` | `BUSINESS_OWNER`, `STORE_ADMIN`, `CASHIER`, `STOCKER` |
| `PaymentMethod` | `CASH`, `UPI`, `CARD` |
| `RefundMethod` | `CASH`, `UPI`, `CARD`, `ORIGINAL` |
| `DiscountType` | `FIXED`, `PERCENTAGE` |
| `InventoryTransactionType` | `STOCK_IN`, `STOCK_OUT`, `ADJUSTMENT`, `DAMAGE` |
| `SaleReturnStatus` | `PENDING`, `APPROVED`, `REJECTED` |

There is no OpenAPI/Swagger dependency; this document is the endpoint reference.
