# Setup

This guide gets the backend running locally against PostgreSQL.

## Prerequisites

| Requirement | Notes |
|---|---|
| Java 25 | The Maven build targets Java 25 (`<java.version>25</java.version>`). |
| Docker and Docker Compose | Only needed for the provided PostgreSQL container. A local PostgreSQL 16 also works. |
| Maven | Optional. The repository includes `mvnw` / `mvnw.cmd`. |

## 1. Clone and configure

```bash
git clone https://github.com/mayankgupta-001/RetailFlowBackend.git
cd RetailFlowBackend
cp .env.example .env
```

Edit `.env` and set at least `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_USERNAME`, and `ADMIN_PASSWORD`.

The application loads `.env` from the working directory at startup (via `Dotenv`), so run it from the repository root. Docker Compose also reads the same file through `env_file`.

### Environment variables

| Variable | Default | Purpose |
|---|---|---|
| `PORT` | `8080` | HTTP port (`server.port`). |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/retailflow` | JDBC URL. Compose overrides it to point at the `postgres` service. |
| `DB_USERNAME` | — (required) | Database user. |
| `DB_PASSWORD` | — (required) | Database password. |
| `JWT_SECRET` | — (required) | Signing key for JWTs. Use a long random value. Tokens expire after 24 hours. |
| `ADMIN_USERNAME` | — (required) | Username seeded as the first `ADMIN` if it does not exist. |
| `ADMIN_PASSWORD` | — (required) | Password for that seeded admin. Only used on first creation. |
| `FRONTEND_URL` | `http://localhost:5173` | Exact browser origin allowed by CORS. Comma-separate several. No trailing slash. |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | empty | Optional wildcard origins, e.g. `https://retailflow-frontend-*.vercel.app`. |
| `MAX_DISCOUNT_AMOUNT` | `5000.00` | Cap for a manual checkout discount, in rupees. |
| `DEMO_MODE` | `false` | Opt-in demo workspace. When `true`, provisioning only the demo login, public status, and owner-only manual reset/write controls are enabled. No sample data is seeded and nothing resets automatically. |
| `DEMO_USERNAME` | `demo` | Demo login username. Must differ from `ADMIN_USERNAME`. |
| `DEMO_PASSWORD` | `demo1234` | Demo login password. Re-applied at startup and after a manual reset when demo mode is on. |

> **Secrets:** `.env` is git-ignored. Never commit real credentials. In production, inject the same values through the platform's secret store.

## 2. Start PostgreSQL

Using the provided Compose file, start only the database:

```bash
docker compose up -d postgres
```

This creates the `retailflow` database and a named volume (`postgres_data`). The first time the container starts, PostgreSQL initialises the user/password from `.env`; changing those values later requires recreating the volume (which deletes data).

To run the API in Docker as well:

```bash
docker compose up --build
```

### Using a native PostgreSQL instead

Create a database named `retailflow` and point `SPRING_DATASOURCE_URL` at it. The user needs permission to create tables, indexes, and sequences, because Flyway owns the schema.

## 3. Run the application

```bash
./mvnw spring-boot:run
```

Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

On startup the service:

1. Connects to PostgreSQL and sets the session time zone to `Asia/Kolkata`.
2. Runs every pending Flyway migration from `src/main/resources/db/migration`.
3. Validates the Hibernate mapping against the migrated schema (`ddl-auto=validate`).
4. Seeds an `ADMIN` account from `ADMIN_USERNAME` / `ADMIN_PASSWORD` if that username is absent.
5. When `DEMO_MODE=true`, ensures the demo account from `DEMO_USERNAME` / `DEMO_PASSWORD` exists as an `ADMIN`. Startup never seeds business data and never resets the workspace; the owner clears it manually through `POST /api/demo/reset`.

The API is then available at `http://localhost:8080`. There is no actuator/health endpoint; hitting `/api/products` without a token should return `401`, which confirms the server is up.

### First login

```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"<ADMIN_PASSWORD>"}'
```

Use the returned token as `Authorization: Bearer <token>` on later requests.

`ADMIN_PASSWORD` only applies when the account is first created. There is no password-change endpoint, so set a strong password **before** the first production start; afterwards, rotate it directly in the database or by removing/recreating the account.

## 4. Run tests

```bash
./mvnw test
```

Windows:

```powershell
.\mvnw.cmd test
```

Tests use H2 in PostgreSQL mode with `ddl-auto=create-drop`, so they need no database and do not exercise the Flyway migrations. Run the application against PostgreSQL at least once to validate migrations and schema mapping.

Run a subset:

```bash
./mvnw "-Dtest=SaleServiceTest,ReturnServiceTest" test
```

PowerShell requires the quotes around `-Dtest`. Surefire writes results to `target/surefire-reports/`:

```powershell
Select-String -Path "target\surefire-reports\*.txt" -Pattern "Tests run:"
```

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `Could not resolve placeholder 'JWT_SECRET'` | `.env` is missing or you started the app outside the repository root. Create it from `.env.example`. |
| `Flyway validate failed` | An already-applied migration was edited. Restore it and add a new `V20__...sql` instead. |
| `Port 8080 was already in use` | Stop the other process or set `PORT=8081`. |
| `401` on every request except login | Missing or expired `Authorization: Bearer ...` header. Log in again. |
| Browser reports a CORS error | `FRONTEND_URL` must match the browser origin exactly, including scheme and port, without a trailing slash. |
| `403` with an empty body on an unexpected path | Only `/api/auth/login`, `/api/demo/status`, `/api/products/*/barcode-image`, and `/error` are public. |
| `403` from a demo account while browsing works | The owner paused demo writes. The owner account can resume editing through `PATCH /api/demo/writes`. |
| Login fails after changing `ADMIN_PASSWORD` | The account already exists; the seeder does not update passwords. |
| `password authentication failed` with Compose | `DB_USERNAME` / `DB_PASSWORD` changed after the volume was created. Recreate the volume (destroys data) or update the role in PostgreSQL. |
