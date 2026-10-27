#!/usr/bin/env bash
# Sign a downloaded, verified private Actions artifact; never recompiles it or uploads a key.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
INPUT="${1:?Usage: tools/sign_ci_artifact.sh downloaded-artifact-directory [output-directory]}"
OUT="${2:-$ROOT/dist/github-actions-signed}"
SDK="${ANDROID_SDK_ROOT:-/home/canxin/Programs/Android}"; BT="$SDK/build-tools/34.0.0"
KEYSTORE="${AMHIFI_KEYSTORE:-$ROOT/signing/lab-development.jks}"
ALIAS="${AMHIFI_KEY_ALIAS:-hifi-lab}"
EXPECTED_SIGNER=e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5
export ROOT INPUT OUT EXPECTED_SIGNER
python3 - <<'PY_CHECK'
from pathlib import Path
import json,os,re,hashlib,zipfile,subprocess
r=Path(os.environ['ROOT']);folder=Path(os.environ['INPUT']).resolve();out=Path(os.environ['OUT']).resolve();info=json.loads((folder/'BUILD.json').read_text())
assert info['signed'] is False and info['sourceIncluded'] is False and info['versionName']=='0.1.0' and info['versionCode']==4008
assert re.fullmatch(r'[0-9a-f]{40}',info['sourceCommit']) and re.fullmatch(r'[0-9a-f]{40}',info['pipelineCommit'])
assert re.fullmatch(r'AMHiFi-0\.1\.0-[0-9a-f]{12}-unsigned\.apk',info['apkFile'])
subprocess.run(['git','merge-base','--is-ancestor',info['sourceCommit'],'refs/remotes/origin/main'],cwd=r,check=True)
file=folder/info['apkFile'];assert file.stat().st_size==info['bytes'];assert hashlib.sha256(file.read_bytes()).hexdigest()==info['sha256']
with zipfile.ZipFile(file) as z:
 assert z.testzip() is None
 build=json.loads(z.read('assets/build-info.json'));assert build['sourceCommit']==info['sourceCommit'] and build['buildId']==info['buildId']
 assert set(info['native'])=={'arm64-v8a','armeabi-v7a','x86_64'}
 for abi,meta in info['native'].items():assert hashlib.sha256(z.read('lib/'+abi+'/libamhifi_usb.so')).hexdigest()==meta['sha256']
out.mkdir(parents=True,exist_ok=True);(out/'unsigned-path.txt').write_text(str(file))
print('CI commit, frozen version, input digest and native binaries verified')
PY_CHECK
APK="$(cat "$OUT/unsigned-path.txt")"
SIGNED="$OUT/applemusic-usb-hifi-0.1.0.apk"
test -f "$KEYSTORE" || { echo 'Original local signing key is missing; refusing to generate a new one'; exit 1; }
export AMHIFI_SIGNING_PASSWORD="${AMHIFI_SIGNING_PASSWORD:-android}"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass env:AMHIFI_SIGNING_PASSWORD --key-pass env:AMHIFI_SIGNING_PASSWORD --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out "$SIGNED" "$APK"
"$BT/apksigner" verify --verbose --print-certs "$SIGNED" > "$OUT/signature.txt"
grep -q "certificate SHA-256 digest: $EXPECTED_SIGNER" "$OUT/signature.txt"
"$BT/zipalign" -c 16384 "$SIGNED"
python3 - <<'PY_CHECK'
from pathlib import Path
import json,hashlib,os,zipfile
folder=Path(os.environ['INPUT']).resolve();out=Path(os.environ['OUT']).resolve();info=json.loads((folder/'BUILD.json').read_text());signed=out/'applemusic-usb-hifi-0.1.0.apk';original=folder/info['apkFile']
with zipfile.ZipFile(original) as a,zipfile.ZipFile(signed) as b:
 assert a.namelist()==b.namelist()
 assert all(a.read(name)==b.read(name) for name in a.namelist()),'Signing must not modify the compiled payload'
info['unsignedSha256']=info.pop('sha256');info['sha256']=hashlib.sha256(signed.read_bytes()).hexdigest();info['signed']=True;info['signedLocally']=True;info['apkFile']=signed.name;info['bytes']=signed.stat().st_size;info['signerCertificateSha256']=os.environ['EXPECTED_SIGNER'];info['ciPayloadUnchanged']=True
(out/'BUILD.json').write_text(json.dumps(info,indent=2)+'\n');(out/'SHA256SUMS').write_text(info['sha256']+'  '+signed.name+'\n');(out/'unsigned-path.txt').unlink()
print(json.dumps(info,indent=2))
PY_CHECK
