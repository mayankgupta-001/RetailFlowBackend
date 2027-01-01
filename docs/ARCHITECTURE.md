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
├── business/     businesses, stores, memberships, store management APIs
├── product/      products, barcode lookup, barcode images (ZXing)
├── inventory/    stock adjustments, transaction history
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
Validate stock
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

- **Locking** — products are locked with `SELECT ... FOR UPDATE` and processed in ascending product-ID order. Two concurrent checkouts touching the same products therefore acquire locks in the same order and cannot deadlock.
- **Discount resolution** — a manual discount is capped by `MAX_DISCOUNT_AMOUNT`; a percentage cannot exceed 100%; the result cannot exceed the subtotal. A `discountId` is resolved server-side against the active schedule, so the client cannot choose the amount. Manual discount and scheduled discount are mutually exclusive.
- **Idempotency** — the optional `Idempotency-Key` is checked before any lock or stock change. The first success stores the key, sale ID, and a SHA-256 hash of the canonical request. A replay with the same hash returns the original sale; a replay with a different payload is rejected with `400`. A database unique constraint arbitrates concurrent duplicates, and the losing request returns the winner's sale.
- **Snapshotting** — sale lines copy product name, barcode, price, cost price, purchase GST rate, ITC eligibility, selling tax rate, and HSN at checkout time. Later product edits never rewrite an issued invoice.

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
- **Lock order** — create locks the sale; approve/reject lock the return and then the sale; restocking locks products in sorted ID order. The order is consistent, which prevents deadlocks.
- **Cached counters** — `sales.returned_total` / `pending_return_total` / `refunded_*` and the equivalent `sale_items` columns let invoice reads and reports stay net of refunds without joining the return tables. The `sale_returns` rows remain the audit source of truth.
- **Owner/store-admin returns** are approved immediately in the same request because that role can approve returns; cashier-created returns wait in `PENDING`.

## Voiding

Voiding locks the sale, refuses the operation when a `PENDING` or `APPROVED` return exists, restores stock through the inventory service, and marks the sale voided. Voiding twice is rejected. The guard exists because an approved return may already have restocked units; voiding would add them a second time.

## Reporting

The returns report is computed from audit rows, not cached counters:

- Returns are selected by `sale_returns.created_at` inside the requested window.
- Only `APPROVED` rows contribute refund money and units; `PENDING` and `REJECTED` contribute counts.
- Sold units come from `sale_items` joined to non-voided sales in the same window.
- Per-product return rate is `returnedUnits ÷ soldUnits`; it is `null` when nothing was sold.
- Damaged cost uses the same ITC-aware cost basis: `GstCalculator.costBasis(costPrice, quantity, purchaseTaxRate, itcEligible)` for approved rows with `restocked = false`; `damagedCostedUnits` tracks lines that actually had a cost snapshot.
- Refunds are grouped by method, reason (case-insensitive), product, cashier, and day.

The owner/store-admin sales report exposes per-line cost, purchase GST rate, and ITC eligibility so the frontend computes gross profit and margin. The returns report exposes ITC-aware damaged cost so the frontend can subtract unrecovered stock from that margin.

## Security model

