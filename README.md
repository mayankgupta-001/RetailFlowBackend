# RetailFlow Backend

[![CI](https://github.com/mayankgupta-001/RetailFlowBackend/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/mayankgupta-001/RetailFlowBackend/actions/workflows/ci.yml)

Spring Boot REST API for a retail point-of-sale and inventory system: products and stock, GST-compliant checkout and invoices, approval-based returns and refunds, and reporting. It serves the [RetailFlow Frontend](https://github.com/mayankgupta-001/RetailFlowFrontend).

## Features

- **Inventory** — stock adjustments, full transaction history, low-stock thresholds, and automatic stock movement on checkout, voiding, and approved returns.
- **Checkout** — transactional cart checkout with server-side pricing, stock locking, optional idempotency keys, and fixed or percentage discounts.
- **Invoices** — GST-aware totals with per-line tax snapshots and financial-year-consecutive invoice numbers.
- **Returns and refunds** — cashier requests wait for admin approval; approval restocks (or writes off damaged units), refunds the exact line value, and issues a credit note.
- **Reporting** — admin sales history, gross-profit inputs, and a returns report covering refunds by method, reason, product, cashier, and day.
- **Accounts and security** — stateless JWT authentication with `ADMIN` and `CASHIER` roles, plus admin-only management endpoints.
- **Store settings and barcodes** — editable shop identity/GSTIN, ZXing barcode generation, and barcode lookup.
- **Opt-in demo workspace** — set `DEMO_MODE=true` to provision a shared demo login and give the owner account manual reset and write-pause controls. No sample business data is seeded, and nothing resets on startup or on a schedule.

See [docs/FEATURES.md](docs/FEATURES.md) for the feature guide by workflow, roles, access, and API behavior.

## Tech stack

| Area | Choice |
|---|---|
| Language / runtime | Java 25 |
| Framework | Spring Boot 4.1 (Web MVC, Data JPA, Security) |
| Database | PostgreSQL 16 (H2 in PostgreSQL mode for tests) |
| Migrations | Flyway |
| Auth | Stateless JWT, `ADMIN` / `CASHIER` roles |
| Build | Maven wrapper (`mvnw`) |
| Other | Bean Validation, Lombok, ZXing, Docker Compose |

## Quick start

Requirements: Java 25 and Docker (for PostgreSQL).

```bash
git clone https://github.com/mayankgupta-001/RetailFlowBackend.git
cd RetailFlowBackend
cp .env.example .env          # then edit the values
docker compose up -d postgres
./mvnw spring-boot:run
```

Windows (PowerShell):

```powershell
Copy-Item .env.example .env
docker compose up -d postgres
.\mvnw.cmd spring-boot:run
```

The API listens on `http://localhost:8080` by default. On first start Flyway creates the schema, and an `ADMIN` account is seeded from `ADMIN_USERNAME` / `ADMIN_PASSWORD` if that username does not already exist. Set strong values before the first production start. Demo mode is off by default; when `DEMO_MODE=true`, startup also ensures the demo login account from `DEMO_USERNAME` / `DEMO_PASSWORD` exists, without creating any business data.

## Documentation

| Guide | What it covers |
|---|---|
| [Setup](docs/SETUP.md) | Prerequisites, environment variables, database, running, tests, troubleshooting |
| [Features](docs/FEATURES.md) | Feature guide by workflow, roles, access, and API behavior |
| [API reference](docs/API.md) | Authentication, conventions, every endpoint, request/response examples |
| [Architecture](docs/ARCHITECTURE.md) | Packages, request flow, transactions, locking, numbering, returns, reporting |
| [Data model](docs/DATA-MODEL.md) | Tables, relationships, invariants, Flyway migration history |
| [Operations](docs/OPERATIONS.md) | Builds, Docker, deployment checklist, backups, upgrades |
| [Issue guidelines](docs/ISSUES.md) | How to report a bug, suggest an improvement, or share an idea |
| [Contributing](CONTRIBUTING.md) | Branch and commit conventions, tests, pull requests |
| [Security policy](SECURITY.md) | How to report a vulnerability |
| [Code of Conduct](CODE_OF_CONDUCT.md) | Community expectations |
| [License](LICENSE) | MIT license terms |

Issue forms and the pull request template live in `.github/`.

## Project layout

```text
src/main/java/com/creator/RetailFlow/
├── auth/        accounts, JWT filter, admin seeding
├── config/      security and CORS configuration
├── product/     products, barcodes, barcode images
├── inventory/   stock adjustments and history
├── discount/    scheduled discounts
├── sale/        checkout, invoices, returns, reporting
├── settings/    store identity and GST details
├── demo/        opt-in demo account, owner write switch, manual reset
└── exception/   shared API error handling
```

## Tests

```bash
./mvnw test
```

The suite runs on H2 in PostgreSQL compatibility mode and needs no external database. GitHub Actions runs the same suite on every pull request.

## Issues and ideas

Anyone can open an issue - whether you hit a bug, want to improve an existing workflow, or have an idea for something new. Read the [issue guidelines](docs/ISSUES.md) first, then open an issue with the [bug report](https://github.com/mayankgupta-001/RetailFlowBackend/issues/new?template=bug_report.yml) or [feature request](https://github.com/mayankgupta-001/RetailFlowBackend/issues/new?template=feature_request.yml) template.

If you are not sure whether a problem belongs to the backend or frontend, open it here and describe what you saw. For security vulnerabilities, do not open a public issue - follow [SECURITY.md](SECURITY.md).

## License

MIT — see [LICENSE](LICENSE).
