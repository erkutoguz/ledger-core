# Ledger Core — HTTP Requests (`dev` profile)

The `curl` scripts in this directory run against the fixed UUIDs defined in `db/seed-dev/R__seed_dev.sql`.

## Prerequisites

Use Bash, Python 3, curl with `--fail-with-body` support, and Docker Compose. Configure the database environment variables in `.env` using `.env.example`, then run from the repository root:

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

The seeded local users all use the dev-only password `DevPass123!`:

| User | Email | Role |
|---|---|---|
| Alice | `alice@test.local` | USER |
| Bob | `bob@test.local` | USER |
| Admin | `admin@test.local` | ADMIN |

Existing users retain their previous hashes because the seed uses `ON CONFLICT (id) DO NOTHING`. For a disposable database seeded with old placeholder hashes, recreating it applies the new credentials; deleting its Docker volume deletes its local data.

## Run the scripts

In another terminal, from the repository root:

```bash
bash http-requests/happy_path.sh
bash http-requests/negative-cases.sh
bash http-requests/auth_flow.sh
```

Override the server address with `BASE_URL`, for example `BASE_URL=http://localhost:8081 bash http-requests/happy_path.sh`.

The happy path and negative-case scripts log in automatically. The happy path uses Alice's JWT for ledger writes and statements, and Admin's JWT for reconciliation and reversal. Negative cases use Bob's JWT to check access to Alice's statement. They print the expected error responses; the insufficient-balance case assumes Alice's balance is below 99999.

The auth flow script also logs in automatically and only calls auth endpoints. It captures both tokens, refreshes twice using each newly rotated refresh token, logs out with the latest token (expected `204 No Content`), then reuses that revoked token on refresh (expected `401 Unauthorized`). Refresh and logout send the refresh token in the JSON body without an `Authorization` header. The script exits with an error if logout or revoked-token reuse returns an unexpected status. Override `BASE_URL` in the same way as the other scripts.

## Login and registration examples

Login is public. Change the email below to Bob's or Admin's to obtain their tokens. Access tokens expire after 15 minutes; refresh to obtain a new token pair, or log in again when needed.

```bash
BASE_URL="${BASE_URL:-http://localhost:8080}"
LOGIN_BODY=$(curl --fail-with-body -sS -X POST "$BASE_URL/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@test.local","password":"DevPass123!"}')
ALICE_TOKEN=$(echo "$LOGIN_BODY" | python3 -c 'import sys, json; print(json.load(sys.stdin)["accessToken"])')
REFRESH_TOKEN=$(echo "$LOGIN_BODY" | python3 -c 'import sys, json; print(json.load(sys.stdin)["refreshToken"])')
```

Registration is also public and creates a USER. Use a new email; registering an existing seeded email returns 409. Registration does not create a wallet, so the ledger scripts use the seeded accounts.

```bash
curl --fail-with-body -i -sS -X POST "$BASE_URL/api/auth/register" \
  -H 'Content-Type: application/json' \
  -d '{"email":"new-user@test.local","password":"DevPass123!"}'
```

## JWT and idempotency keys

Send `Authorization: Bearer <token>` on protected requests. The three ledger write endpoints require a nonblank `Idempotency-Key` of at most 128 characters:

- `POST /api/ledger/deposits`
- `POST /api/ledger/withdrawals`
- `POST /api/ledger/transfers`

The scripts generate a UUID with Python and append a distinct suffix for each request. For a manual request:

```bash
IDEMPOTENCY_KEY=$(python3 -c 'import uuid; print(uuid.uuid4())')
curl --fail-with-body -i -sS -X POST "$BASE_URL/api/ledger/deposits" \
  -H 'Content-Type: application/json' \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $IDEMPOTENCY_KEY" \
  -d '{"targetAccountId":"11111111-1111-1111-1111-111111111111","amount":1000,"description":"Manual deposit"}'
```

Reuse the same key and payload to retry the same operation and replay its saved response. A changed payload or operation with the same key returns 409; use a new key for a new operation. Keys are scoped per user.

| Endpoint | Token | Idempotency-Key |
|---|---|---|
| `GET /api/accounts/{accountId}/statement` | Account owner's JWT | Not used |
| `POST /api/admin/journal-entries/{journalEntryId}/reverse` | ADMIN JWT | Not used |
| `GET /api/admin/accounts/{accountId}/reconcile` | ADMIN JWT | Not used |
