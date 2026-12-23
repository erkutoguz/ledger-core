#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
ALICE_ID="aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
ADMIN_ID="99999999-9999-9999-9999-999999999999"
ALICE_TRY="11111111-1111-1111-1111-111111111111"
BOB_TRY="22222222-2222-2222-2222-222222222222"

echo "=== 1. Deposit (Alice TRY +1000) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/deposits" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: $ALICE_ID" \
  -d "{
    \"targetAccountId\": \"$ALICE_TRY\",
    \"amount\": 1000,
    \"description\": \"Initial deposit\"
  }"
echo -e "\n"

echo "=== 2. Withdraw (Alice TRY -200) ==="
curl -i -sS -X POST "$BASE_URL/api/ledger/withdrawals" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: $ALICE_ID" \
  -d "{
    \"sourceAccountId\": \"$ALICE_TRY\",
    \"amount\": 200,
    \"description\": \"ATM withdrawal\"
  }"
echo -e "\n"

echo "=== 3. Transfer (Alice TRY -> Bob TRY 300) ==="
TRANSFER_BODY=$(curl -sS -X POST "$BASE_URL/api/ledger/transfers" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: $ALICE_ID" \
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
STATEMENT_BODY=$(curl -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?limit=2" \
  -H "X-User-Id: $ALICE_ID")
echo "$STATEMENT_BODY"
NEXT_CURSOR=$(echo "$STATEMENT_BODY" | python3 -c "import sys, json; print(json.load(sys.stdin)['nextCursor'])")
echo -e "\n"

echo "=== 5. Reconcile (Alice TRY) ==="
curl -i -sS "$BASE_URL/api/admin/accounts/$ALICE_TRY/reconcile"
echo -e "\n"

echo "=== 6. Statement (Second page) ==="
curl -i -sS "$BASE_URL/api/accounts/$ALICE_TRY/statement?limit=2&cursor=$NEXT_CURSOR" \
  -H "X-User-Id: $ALICE_ID"
echo -e "\n"

echo "=== 7. Reverse Transfer ==="
curl -i -sS -X POST "$BASE_URL/api/admin/journal-entries/$TRANSFER_ID/reverse" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: $ADMIN_ID" \
  -d "{\"description\": \"Refund mistaken transfer\"}"
echo -e "\n"
