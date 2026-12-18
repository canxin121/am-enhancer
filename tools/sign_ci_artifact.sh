#!/usr/bin/env bash
# Sign a downloaded, verified private Actions artifact; never recompiles it or uploads a key.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
INPUT="${1:?Usage: tools/sign_ci_artifact.sh downloaded-artifact-directory [output-directory]}"
OUT="${2:-$ROOT/dist/github-actions-signed}"
source "$ROOT/tools/android-sdk-env.sh"
source "$ROOT/tools/module-signing.sh"
export ROOT INPUT OUT MODULE_SIGNER_SHA256
APK="$(python3 - <<'PY_CHECK'
from pathlib import Path
import json,os,re,hashlib,zipfile,subprocess
r=Path(os.environ['ROOT'])
folder=Path(os.environ['INPUT']).resolve()
info=json.loads((folder/'BUILD.json').read_text())
assert info['signed'] is False and info['sourceIncluded'] is False and info['versionName']=='0.1.1' and info['versionCode']==4009
assert re.fullmatch(r'[0-9a-f]{40}',info['sourceCommit']) and re.fullmatch(r'[0-9a-f]{40}',info['pipelineCommit'])
assert re.fullmatch(r'AM-Enhancer-0\.1\.0-[0-9a-f]{12}-unsigned\.apk',info['apkFile'])
subprocess.run(['git','merge-base','--is-ancestor',info['sourceCommit'],'refs/remotes/origin/main'],cwd=r,check=True)
file=folder/info['apkFile'];assert file.stat().st_size==info['bytes'];assert hashlib.sha256(file.read_bytes()).hexdigest()==info['sha256']
with zipfile.ZipFile(file) as z:
 assert z.testzip() is None
 build=json.loads(z.read('assets/build-info.json'));assert build['sourceCommit']==info['sourceCommit'] and build['buildId']==info['buildId']
 assert set(info['native'])=={'arm64-v8a','armeabi-v7a','x86_64'}
 for abi,meta in info['native'].items():assert hashlib.sha256(z.read('lib/'+abi+'/libamhifi_usb.so')).hexdigest()==meta['sha256']
print(file)
PY_CHECK
)"
printf 'CI commit, frozen version, input digest and native binaries verified\n'
mkdir -p "$OUT"
SIGNED="$OUT/am-enhancer-0.1.1.apk"
REPORT="$(sign_module_apk "$APK" "$SIGNED")"
printf '%s\n' "$REPORT" > "$OUT/signature.txt"
python3 - <<'PY_CHECK'
from pathlib import Path
import hashlib
import json
import os

folder = Path(os.environ['INPUT']).resolve()
out = Path(os.environ['OUT']).resolve()
info = json.loads((folder / 'BUILD.json').read_text())
signed = out / 'am-enhancer-0.1.1.apk'
info.pop('requiresLocalOriginalSignature', None)
info.update(
    unsignedSha256=info['sha256'],
    sha256=hashlib.sha256(signed.read_bytes()).hexdigest(),
    signed=True,
    signedLocally=True,
    apkFile=signed.name,
    bytes=signed.stat().st_size,
    signerCertificateSha256=os.environ['MODULE_SIGNER_SHA256'],
    ciPayloadUnchanged=True,
)
(out / 'BUILD.json').write_text(json.dumps(info, indent=2) + '\n')
(out / 'SHA256SUMS').write_text(info['sha256'] + '  ' + signed.name + '\n')
print(json.dumps(info, indent=2))
PY_CHECK
