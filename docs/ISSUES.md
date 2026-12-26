# Issue Guidelines

Anyone is welcome to open an issue - whether you found a bug, want to improve an existing workflow, or have an idea for something new. You do not need to know the codebase or have a fix ready. Clear issues help maintainers reproduce problems and decide what to work on next.

## Where to open an issue

- **Backend bug or API problem** (wrong response or status code, authorization/role failure, pricing, GST/refund calculation, stock movement, database migration, reporting data) - open an issue in this repository using the **Bug report** template.
- **Improvement, idea, or new backend feature** - open an issue in this repository using the **Feature request** template. Improvements to existing workflows and rough ideas are welcome, not just large features.
- **Frontend-only problem** (UI, browser rendering, printed layout, client-side routing, CSV formatting in the browser) - open an issue in the [RetailFlow Frontend](https://github.com/mayankgupta-001/RetailFlowFrontend/issues) repository.
- **Documentation is unclear, outdated, or missing** - open an issue in this repository or, if you can, a pull request following [CONTRIBUTING.md](../CONTRIBUTING.md).
- **Security vulnerability** - do **not** open a public issue. Report it privately as described in [SECURITY.md](../SECURITY.md).
- **Not sure which repository it belongs to?** Open the issue here and mention what you observed; the maintainer can redirect it.

## Before you open an issue

1. Search existing issues and pull requests (open and closed) to avoid duplicates. If an existing issue matches, add your details as a comment instead of opening a new one.
2. Check the guides in `docs/`: [Setup](SETUP.md), [Features](FEATURES.md), [API Reference](API.md), [Architecture](ARCHITECTURE.md), [Data Model](DATA-MODEL.md), and [Operations](OPERATIONS.md).
3. Confirm the problem still happens on the latest `main` branch or the deployed API, and note the commit SHA or branch when you can.
4. Pick the matching template. Blank issues are disabled so each report includes the details maintainers need.
5. If the problem is a startup or migration failure, include the Flyway version and startup error from the logs rather than attaching a database dump.

## Reporting a bug

At a minimum, include a clear title plus what happened and what you expected. Add the details below when you have them; the supporting details are optional:

- **Title**: a short summary, for example `Checkout rejects a valid scheduled discount` or `Approved damaged return subtracts stock`.
- **What happened** and **what you expected to happen**.
- **Steps to reproduce** (optional): the exact sequence of requests or actions, or a minimal example. Include:
  - HTTP method and endpoint/path, e.g. `POST /api/sales/checkout`.
  - Role used (`ADMIN` or `CASHIER`) and whether the request carried an `Idempotency-Key`.
  - Relevant request body or query parameters, with secrets and personal data replaced.
  - The observed HTTP status and JSON error response, plus whether it reproduces consistently.
  - For data problems, the smallest useful state (for example the product pricing/GST fields, sale or return status, or query window) needed to trigger it.
- **Environment** (optional): commit SHA/version, Java version, database and version (for example PostgreSQL 16 via Docker Compose, or the H2 test setup), operating system, and deployment target if known.
- **Frequency** (optional): always, intermittently, only after a restart/upgrade, or only under concurrent requests. Mention if you suspect a timing or concurrency issue.
- **Evidence** (optional): relevant logs, stack traces, or failing test output. For tests, include the command run (for example `./mvnw test` on Windows `.\mvnw.cmd test`) and which test failed.
- **Scope** (optional): note which endpoints, roles, or workflows are affected or any related issues. One bug per issue is preferred when practical.

### Database and migration problems

Include the failing Flyway migration version, the startup log line, and whether the database was migrated from an older release. Never edit or skip an already-applied migration to work around the problem, and do not paste production database dumps or connection strings into an issue.

### Keep secrets and personal data out

Before submitting, remove:

- JWTs, `Authorization` headers, passwords, and `.env` values.
- `JWT_SECRET`, database usernames/passwords, and database connection URLs.
- Customer names, phone numbers, order details, GSTINs, or other personal data.
- Production data dumps and screenshots or logs that show any of the above.

Use placeholders such as `<token>` and `<password>`. If you accidentally expose a credential, rotate it immediately: changing `JWT_SECRET` invalidates all existing sessions, and database credentials and the seeded admin password should also be replaced.

## Suggesting an improvement or idea

Ideas do not need a full specification. A useful suggestion usually covers:

- **The problem or friction**: what is hard, missing, confusing, or slow today, and who is affected (cashiers, admins, customers, frontend users, or integrators).
- **Your proposed change**: how the backend should behave, including relevant endpoints, request/response fields, roles, validation, or workflow changes if you have them in mind.
- **Alternatives considered**: workarounds or other approaches you thought about.
- **Dependencies**: whether it would need API changes for the frontend, a new Flyway migration, a breaking change, GST/accounting adjustments, or concurrency/idempotency handling. Mention that in the issue so it can be coordinated with the frontend repository.
- **Contribution**: whether you would like to implement it yourself.

Maintainers may refine, split, postpone, or decline ideas depending on scope and priorities. Opening an issue first avoids spending time on a large pull request that conflicts with the project direction.

## After you open an issue

- Respond to clarifying questions and share extra details when you can.
- You are welcome to open a pull request for any issue; read [CONTRIBUTING.md](../CONTRIBUTING.md) first.
- Issues are handled on a best-effort basis. There is no guaranteed response or fix time, so repeated bumps are not necessary.
- Maintainers may label, reassign, close as duplicate, or ask for a smaller reproduction.

## Quick checklist

- [ ] I searched existing issues and pull requests.
- [ ] I picked the bug report or feature request template.
- [ ] I included any helpful details I had, such as steps to reproduce, endpoint, environment, frequency, scope, or evidence.
- [ ] I noted any API, migration, or frontend changes the idea needs.
- [ ] I removed tokens, passwords, database credentials, and personal data.
- [ ] I checked whether this belongs to the backend, frontend, or security policy.
