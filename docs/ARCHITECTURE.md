# Architecture

RetailFlow Backend is a layered Spring Boot service. Controllers translate HTTP, services own the business rules and transaction boundaries, repositories own persistence, and PostgreSQL enforces the invariants that must survive concurrency.

## System context

```text
RetailFlow Frontend (React + Vite)
              │
              │  JSON over HTTPS, Bearer JWT
              ▼
RetailFlow Backend (Spring Boot)
  controllers → services → repositories
              │
              ▼
        PostgreSQL 16
     (Flyway-managed schema)
```

The backend has no server-side rendering and no session state; every request is authenticated from its JWT and store permissions are resolved from live database memberships.

## Package layout

```text
com.creator.RetailFlow
├── auth/         accounts, login, JWT filter, store authorization, admin seeding
│   ├── config/   AdminSeeder
│   ├── controller/ AuthController, UserController
│   ├── filter/   JwtAuthenticationFilter
│   └── service/  JwtService
├── config/       SecurityConfig (CORS, filter chain)
├── business/     businesses, stores, memberships, store context and management APIs
├── product/      shared business catalogue, barcode lookup, barcode images (ZXing)
├── inventory/    per-store stock adjustments, store_inventory, transaction history
├── discount/     scheduled discounts
├── sale/         checkout, invoices, returns, reporting
├── settings/     store identity and GST details
├── tax/          GstCalculator (tax-inclusive price split)
└── exception/    API error mapping
```

Each business module follows the same shape: `controller`, `dto`, `entity`, `repository`, `service`.

## Request lifecycle

```text
HTTP request
   ↓
JwtAuthenticationFilter        validates the token, sets the principal
   ↓
Controller                     binds/validates DTOs, checks @PreAuthorize
   ↓
Service                        business rules, @Transactional boundary
   ↓
Repository                     Spring Data JPA
   ↓
PostgreSQL
```

`spring.jpa.open-in-view=false` is deliberate: lazy loading cannot silently happen after the service transaction closes. Services either fetch what they need inside the transaction or repositories declare `@EntityGraph` for response mapping. This keeps N+1 queries visible instead of letting an open session hide them.

## Checkout

Checkout is one transaction. The shape is:

```text
Validate request
   ↓
Check idempotency key (before touching stock)
   ↓
Aggregate quantities per product
   ↓
Lock products in sorted ID order
   ↓
Validate selected-store stock
   ↓
Calculate subtotal
   ↓
Resolve and validate discount
   ↓
Split tax per line (GST)
   ↓
Persist sale + lines, deduct stock, write inventory logs
   ↓
Persist idempotency record
   ↓
Commit
```

Key rules:

- **Locking** — products are locked with `SELECT ... FOR UPDATE` and processed in ascending product-ID order, then the selected store's `store_inventory` row is locked when stock moves. Two concurrent checkouts touching the same products therefore acquire locks in the same order and cannot deadlock.
- **Store-scoped stock and sale ownership** — stock validation reads the selected store's `store_inventory` row (a missing row counts as zero), and stock deduction goes through `InventoryService` for that same selected store. Each new sale records the selected store in `sales.store_id`, so later voids and returns always validate and restock the originating store rather than whichever store is selected at that time. The shared product row carries catalogue details and `min_stock`, never a stock quantity.
- **Discount resolution** — a manual discount is capped by `MAX_DISCOUNT_AMOUNT`; a percentage cannot exceed 100%; the result cannot exceed the subtotal. A `discountId` is resolved server-side against the active schedule, so the client cannot choose the amount. Manual discount and scheduled discount are mutually exclusive.
- **Idempotency** — the optional `Idempotency-Key` is checked before any lock or stock change. The first success stores the key, sale ID, and a SHA-256 hash of the canonical request including the resolved store ID. A replay from the same store with the same hash returns the original sale; a replay from another store is rejected with `403`, and a replay with a different payload is rejected with `400`. A database unique constraint arbitrates concurrent duplicates, and the losing request returns the winner's sale.
- **Snapshotting** — sale lines copy product name, barcode, price, cost price, purchase GST rate, ITC eligibility, selling tax rate, and HSN at checkout time. Later product edits never rewrite an issued invoice.

## Store-scoped catalogue and inventory

Issue #61 separates the business-level product catalogue from per-store stock:

