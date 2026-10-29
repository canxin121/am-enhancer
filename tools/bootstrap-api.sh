#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p deps
if ! test -s deps/xposed-api-82.jar; then
 curl --fail --location --connect-timeout 10 --max-time 60 https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar -o deps/xposed-api-82.jar.part
 mv deps/xposed-api-82.jar.part deps/xposed-api-82.jar
fi
python3 tools/verify_sha256.py --check deps/SHA256SUMS
