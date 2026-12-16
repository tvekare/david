#!/usr/bin/env bash
#
# One-time: create the signing key this app's releases will carry. Keep the file and the
# passwords somewhere you will still have them in five years, because a lost key means nobody
# can upgrade without uninstalling, and their data goes with it.
#
set -euo pipefail
cd "$(dirname "$0")/.."

NAME=${1:-david.jks}
if [ -e "$NAME" ]; then
  echo "$NAME already exists; refusing to overwrite" >&2
  exit 1
fi

read -r -s -p "keystore password: " STORE_PASS; echo
read -r -s -p "key password (same is fine): " KEY_PASS; echo

keytool -genkeypair -keystore "$NAME" -alias david \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$STORE_PASS" -keypass "$KEY_PASS" \
  -dname "CN=david"

echo
echo "Created $NAME. Add these repository secrets:"
echo "  DAVID_KEYSTORE_BASE64   $(base64 -w0 < "$NAME" | head -c 16)...   (base64 -w0 < $NAME)"
echo "  DAVID_KEYSTORE_PASSWORD the keystore password"
echo "  DAVID_KEY_ALIAS         david"
echo "  DAVID_KEY_PASSWORD      the key password"