- **Shared catalogue** — `products.business_id` scopes every product to one business. Catalogue reads, searches, barcode lookups, updates, and archive/restore operations only see products in the caller's selected business. One product row is shared by all stores in that business, and its `min_stock` threshold is shared too.
- **Per-store stock** — `store_inventory` has one row per `(store_id, product_id)` with a non-negative stock quantity. A missing row means zero stock. Creating a product records opening stock only for the selected store; other stores see the same product at zero until adjusted or restocked. Product responses include the selected store's `stock` and `storeId`.
- **Authoritative store resolution** — `StoreContextService` asks `StoreAuthorizationService` for the live validated active store selected by header/query/path. It never trusts a client-supplied ID without membership validation. Legacy direct service calls and `@WithMockUser` tests without store memberships fall back to the default workspace/store so single-store workflows remain compatible; any supplied unvalidated store ID is still rejected.
- **Stock mutations and logs** — `InventoryService` locks the product then the selected store's inventory row (creating it from zero if needed), updates only that row, and writes an `inventory_logs` row with `store_id`. Damaged returns log `DAMAGE` against the originating store without changing stock. Checkout, void, and approved return restocks go through this service after the store ownership checks and therefore affect only the originating selected store. Purchase receipts (#42, not yet implemented) must post `STOCK_IN` through the same selected-store adjustment path; #62 does not duplicate the purchasing module.
- **Store-aware low stock and search** — product list/search/category/archive queries are business-scoped. Low-stock queries join the selected store's inventory with a left join and compare `coalesce(stock, 0) <= min_stock`, exposed as `GET /api/products/low-stock` and `GET /api/products?lowStock=true`.
- **Safe migration** — V24 backfills `products.business_id`, copies each legacy `products.stock` value into the default store's `store_inventory` row, attributes existing `inventory_logs` to the default store, then drops `products.stock` and its check constraint. No stock quantity or log row is lost.

## Store-associated sales and returns

Issue #62 adds explicit store ownership to transactions so multi-store reporting and stock movements cannot cross store boundaries:

