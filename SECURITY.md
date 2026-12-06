# Security Policy

## Supported versions

Security fixes are applied to the latest `main` branch. Older branches and forks are not maintained.

## Reporting a vulnerability

**Do not open a public issue for a security problem.**

Use GitHub's private vulnerability reporting:

<https://github.com/mayankgupta-001/RetailFlowBackend/security/advisories/new>

If that form is unavailable, contact the maintainer privately through GitHub ([@mayankgupta-001](https://github.com/mayankgupta-001)) with enough detail to reproduce the issue.

Please include:

- The affected endpoint, commit, or version.
- Steps to reproduce, or a proof-of-concept request.
- The impact you believe the issue has.
- Any suggested fix.
- Relevant logs with tokens, passwords, and customer data removed.

## Scope

Examples of in-scope reports:

- Authentication or authorization bypass, including role escalation between `CASHIER` and `ADMIN`.
- Access to another user's data, or to admin-only endpoints.
- Stock overselling, double checkout, duplicate refunds, or credit-note manipulation caused by a backend flaw.
- SQL injection, unsafe deserialization, or secret exposure.
- Incorrect GST/refund calculations that can be abused for financial gain.

General hardening suggestions (missing rate limiting, security headers, dependency updates) are welcome as normal issues unless they enable a concrete attack.

## What to expect

Reports are handled on a best-effort basis by the maintainer. Please keep the details private until a fix is released. If you would like credit, say so in the report; otherwise the disclosure stays anonymous.

## Secrets

Never include real JWTs, passwords, database URLs, or customer information in a report. If a credential was exposed, rotate it immediately: `JWT_SECRET` invalidates all sessions when changed, and database credentials and the seeded admin password should be replaced.
