#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
ALICE_TRY="11111111-1111-1111-1111-111111111111"
BOB_TRY="22222222-2222-2222-2222-222222222222"
RUN_ID=$(python3 -c 'import uuid; print(uuid.uuid4())')

login() {
  curl --fail-with-body -sS -X POST "$BASE_URL/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"email\":\"$1\",\"password\":\"DevPass123!\"}" \
    | python3 -c 'import sys, json; print(json.load(sys.stdin)["accessToken"])'
}

ALICE_TOKEN=$(login alice@test.local)
ADMIN_TOKEN=$(login admin@test.local)

echo "=== 1. Deposit (Alice TRY +1000) ==="
curl --fail-with-body -i -sS -X POST "$BASE_URL/api/ledger/deposits" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $RUN_ID-deposit" \
  -d "{
    \"targetAccountId\": \"$ALICE_TRY\",
    \"amount\": 1000,
    \"description\": \"Initial deposit\"
  }"
echo -e "\n"

echo "=== 2. Withdraw (Alice TRY -200) ==="
curl --fail-with-body -i -sS -X POST "$BASE_URL/api/ledger/withdrawals" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $RUN_ID-withdrawal" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"amount\": 200,
    \"description\": \"ATM withdrawal\"
  }"
echo -e "\n"

echo "=== 3. Transfer (Alice TRY -> Bob TRY 300) ==="
TRANSFER_BODY=$(curl --fail-with-body -sS -X POST "$BASE_URL/api/ledger/transfers" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ALICE_TOKEN" \
  -H "Idempotency-Key: $RUN_ID-transfer" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"targetAccountId\": \"$BOB_TRY\",
    \"amount\": 300,
    \"description\": \"Alice to Bob transfer\"
  }")
echo "$TRANSFER_BODY"
TRANSFER_ID=$(echo "$TRANSFER_BODY" | python3 -c "import sys, json; print(json.load(sys.stdin)['journalEntryId'])")
echo -e "\n"

echo "=== 4. Statement (First page, limit=2) ==="
STATEMENT_BODY=$(curl --fail-with-body -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?limit=2" \
  -H "Authorization: Bearer $ALICE_TOKEN")
echo "$STATEMENT_BODY"
NEXT_CURSOR=$(echo "$STATEMENT_BODY" | python3 -c "import sys, json; print(json.load(sys.stdin)['nextCursor'])")
echo -e "\n"

echo "=== 5. Reconcile (Alice TRY) ==="
curl --fail-with-body -i -sS "$BASE_URL/api/admin/accounts/$ALICE_TRY/reconcile" \
  -H "Authorization: Bearer $ADMIN_TOKEN"
echo -e "\n"

echo "=== 6. Statement (Second page) ==="
curl --fail-with-body -i -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?limit=2&cursor=$NEXT_CURSOR" \
  -H "Authorization: Bearer $ALICE_TOKEN"
echo -e "\n"

echo "=== 7. Reverse Transfer ==="
curl --fail-with-body -i -sS -X POST "$BASE_URL/api/admin/journal-entries/$TRANSFER_ID/reverse" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -d "{\"description\": \"Refund mistaken transfer\"}"
echo -e "\n"