- **Schema (V25)** — `sales.store_id` and `sale_returns.store_id` are required foreign keys to `stores`, with indexes for per-store history queries (`store_id` and `(store_id, created_at)`). Historical sales are backfilled to the default store (lowest store ID); historical returns inherit their originating sale's migrated store, with the default store as a fallback so no row is discarded.
- **Checkout ownership** — new sales store the resolved `StoreContext` store. `SaleResponse` exposes `storeId`, `storeName`, and `storeCode`, and repository entity graphs fetch `store` because `open-in-view` is disabled.
- **Originating-store validation** — sale reads by ID/invoice number, voiding, and return creation/replay/read/approval/rejection compare the selected store against the sale/return's originating store. A mismatch throws `AccessDeniedException` (`403`) before any reservation, status change, or stock movement. This prevents voiding a Store A sale while Store B is selected from restocking Store B.
- **Return ownership** — every new return records its sale's `store_id` (not the current selection as authority). Approval restocks/writes off units in that originating store; rejection releases only its pending reservation. `ReturnResponse` exposes `storeId`, `storeName`, and `storeCode`.
- **Store-scoped reads** — sales reports and invoice lookup, return listing/search, return export, return report aggregates, and sold-units aggregation all filter by the selected store's ID. Legacy null-store-context service paths remain only for lightweight unit tests and direct legacy wiring; authenticated production requests always carry a validated `StoreContext`.
- **Purchasing (#42)** — purchase orders and receipts are not present in this codebase yet. #62 documents the dependency and does not create duplicate purchasing functionality; when #42 lands, purchase orders/receipts must carry required store associations and receipts must post inventory through the selected-store `STOCK_IN` path.

## Tax handling

Prices are tax-inclusive (MRP). `GstCalculator` splits each line into taxable value and tax at the line's snapshot selling rate, then divides the tax into CGST and SGST. Splits are computed per line and rounded to paise, so the invoice totals always equal the sum of their lines.

Purchase prices are also tax-inclusive, with an independent purchase GST rate snapshot. `GstCalculator.costBasis` converts a line's total GST-inclusive cost into the ITC-aware COGS basis: GST-exclusive purchase cost when input tax credit is eligible, otherwise the full GST-inclusive cost. Profit compares the ex-GST taxable sale value against this ITC-aware cost basis so inclusive and exclusive values are never mixed.

Rows created before GST support have null tax columns on purpose: they render without a tax block instead of a misleading `0.00`. Legacy purchase lines default to 0% purchase GST and no ITC, so their cost basis stays the full recorded cost.

## Document numbering

Both invoice and credit-note numbers are **consecutive per financial year** (April 1 – March 31) and use the form `<TYPE>-<YY>-<YY>-<serial>`, e.g. `INV-26-27-0001` and `CN-26-27-0001`.

```text
InvoiceNumberGenerator / CreditNoteNumberGenerator
   ↓
SELECT ... FOR UPDATE on the single counter row
   ↓
financial year changed? reset last_number to 0
   ↓
increment, format with at least 4 digits, save
```

- `invoice_counter` and `credit_note_counter` are separate singleton tables (`id = 1`, enforced by `CHECK`). The row lock is held until the surrounding transaction commits, so concurrent checkouts/approvals cannot share a serial.
- The invoice and credit-note series are **installation-wide**, shared across all stores in the installation rather than restarting per store. Store ownership is recorded on each sale/return row, not encoded in the serial. This is intentional and covered by cross-store numbering tests.
- Hyphens are used instead of slashes because invoice numbers appear in URL paths and `%2F` is rejected by the servlet container.
- The format stays inside the 16-character limit of Rule 46(b) of the CGST Rules.
- Existing documents are never renumbered; the series is forward-only.

## Returns and refunds

Returns move money and stock only on approval:

```text
Cashier selects invoice lines
        ↓
Create PENDING return (reserve quantity + refund value)
        ↓
Admin reviews
   ↙              ↘
Approve           Reject
  ↓                 ↓
restock/write-off   release reservation
  ↓                 ↓
credit note         no stock or money change
  ↓
money and stock move
```

- **Reservations** — a pending return increments `pending_return_quantity` and pending refund/tax amounts on each sale line. A second cashier cannot reserve the same unit, and a return cannot be approved twice.
- **Exact refunds** — the refund is the line's post-discount net (`taxable_amount + tax_amount`, or the discounted subtotal for pre-GST sales). The tax split is proportional and clamped to what remains, so the final return of a line refunds the exact balance without over-refunding or losing a paisa.
- **Damaged units** — `restocked=false` refunds the customer and records a `DAMAGE` inventory log without changing stock. Reporting treats the unit cost as an unrecovered expense.
- **Originating store** — each return stores its sale's `store_id`. Create, replay, read, approve, and reject all require the selected store to match that originating store; a mismatch is rejected with `403` before reserving quantities or moving stock, so a return can never restock the wrong store.
- **Lock order** — create locks the sale; approve/reject lock the return and then the sale; restocking locks products in sorted ID order. The order is consistent, which prevents deadlocks.
- **Cached counters** — `sales.returned_total` / `pending_return_total` / `refunded_*` and the equivalent `sale_items` columns let invoice reads and reports stay net of refunds without joining the return tables. The `sale_returns` rows remain the audit source of truth.
- **Owner/store-admin returns** are approved immediately in the same request because that role can approve returns; cashier-created returns wait in `PENDING`.
- **Store-scoped listing** — return search, detail, report, and export queries use the selected store's ID. A return from another store is not listed and direct lookup returns `403`.

## Voiding

Voiding locks the sale, verifies that the selected store matches the sale's originating store, refuses the operation when a `PENDING` or `APPROVED` return exists, restores stock through the inventory service, and marks the sale voided. Voiding from a different store returns `403` without moving stock in either store. Voiding twice is rejected. The guard exists because an approved return may already have restocked units; voiding would add them a second time.

## Reporting

The returns report is computed from audit rows, not cached counters:

- Returns are selected by `sale_returns.created_at` inside the requested window and `sale_returns.store_id` for the selected store.
- Only `APPROVED` rows contribute refund money and units; `PENDING` and `REJECTED` contribute counts.
- Sold units come from `sale_items` joined to non-voided sales in the same window for the selected store.
- Per-product return rate is `returnedUnits ÷ soldUnits`; it is `null` when nothing was sold.
- Damaged cost uses the same ITC-aware cost basis: `GstCalculator.costBasis(costPrice, quantity, purchaseTaxRate, itcEligible)` for approved rows with `restocked = false`; `damagedCostedUnits` tracks lines that actually had a cost snapshot.
- Refunds are grouped by method, reason (case-insensitive), product, cashier, and day.

The owner/store-admin sales report exposes per-line cost, purchase GST rate, and ITC eligibility so the frontend computes gross profit and margin. The returns report exposes ITC-aware damaged cost so the frontend can subtract unrecovered stock from that margin.

## Security model

- Stateless JWT authentication; no sessions, no CSRF token (CSRF is disabled because there is no cookie-based auth).
- `JwtAuthenticationFilter` authenticates every request that carries a valid bearer token. It loads the account and its effective store memberships from the database on every request and builds a `StoreUserPrincipal`; token claims identify the account and legacy role only. Revoked memberships, role changes, and store deactivation therefore take effect on the next request without waiting for token expiry.
- `StoreIdentityService` resolves effective access: explicit `store_memberships` rows plus implicit `BUSINESS_OWNER` access to every store in a business owned through `businesses.owner_user_id`. Results include inactive stores with an `active` flag so authorization can distinguish "not a member" from "store deactivated".
- `StoreAuthorizationService` is the central policy bean used by `@PreAuthorize("@storeAuthorization...")`. It validates the active store context and enforces the role matrix documented in [API.md](API.md#store-level-authorization): products and inventory allow owners, store admins, and stockers to mutate; checkout/return creation allows owners, store admins, and cashiers; reports, voids, discounts, settings updates, and return approval are limited to owners and store admins; user management and account registration are business-owner only.
- Store context is selected from the optional `X-Store-Id` header, a `storeId` query parameter, or a `storeId` path variable. Supplied IDs must agree and must identify an active store the account is authorized to use. Cross-store, cross-business, inactive, conflicting, or malformed IDs are rejected with `403`. With no supplied ID, the lowest-ID active authorized store is selected deterministically. Business services resolve the same validated store through `StoreContextService`; product and inventory queries are scoped to its business and stock operations to its store, so products from another business return `404`. Sale/return services additionally validate the selected store against the transaction's originating store and return `403` on mismatch before any stock or state change.
- Coarse HTTP rules live in `SecurityConfig`; fine-grained role and store checks use `@PreAuthorize`. Public paths are `POST /api/auth/login` and `/error`. Requests without a valid token are not authenticated and are rejected; credential failures on login return `401`. Product barcode images are regular authenticated, business-scoped product reads; clients fetch them with the bearer token (for example as a blob URL) instead of a plain unauthenticated `<img>` request.
- `GET /api/auth/me` returns the live account context and effective store memberships, including inactive stores with `active: false`. It is the client-facing source for building a store selector.
- Passwords are BCrypt hashes. The first admin is seeded once from `ADMIN_USERNAME` / `ADMIN_PASSWORD`; an existing account is never overwritten. If the migrated default business/store exist, the seeded admin is linked as their owner/member.
- Store memberships and roles (`BUSINESS_OWNER`, `STORE_ADMIN`, `CASHIER`, `STOCKER`) are managed through `/api/stores/{storeId}/memberships`. Business owners manage admin/cashier/stocker assignments on their stores; store admins manage only cashier/stocker assignments on their assigned active store. `BUSINESS_OWNER` cannot be granted or removed through the membership API. Deactivated stores deny operational access and store-admin membership management; owners can still view, update, and reactivate their stores, and retain business-level account management.
- `/api/stores` resolves the signed-in username to the business it owns and scopes every store read and write to that business. Signed-in users without an owned business get `403`; stores owned by another business return `404`. Store codes are normalized to uppercase and checked for uniqueness within the business (`409` on conflict). Creating a store also creates a `BUSINESS_OWNER` membership for the owner.
- Legacy `@WithMockUser` controller tests without database memberships use a narrow fallback that maps legacy authorities; real JWT requests are always strict because the filter supplies a `StoreUserPrincipal`.
- CORS allows exact origins from `FRONTEND_URL`, plus optional wildcard patterns for preview deployments. Trailing slashes and blank entries are normalized away.

## Concurrency and consistency

| Concern | Mechanism |
|---|---|
| Double checkout / double return | `Idempotency-Key` + unique constraint + request hash including resolved store ID |
| Cross-store sale/return access | Selected store must match originating sale/return store; mismatch is `403` before stock or reservation changes |
| Concurrent stock changes | `PESSIMISTIC_WRITE` row locks, sorted product IDs, then per-store inventory row |
| Duplicate invoice or credit-note serial | Singleton counter row locked until commit |
| Return reserved twice / approved twice | Row lock on return, status checks, reservation counters |
| Void racing a return | Sale row lock, return-status guard |
| Historical accuracy | Snapshot columns on sale lines; audit rows for returns |
| Schema drift | Flyway migrations; Hibernate `ddl-auto=validate` |

## Testing strategy

Unit and slice tests run on H2 in PostgreSQL mode with `ddl-auto=create-drop`. They cover checkout validation, GST math, invoice/credit-note numbering, discount rules, returns approval/refund logic, report aggregation, repository locking queries, multi-store foundation repositories, shared catalogue and per-store inventory isolation, low-stock query behavior, store management and membership APIs, and controller security. Real-JWT integration tests exercise cross-store and cross-business isolation, role permissions, conflicting store IDs, live role changes and membership revocation, store deactivation/reactivation, independent stock/adjustment/log/checkout behavior across two stores, and store-owned sales/returns including originating-store restocks, cross-store `403` mismatches, scoped list/report/export reads, cross-store idempotency rejection, and shared cross-store invoice/credit-note numbering. The V23, V24, and V25 multi-store migrations are also executed on H2 against a simulated legacy schema, including legacy stock, inventory-log, sales, and return migration plus new constraints; the full Flyway chain is validated against real PostgreSQL.

## Notable trade-offs

- A single counter row serializes document numbering. That is intentional: correctness and consecutive serials matter more than numbering throughput.
- Audit rows plus cached counters duplicate some data. The duplication is deliberate so invoice reads stay cheap while reports can always rebuild from the audit trail.
- Reports are SQL-aggregated per request rather than materialized. At shop scale this is simpler and always current; a materialized view can be added later if ranges grow.
