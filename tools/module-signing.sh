#!/usr/bin/env bash
# Source after android-sdk-env.sh when a module APK needs signing.
MODULE_SIGNER_SHA256=eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999
MODULE_SIGNING_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/signing/local-20261030"
MODULE_KEYSTORE="${AMHIFI_KEYSTORE:-$MODULE_SIGNING_DIR/module-signing.p12}"
MODULE_KEY_ALIAS="${AMHIFI_KEY_ALIAS:-am-enhancer-local-20261030}"
MODULE_PASSWORD_FILE="${AMHIFI_SIGNING_PASSWORD_FILE:-$MODULE_SIGNING_DIR/keystore-password.txt}"
if [[ -n "${AMHIFI_SIGNING_PASSWORD:-}" ]]; then
 MODULE_PASSWORD_SOURCE=env:AMHIFI_SIGNING_PASSWORD
else
 MODULE_PASSWORD_SOURCE="file:$MODULE_PASSWORD_FILE"
 if [[ ! -s "$MODULE_PASSWORD_FILE" || ! -r "$MODULE_PASSWORD_FILE" ]]; then
  printf 'Missing local APK signing password file: %s\n' "$MODULE_PASSWORD_FILE" >&2
  return 1
 fi
fi
if [[ ! -s "$MODULE_KEYSTORE" || ! -r "$MODULE_KEYSTORE" ]]; then
 printf 'Missing local APK signing keystore: %s\n' "$MODULE_KEYSTORE" >&2
 return 1
fi

sign_module_apk() (
 set -euo pipefail
 local unsigned="$1" signed="$2" staging
 local signing_flags=(--v1-signing-enabled false --v2-signing-enabled true
                      --v3-signing-enabled true --v4-signing-enabled false)
 if [[ "${AMHIFI_BUILD_TOOLS_VERSION%%.*}" -ge 35 ]]; then
  signing_flags+=(--alignment-preserved true)
 fi
 staging="$(mktemp -d "$(dirname "$signed")/.am-enhancer-signing.XXXXXX")"
 trap 'rm -rf -- "$staging"' EXIT
 "$BT/apksigner" sign --ks "$MODULE_KEYSTORE" --ks-key-alias "$MODULE_KEY_ALIAS" \
  --ks-pass "$MODULE_PASSWORD_SOURCE" "${signing_flags[@]}" \
  --out "$staging/signed.apk" "$unsigned"
 "$BT/apksigner" verify --min-sdk-version 24 --verbose --print-certs "$staging/signed.apk" > "$staging/signature.txt"
 if ! grep -Fxq 'Verified using v2 scheme (APK Signature Scheme v2): true' "$staging/signature.txt" ||
    ! grep -Fxq 'Verified using v3 scheme (APK Signature Scheme v3): true' "$staging/signature.txt" ||
    ! grep -Fxq 'Number of signers: 1' "$staging/signature.txt" ||
    ! grep -Fxq "Signer #1 certificate SHA-256 digest: $MODULE_SIGNER_SHA256" "$staging/signature.txt"; then
  printf 'APK requires v2 and v3 signatures from the local module certificate (%s).\n' "$MODULE_SIGNER_SHA256" >&2
  exit 1
 fi
 "$BT/zipalign" -c 16384 "$staging/signed.apk"
 python3 - "$unsigned" "$staging/signed.apk" <<'PY'
import sys
from zipfile import ZipFile

with ZipFile(sys.argv[1]) as source, ZipFile(sys.argv[2]) as signed:
    names = source.namelist()
    if names != signed.namelist() or any(source.read(name) != signed.read(name) for name in names):
        raise SystemExit("Signing changed the compiled APK payload")
PY
 mv -f "$staging/signed.apk" "$signed"
 cat "$staging/signature.txt"
)
