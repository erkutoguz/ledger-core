#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"

echo "=== 1. Login (Alice) ==="
LOGIN_BODY=$(curl --fail-with-body -sS -X POST "$BASE_URL/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"email":"alice@test.local","password":"DevPass123!"}')
ALICE_TOKEN=$(echo "$LOGIN_BODY" | python3 -c 'import sys, json; print(json.load(sys.stdin)["accessToken"])')
REFRESH_TOKEN=$(echo "$LOGIN_BODY" | python3 -c 'import sys, json; print(json.load(sys.stdin)["refreshToken"])')
echo "$LOGIN_BODY"
echo -e "\n"

# Each refresh replaces both stored tokens so the next request uses the rotated token.
for STEP in 2 3; do
  echo "=== $STEP. Refresh (Alice) ==="
  REFRESH_BODY=$(curl --fail-with-body -sS -X POST "$BASE_URL/api/auth/refresh" \
    -H "Content-Type: application/json" \
    -d "{\"refreshToken\":\"$REFRESH_TOKEN\"}")
  ALICE_TOKEN=$(echo "$REFRESH_BODY" | python3 -c 'import sys, json; print(json.load(sys.stdin)["accessToken"])')
  REFRESH_TOKEN=$(echo "$REFRESH_BODY" | python3 -c 'import sys, json; print(json.load(sys.stdin)["refreshToken"])')
  echo "$REFRESH_BODY"
  echo -e "\n"
done

echo "=== 4. Logout (expected: 204 No Content) ==="
LOGOUT_RESPONSE=$(curl --fail-with-body -i -sS -X POST "$BASE_URL/api/auth/logout" \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\":\"$REFRESH_TOKEN\"}" \
  -w '\n%{http_code}')
echo "${LOGOUT_RESPONSE%$'\n'*}"
LOGOUT_STATUS=${LOGOUT_RESPONSE##*$'\n'}
if [ "$LOGOUT_STATUS" != "204" ]; then
  echo "Expected logout to return 204, got $LOGOUT_STATUS" >&2
  exit 1
fi
echo -e "\n"

# Keep the token revoked by logout to exercise the negative refresh request.
echo "=== 5. Reuse revoked refresh token (expected: 401 Unauthorized) ==="
REUSE_RESPONSE=$(curl -i -sS -X POST "$BASE_URL/api/auth/refresh" \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\":\"$REFRESH_TOKEN\"}" \
  -w '\n%{http_code}')
echo "${REUSE_RESPONSE%$'\n'*}"
REUSE_STATUS=${REUSE_RESPONSE##*$'\n'}
if [ "$REUSE_STATUS" != "401" ]; then
  echo "Expected revoked refresh token reuse to return 401, got $REUSE_STATUS" >&2
  exit 1
fi
echo -e "\n"
