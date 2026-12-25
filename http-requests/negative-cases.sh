#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
ALICE_TRY="11111111-1111-1111-1111-111111111111"
ALICE_USD="33333333-3333-3333-3333-333333333333"
RUN_ID=$(python3 -c 'import uuid; print(uuid.uuid4())')

login() {
  curl --fail-with-body -sS -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$1\",\"password\":\"DevPass123!\"}" \
    | python3 -c 'import sys, json; print(json.load(sys.stdin)["accessToken"])'
}

ALICE_TOKEN=$(login alice@test.local)
BOB_TOKEN=$(login bob@test.local)

echo "=== 1. Insufficient balance (expected: 409) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/withdrawals" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $RUN_ID-insufficient-balance" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"amount\": 99999,
    \"description\": \"Insufficient balance test\"
  }"
echo -e "\n"

echo "=== 2. Self transfer (expected: 400) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/transfers" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $RUN_ID-self-transfer" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"targetAccountId\": \"$ALICE_TRY\",
    \"amount\": 100,
    \"description\": \"Self transfer test\"
  }"
echo -e "\n"

echo "=== 3. Currency mismatch TRY -> USD (expected: 409) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/transfers" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $RUN_ID-currency-mismatch" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"targetAccountId\": \"$ALICE_USD\",
    \"amount\": 100,
    \"description\": \"Currency mismatch test\"
  }"
echo -e "\n"

echo "=== 4. Access another user's statement (expected: 404) ==="
curl -i -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?limit=10" \
  -H "Authorization: Bearer $BOB_TOKEN"
echo -e "\n"

echo "=== 5. Invalid cursor (expected: 400) ==="
curl -i -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?cursor=abc123" \
  -H "Authorization: Bearer $ALICE_TOKEN"
echo -e "\n"

echo "=== 6. Invalid body / validation error (expected: 400) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/deposits" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $RUN_ID-invalid-body" \
  -d "{
    \"targetAccountId\": \"$ALICE_TRY\",
    \"amount\": -50,
    \"description\": \"Negative amount test\"
  }"
echo -e "\n"
