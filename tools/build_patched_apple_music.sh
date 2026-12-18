#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

source tools/android-build-env.sh
source tools/module-signing.sh

MODULE_VERSION="$(tr -d '[:space:]' < VERSION)"
HOST_VERSION="${AMHIFI_HOST_VERSION:-7.1.0}"
BASE_APK="${AMHIFI_BASE_APPLE_MUSIC_APK:-/tmp/lspatch-test/apple-music-${HOST_VERSION}-arm64-merged.apk}"
LSPATCH_JAR="${AMHIFI_LSPATCH_JAR:-/tmp/lspatch-test/lspatch-v1.2-492-release.jar}"
MODULE_APK="${AMHIFI_MODULE_APK:-dist/am-enhancer-${MODULE_VERSION}.apk}"
OUT_APK="dist/AppleMusic-${HOST_VERSION}-am-enhancer-${MODULE_VERSION}.apk"

if [[ ! -s "$BASE_APK" ]]; then
  printf 'Missing merged base Apple Music APK: %s\n' "$BASE_APK" >&2
  exit 1
fi
if [[ ! -s "$LSPATCH_JAR" ]]; then
  printf 'Missing LSPatch CLI jar: %s\n' "$LSPATCH_JAR" >&2
  exit 1
fi
if [[ ! -s "$MODULE_APK" ]]; then
  printf 'Missing built module APK: %s (run ./build.sh first)\n' "$MODULE_APK" >&2
  exit 1
fi

if [[ -n "${AMHIFI_SIGNING_PASSWORD:-}" ]]; then
  KEYSTORE_PASS="$AMHIFI_SIGNING_PASSWORD"
else
  KEYSTORE_PASS="$(tr -d '\r\n' < "$MODULE_PASSWORD_FILE")"
fi

STAGING="$(mktemp -d dist/.lspatch-build.XXXXXX)"
trap 'rm -rf -- "$STAGING"' EXIT

java -jar "$LSPATCH_JAR" "$BASE_APK" \
  -f -l 2 \
  -m "$MODULE_APK" \
  -k "$MODULE_KEYSTORE" "$KEYSTORE_PASS" "$MODULE_KEY_ALIAS" "$KEYSTORE_PASS" \
  -o "$STAGING"

BUILT="$(find "$STAGING" -maxdepth 1 -name '*-lspatched.apk' -print -quit)"
if [[ -z "$BUILT" || ! -s "$BUILT" ]]; then
  printf 'LSPatch did not produce an output APK in %s\n' "$STAGING" >&2
  exit 1
fi

"$BT/apksigner" verify --min-sdk-version 30 --verbose --print-certs "$BUILT" > "$STAGING/signature.txt"
if ! grep -Fxq 'Number of signers: 1' "$STAGING/signature.txt" ||
   ! grep -Fxq "Signer #1 certificate SHA-256 digest: $MODULE_SIGNER_SHA256" "$STAGING/signature.txt"; then
  printf 'Patched Apple Music APK signer mismatch (expected %s).\n' "$MODULE_SIGNER_SHA256" >&2
  cat "$STAGING/signature.txt" >&2
  exit 1
fi

mv -f "$BUILT" "$OUT_APK"
sha256sum "$OUT_APK"
ls -lh "$OUT_APK"