- Stateless JWT authentication; no sessions, no CSRF token (CSRF is disabled because there is no cookie-based auth).
- `JwtAuthenticationFilter` authenticates every request that carries a valid bearer token. It loads the account and its effective store memberships from the database on every request and builds a `StoreUserPrincipal`; token claims identify the account and legacy role only. Revoked memberships, role changes, and store deactivation therefore take effect on the next request without waiting for token expiry.
- `StoreIdentityService` resolves effective access: explicit `store_memberships` rows plus implicit `BUSINESS_OWNER` access to every store in a business owned through `businesses.owner_user_id`. Results include inactive stores with an `active` flag so authorization can distinguish "not a member" from "store deactivated".
- `StoreAuthorizationService` is the central policy bean used by `@PreAuthorize("@storeAuthorization...")`. It validates the active store context and enforces the role matrix documented in [API.md](API.md#store-level-authorization): products and inventory allow owners, store admins, and stockers to mutate; checkout/return creation allows owners, store admins, and cashiers; reports, voids, discounts, settings updates, and return approval are limited to owners and store admins; user management and account registration are business-owner only.
- Store context is selected from the optional `X-Store-Id` header, a `storeId` query parameter, or a `storeId` path variable. Supplied IDs must agree and must identify an active store the account is authorized to use. Cross-store, cross-business, inactive, conflicting, or malformed IDs are rejected with `403`. With no supplied ID, the lowest-ID active authorized store is selected deterministically.
- Coarse HTTP rules live in `SecurityConfig`; fine-grained role and store checks use `@PreAuthorize`. Public paths are `POST /api/auth/login`, `GET /api/products/*/barcode-image` (used by `<img>` tags), and `/error`. Requests without a valid token are not authenticated and are rejected; credential failures on login return `401`.
- `GET /api/auth/me` returns the live account context and effective store memberships, including inactive stores with `active: false`. It is the client-facing source for building a store selector.
- Passwords are BCrypt hashes. The first admin is seeded once from `ADMIN_USERNAME` / `ADMIN_PASSWORD`; an existing account is never overwritten. If the migrated default business/store exist, the seeded admin is linked as their owner/member.
- Store memberships and roles (`BUSINESS_OWNER`, `STORE_ADMIN`, `CASHIER`, `STOCKER`) are managed through `/api/stores/{storeId}/memberships`. Business owners manage admin/cashier/stocker assignments on their stores; store admins manage only cashier/stocker assignments on their assigned active store. `BUSINESS_OWNER` cannot be granted or removed through the membership API. Deactivated stores deny operational access and store-admin membership management; owners can still view, update, and reactivate their stores, and retain business-level account management.
- `/api/stores` resolves the signed-in username to the business it owns and scopes every store read and write to that business. Signed-in users without an owned business get `403`; stores owned by another business return `404`. Store codes are normalized to uppercase and checked for uniqueness within the business (`409` on conflict). Creating a store also creates a `BUSINESS_OWNER` membership for the owner.
- Legacy `@WithMockUser` controller tests without database memberships use a narrow fallback that maps legacy authorities; real JWT requests are always strict because the filter supplies a `StoreUserPrincipal`.
- CORS allows exact origins from `FRONTEND_URL`, plus optional wildcard patterns for preview deployments. Trailing slashes and blank entries are normalized away.

## Concurrency and consistency

| Concern | Mechanism |
|---|---|
| Double checkout / double return | `Idempotency-Key` + unique constraint + request hash |
| Concurrent stock changes | `PESSIMISTIC_WRITE` row locks, sorted product IDs |
| Duplicate invoice or credit-note serial | Singleton counter row locked until commit |
| Return reserved twice / approved twice | Row lock on return, status checks, reservation counters |
| Void racing a return | Sale row lock, return-status guard |
| Historical accuracy | Snapshot columns on sale lines; audit rows for returns |
| Schema drift | Flyway migrations; Hibernate `ddl-auto=validate` |

## Testing strategy

Unit and slice tests run on H2 in PostgreSQL mode with `ddl-auto=create-drop`. They cover checkout validation, GST math, invoice/credit-note numbering, discount rules, returns approval/refund logic, report aggregation, repository locking queries, multi-store foundation repositories, store management and membership APIs, and controller security. Real-JWT integration tests exercise cross-store and cross-business isolation, role permissions, conflicting store IDs, live role changes and membership revocation, and store deactivation/reactivation. The V23 multi-store migration is also executed on H2 against a simulated legacy schema; the full Flyway chain is validated against real PostgreSQL.

## Notable trade-offs

- A single counter row serializes document numbering. That is intentional: correctness and consecutive serials matter more than numbering throughput.
- Audit rows plus cached counters duplicate some data. The duplication is deliberate so invoice reads stay cheap while reports can always rebuild from the audit trail.
- Reports are SQL-aggregated per request rather than materialized. At shop scale this is simpler and always current; a materialized view can be added later if ranges grow.
