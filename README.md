# ledger-core

`ledger-core` is a Spring Boot REST API for a PostgreSQL-backed double-entry ledger. It supports deposits, withdrawals, same-currency transfers, account statements, admin reversals, and balance reconciliation, with JWT authentication and Redis rate limiting for login and refresh requests.

## Core Design Decisions

- **Double-entry writes:** equal debit/credit postings and stored balance updates commit in one transaction, using Java `long` / PostgreSQL `BIGINT` amounts. Database triggers make journal entries and postings append-only. Reversals add compensating entries; a unique reference prevents duplicate reversals.
- **Ordered locking:** `ORDER BY id ASC FOR UPDATE` locks affected accounts before balances change, preventing opposite-direction transfers from acquiring locks in conflicting orders. Only external clearing accounts may allow negative balances.
- **Idempotency:** ledger writes require a nonblank `Idempotency-Key` (maximum 128 characters). Unique `(user_id, idempotency_key)` records and `INSERT ... ON CONFLICT DO NOTHING` coordinate duplicates. Matching operation/payload hashes replay the saved status and body; changed requests return `409`. Keys, ledger changes, and responses commit together; failures roll back the key.
- **Authentication:** BCrypt passwords, HS256 access JWTs (15 minutes), and opaque refresh tokens (7 days), stored only as SHA-256 hashes. Refresh atomically revokes the old token and issues a new pair. Logout revokes the supplied refresh token; existing access JWTs remain valid until expiry.
- **Rate limiting:** per remote IP, 10 login and 20 refresh requests per 60-second window. A Redis Lua script atomically runs `INCR`, sets `EXPIRE` on the first request, and returns count/TTL. Limits return `429` with `Retry-After`. Redis data-access failures or null/short script results log a warning and fail open, allowing requests without throttling.
- **Reads and errors:** statements use cursor pagination over `(created_at, id)`; reconciliation compares stored balances with posting totals under `REPEATABLE_READ`. Handled validation, domain, security, and rate-limit errors use `ProblemDetail` responses.

## Tech Stack

Dependency versions are managed by the Spring Boot parent unless specified in `pom.xml`.

- Java **21**, Spring Boot **4.2.1**, Spring MVC, Validation, and Actuator.
- Spring Security **7.2.1**, Spring Data JPA **4.2.1**, Hibernate **7.4.18.Final**.
- PostgreSQL **17 Alpine** in Compose/tests, JDBC driver **42.7.15**, Flyway **12.11.0**.
- Redis **7 Alpine** in Compose, Spring Data Redis **4.2.1**.
- Maven wrapper **3.10.2**, JUnit **6.1.3**, Mockito, Testcontainers **2.0.5**.

## Quick Start (Docker Compose)

Requires Docker with Compose. From the repository root:

```bash
cp .env.example .env
```

Fill in `.env`; the template contains blank values. Example local settings:

```dotenv
POSTGRES_DB=ledger
POSTGRES_HOST=localhost
POSTGRES_USER=ledger
POSTGRES_PASSWORD=local-dev-password
POSTGRES_PORT=5432
JWT_SECRET=replace-with-base64-output
REDIS_HOST=localhost
REDIS_PORT=6379
SERVER_PORT=8080
```

Generate `JWT_SECRET` with `openssl rand -base64 32` (minimum 32 decoded bytes). Compose requires the database name, user, password, and JWT secret. It overrides internal hosts/ports; published ports default to `5432`, `6379`, and `8080`. Local Java runs import `.env` through `application.yaml` and use the host settings above.

```bash
docker compose up -d --build
# Once startup completes:
curl --fail http://localhost:8080/actuator/health
```

The image uses a Java 21 build stage and a non-root JRE runtime, with a health check on port `8080`. Flyway owns the schema; Hibernate validates it. PostgreSQL data persists in the `postgres_data` volume.

**Demo data:** Compose does not activate `dev` by default. A fresh non-dev database has the schema but no users or accounts. To start with the dev profile, use this override in place of the plain `up` command:

