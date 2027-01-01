# Operations

How to build, deploy, back up, and upgrade the backend.

## Build

```bash
./mvnw clean package
```

The runnable artifact is `target/RetailFlow-0.0.1-SNAPSHOT.jar`:

```bash
java -jar target/RetailFlow-0.0.1-SNAPSHOT.jar
```

The build requires JDK 25. Tests are part of `package`; use `-DskipTests` only when the test suite already ran elsewhere (as the Dockerfile does).

## Docker

```bash
docker build -t retailflow-backend .
docker run --env-file .env -p 8080:8080 retailflow-backend
```

Or run the whole stack:

```bash
docker compose up --build -d
docker compose logs -f app
```

`compose.yml` starts the API and PostgreSQL 16, waits for the database health check, and persists data in the `postgres_data` volume. The Dockerfile builds the jar inside the image and exposes port 8080.

## Production configuration

Set these through the platform's secret manager or environment, not a committed file:

| Variable | Required | Notes |
|---|---|---|
| `SPRING_DATASOURCE_URL` | Yes | `jdbc:postgresql://host:5432/retailflow` (add `?sslmode=require` if the provider supports it). |
| `DB_USERNAME` / `DB_PASSWORD` | Yes | Least-privilege application role. |
| `JWT_SECRET` | Yes | Long random value. Rotating it invalidates all existing tokens. |
| `ADMIN_USERNAME` / `ADMIN_PASSWORD` | Yes | Used only when seeding the first admin. |
| `FRONTEND_URL` | Yes in practice | Exact browser origin(s) allowed by CORS. |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | No | Wildcard origins for preview deployments. |
| `PORT` | No | Defaults to `8080`; hosts such as Render/Railway inject it. |
| `MAX_DISCOUNT_AMOUNT` | No | Defaults to `5000.00`. |
| `SPRING_JPA_SHOW_SQL` | No | Set to `false` in production; the checked-in default is `true`. |

## Deployment checklist

- [ ] `JWT_SECRET` is unique to this deployment and not the example value.
- [ ] `ADMIN_PASSWORD` is strong and was set **before** the first start.
- [ ] `FRONTEND_URL` matches the deployed frontend origin exactly (no trailing slash).
- [ ] The database user can create tables, indexes, sequences, and the `pg_trgm` extension.
- [ ] A backup exists before applying new migrations.
- [ ] The service can reach PostgreSQL on the private network; the database is not publicly exposed.
- [ ] TLS terminates in front of the API (the app serves HTTP).
- [ ] Logs are collected; SQL logging is disabled.

## Database lifecycle

Flyway runs at startup and applies every pending migration in `src/main/resources/db/migration`. `spring.flyway.validate-on-migrate=true` means a checksum mismatch stops the application instead of running against a diverged schema. If several instances start together, Flyway's schema-history lock serializes them.

Rules:

- **Never edit an applied migration.** Add `V20__description.sql` and later.
- **Never let Hibernate manage the schema.** `ddl-auto=validate` is intentional.
- **Back up before upgrading.**
- The first migration (`V7`) creates the `pg_trgm` extension. On managed PostgreSQL, either the app role can create extensions or a DBA must pre-create `pg_trgm`.

### Backup and restore

```bash
# Custom-format dump
docker compose exec -T postgres pg_dump -U "$DB_USERNAME" -Fc retailflow > retailflow.dump

# Restore into an empty database
docker compose exec -T postgres pg_restore -U "$DB_USERNAME" -d retailflow --clean --if-exists < retailflow.dump
```

Schedule dumps independently of application backups; the named volume is not a backup.

## Runtime notes

- **Time zone** — every connection sets `Asia/Kolkata`. Report windows and displayed timestamps follow IST.
- **Document numbering** — invoice and credit-note counters are database rows locked with `SELECT ... FOR UPDATE`. Running multiple application instances is safe; numbering is serialized by PostgreSQL. Each series is installation-wide and consecutive per financial year, shared across all stores rather than restarting per store.
- **Store-owned transactions** — sales and sale returns store their originating `store_id` (V25). Voiding, returning, approving, rejecting, and direct reads must use the sale/return's store; a selected-store mismatch returns `403` and moves no stock. Reports, exports, lookup, and return listings are filtered to the selected store.
- **Purchasing (#42)** — purchase orders and receipts are not implemented in this release; #62 does not duplicate that module. Future purchase orders/receipts must carry required store associations and post receipt stock through the receiving store's `STOCK_IN` inventory path.
- **Idempotency** — checkout keys live in `checkout_idempotency`; return keys live on `sale_returns`. Checkout request hashes include the resolved store ID, so replaying a key from another store is rejected with `403`. Keys survive restarts and are enforced by unique constraints.
- **CORS** — exact origins come from `FRONTEND_URL`; trailing slashes and blank entries are normalized. A wrong origin shows up as a browser CORS error, not a server error.
- **Health checks** — there is no actuator endpoint. Use a TCP check on the port, or expect `401` from `GET /api/products` without a token as proof the app is serving. Add `spring-boot-starter-actuator` if a real health endpoint is needed.
- **Public endpoints** - login and `/error`. Everything else, including barcode images, requires a bearer token.

## Upgrades and rollback

1. Back up the database.
2. Deploy the new jar/image; Flyway migrates on startup. V25 backfills historical `sales.store_id` and `sale_returns.store_id` to existing stores before enforcing `NOT NULL`/foreign keys; V23 must already have created the default store.
3. Verify login, checkout, store-scoped sales/returns, and the admin reports.

Flyway Community has no down migrations. If a release must be rolled back:

- Redeploy the previous artifact if the schema is still compatible (additive migrations usually are).
- If the schema change is incompatible, write a corrective forward migration and deploy it. Do not delete rows from `flyway_schema_history` or hand-edit the schema.

## CI

`.github/workflows/ci.yml` runs `./mvnw -B test` on every pull request and on pushes to `main`, using Temurin JDK 25 and the Maven cache. No database service is needed because tests use H2. Keep the workflow green before merging.
