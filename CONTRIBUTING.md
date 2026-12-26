# Contributing to RetailFlow Backend

Thanks for taking the time to contribute. This project follows a small, conventional workflow: discuss larger changes first, keep pull requests focused, and leave the test suite green.

## Before you start

- Search existing issues and pull requests before opening a new one, and read the [issue guidelines](docs/ISSUES.md) for what to include in bug reports, improvements, and ideas.
- For significant behavior or API changes, open an issue first so the approach can be agreed on.
- Small fixes, documentation updates, and clearly scoped bug fixes can go straight to a pull request.
- Security problems must not be reported publicly — see [SECURITY.md](SECURITY.md).
- Feature and architecture details are in [docs/FEATURES.md](docs/FEATURES.md) and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Development setup

See [docs/SETUP.md](docs/SETUP.md) for prerequisites, environment variables, PostgreSQL, and running the app.

In short:

```bash
cp .env.example .env      # fill in the values
docker compose up -d postgres
./mvnw spring-boot:run
```

## Branches and commits

Use a short, descriptive branch name:

| Prefix | Use |
|---|---|
| `feat/` | New behavior |
| `fix/` | Bug fixes |
| `perf/` | Performance work |
| `refactor/` | Internal restructuring with no behavior change |
| `docs/` | Documentation only |
| `chore/` | Tooling, dependencies, housekeeping |

Example: `feat/returns-report`.

Write commits in the imperative mood, optionally with a scope:

```text
feat(returns): number credit notes per financial year
fix(checkout): reject a scheduled discount combined with a manual one
docs: split README into focused guides
test(reports): cover damaged-return cost aggregation
```

Explain **why** in the body when the change is not obvious.

## Code guidelines

- Keep business rules in the service layer; controllers validate and translate HTTP.
- Validate input at the API boundary and enforce important invariants again in the service.
- Keep transaction boundaries explicit. Lock rows in a consistent order (see [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)).
- Snapshot historical data on sale lines instead of joining live product data.
- Never commit secrets, `.env`, build output, or local database files.
- Update the relevant document when behavior, setup, or the schema changes.

## Database changes

Flyway owns the schema. Add a new migration under `src/main/resources/db/migration/`:

```text
V20__short_description.sql
```

Never edit or reorder an applied migration. `ddl-auto=validate` means the entity mapping and the migrated schema must agree. If a migration needs to be undone, write a corrective forward migration.

## Tests

Run the full suite before opening a pull request:

```bash
./mvnw test
```

Windows: `.\mvnw.cmd test`. A focused subset:

```bash
./mvnw "-Dtest=SaleServiceTest,ReturnServiceTest" test
```

- Add or update tests for every bug fix and new behavior.
- Tests use H2 in PostgreSQL mode; they must not depend on a running database.
- Changes to migrations or JPA mappings should also be verified by starting the app against PostgreSQL.

## Pull requests

- Keep the pull request focused on one problem.
- Fill in the pull request template: what changed, why, how it was tested, and any migration or deployment notes.
- Make sure CI is green before requesting review.
- Do not force-push a branch that others are reviewing unless asked to.
- The maintainer makes the final merge decision.

## License

By contributing, you agree that your contribution is distributed under the repository's [MIT License](LICENSE).