```bash
docker compose -f docker-compose.yaml -f - up -d --build <<'YAML'
services:
  app:
    environment:
      SPRING_PROFILES_ACTIVE: dev
YAML
```

`application-dev.yml` adds the repeatable seed in `db/seed-dev` and uses a committed development JWT key. It seeds `alice@test.local`, `bob@test.local`, and `admin@test.local` (ADMIN), all with password `DevPass123!`, plus three wallets and TRY/USD clearing and fee-revenue accounts at zero balance. Existing seeded IDs are unchanged. Use `dev` only locally. See [HTTP examples and scripts](http-requests/README.md).

## API Overview

Protected requests use `Authorization: Bearer <accessToken>`. Ownership checks apply to deposit targets, withdrawal/transfer sources, and statements.

| Group | Method | Endpoint | Access / behavior |
|---|---|---|---|
| Auth | POST | `/api/auth/register` | Public; creates a USER, returns `201` |
| Auth | POST | `/api/auth/login` | Public; returns access and refresh tokens |
| Auth | POST | `/api/auth/refresh` | Public; rotates tokens using JSON `refreshToken` |
| Auth | POST | `/api/auth/logout` | Public; revokes JSON `refreshToken`, returns `204` |
| Ledger | POST | `/api/ledger/deposits` | JWT + idempotency key; returns `201` |
| Ledger | POST | `/api/ledger/withdrawals` | JWT + idempotency key; returns `201` |
| Ledger | POST | `/api/ledger/transfers` | JWT + idempotency key; returns `201` |
| Ledger | GET | `/api/accounts/{accountId}/statement` | Owner's JWT; optional `cursor`, `limit` defaults to 20 (1–100) |
| Admin | POST | `/api/admin/journal-entries/{journalEntryId}/reverse` | ADMIN JWT; optional description body, returns `201` |
| Admin | GET | `/api/admin/accounts/{accountId}/reconcile` | ADMIN JWT |
| Health | GET | `/actuator/health` | Public; aggregate dependency health |

Ledger write bodies use `sourceAccountId` and/or `targetAccountId`, a positive integer `amount`, and an optional `description` (effective maximum: 128 characters).

## Testing & CI

Run with JDK 21 and Docker available:

```bash
./mvnw -B -ntp verify
```

Surefire runs all tests; there is no separate Failsafe phase. Integration tests share a Testcontainers `postgres:17-alpine` instance, apply the base migration without dev seeds, and create their own fixtures.

Verified Surefire counts, including parameterized cases:

| Test type | Classes | Cases |
|---|---:|---:|
| Unit: JWT, statement cursor, rate-limit service/filter | 4 | 20 |
| MVC slices: ledger/admin controllers with mocked services | 2 | 12 |
| PostgreSQL integration: auth, refresh, ledger, concurrency, idempotency, statements, context startup | 7 | 63 |
| **Total** | **13** | **95** |

Verified result: **95/95 passing, 0 failures, 0 errors, 0 skipped**. Test configuration disables rate limiting and Redis health checks, so no local Redis is required; Docker is needed only for PostgreSQL Testcontainers.

GitHub Actions runs verification on pushes to `main` and pull requests using Temurin 21, uploads reports on failure, and builds the image on success. CI sets Redis host/port but starts no Redis service. Rate-limit tests use mocks; there is no Redis Testcontainer or live Lua test. The Dockerfile skips tests during packaging.

## Scope & Trade-offs

- Registration creates users only. There are no account provisioning/listing endpoints; fresh non-dev databases need wallets and system accounts provisioned separately.
- Deposits and withdrawals are ledger operations, with no external payment-provider integration. Transfers require matching currencies; fee accounts exist but no fee-charging flow is implemented.
- Balanced postings are enforced by the service transaction, without a database constraint that checks totals across posting rows. Database constraints enforce ownership rules, positive posting amounts, balance policies, uniqueness, and reversal references.
- Idempotency records store a 24-hour `expires_at`, but expiry is neither checked nor cleaned up, so keys remain reserved. Refresh-token expiry is enforced on consumption, but token records have no scheduled cleanup.
