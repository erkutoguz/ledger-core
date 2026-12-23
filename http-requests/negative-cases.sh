#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
ALICE_ID="aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
BOB_ID="bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
ALICE_TRY="11111111-1111-1111-1111-111111111111"
ALICE_USD="33333333-3333-3333-3333-333333333333"

echo "=== 1. Insufficient balance (expected: 409) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/withdrawals" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: $ALICE_ID" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"amount\": 99999,
    \"description\": \"Insufficient balance test\"
  }"
echo -e "\n"

echo "=== 2. Self transfer (expected: 400) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/transfers" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: $ALICE_ID" \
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
  -H "X-User-Id: $ALICE_ID" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"targetAccountId\": \"$ALICE_USD\",
    \"amount\": 100,
    \"description\": \"Currency mismatch test\"
  }"
echo -e "\n"

echo "=== 4. Access another user's statement (expected: 404) ==="
curl -i -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?limit=10" \
  -H "X-User-Id: $BOB_ID"
echo -e "\n"

echo "=== 5. Invalid cursor (expected: 400) ==="
curl -i -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?cursor=abc123" \
  -H "X-User-Id: $ALICE_ID"
echo -e "\n"

echo "=== 6. Invalid body / validation error (expected: 400) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/deposits" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: $ALICE_ID" \
  -d "{
    \"targetAccountId\": \"$ALICE_TRY\",
    \"amount\": -50,
    \"description\": \"Negative amount test\"
  }"
echo -e "\n"
