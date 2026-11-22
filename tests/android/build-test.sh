#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
source tools/android-build-env.sh
if [[ "${AMHIFI_UNSIGNED_ONLY:-0}" != 1 && ! -s signing/lab-development.jks ]]; then
 printf 'Missing historical instrumentation signer. Use AMHIFI_UNSIGNED_ONLY=1 to build an unsigned test APK.\n' >&2
 exit 1
fi
# Removed fixture classes must not survive an incremental instrumentation build.
python3 - <<'CLEAN'
from pathlib import Path
import shutil
for name in ('classes','dex'):
 p=Path('build/instrumentation')/name
 if p.exists():shutil.rmtree(p)
CLEAN
mkdir -p build/instrumentation/{classes,dex}
for ABI in arm64-v8a armeabi-v7a x86_64; do
 cmake -S tests/native-probe -B "build/native-probe-$ABI" -G Ninja -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-30 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Debug
 cmake --build "build/native-probe-$ABI" --target amhifi_pcm_probe -j "${AMHIFI_BUILD_JOBS:-4}"
done
javac -parameters --release 8 -cp "$ANDROID" -d build/instrumentation/classes tests/android/AndroidChecks.java tests/android/PolicyChecks.java tests/android/FailureChecks.java tests/android/FaultUiFixture.java tests/android/NativePcmProbe.java tests/android/AudioOutputChecks.java tests/android/DiagnosticChecks.java tests/android/UsbVolumeChecks.java tests/android/HostSettingsChecks.java tests/android/UsbVolumeBackendChecks.java tests/android/LiveRouteChecks.java tests/android/HostBackgroundChecks.java tests/android/PlatformPlayerChecks.java tests/android/ExternalAudioChecks.java tests/android/UsbDisableChecks.java tests/android/UsbExitTransactionChecks.java tests/android/UiPresentationChecks.java tests/android/AutomaticDacChecks.java tests/android/RendererHandoffChecks.java tests/android/UsbAttachPolicyChecks.java tests/android/EnhancerUpdateChecks.java tests/android/IconBrandingChecks.java tests/android/ContentLanguageChecks.java tests/android/xposed/*.java
jar cf build/instrumentation/classes.jar -C build/instrumentation/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --output build/instrumentation/dex build/instrumentation/classes.jar
"$BT/aapt2" link -o build/instrumentation/resources.apk -I "$ANDROID" --manifest tests/android/AndroidManifest.xml
python3 - <<'INNER'
import hashlib,json,shutil,subprocess,zipfile
from pathlib import Path
shutil.copyfile('build/instrumentation/resources.apk','build/instrumentation/unsigned.apk')
with zipfile.ZipFile('build/instrumentation/unsigned.apk','a') as z:
 z.write('build/instrumentation/dex/classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
 digest=hashlib.sha256(Path('build/instrumentation/dex/classes.dex').read_bytes())
 for abi in ('arm64-v8a','armeabi-v7a','x86_64'):
  probe=Path('build/native-probe-'+abi+'/libamhifi_pcm_probe.so')
  z.write(probe,'lib/'+abi+'/libamhifi_pcm_probe.so',compress_type=zipfile.ZIP_STORED)
  digest.update(abi.encode()+b'\0'+probe.read_bytes())
 stamp={'schema':1,'artifact':'instrumentation','sourceCommit':subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip(),
        'payloadSha256':digest.hexdigest(),'runtimeExecuted':False}
 z.writestr('assets/test-build-info.json',json.dumps(stamp,separators=(',',':'))+'\n')
INNER
"$BT/zipalign" -f 16384 build/instrumentation/unsigned.apk build/instrumentation/aligned.apk
if [[ "${AMHIFI_UNSIGNED_ONLY:-0}" == 1 ]]; then
 cp build/instrumentation/aligned.apk build/instrumentation/amhifi-tests-unsigned.apk
 "$BT/zipalign" -c 16384 build/instrumentation/amhifi-tests-unsigned.apk
 python3 tools/verify_sha256.py build/instrumentation/amhifi-tests-unsigned.apk
 printf '\nInstrumentation compilation complete: unsigned APK only; no device execution.\n'
 exit 0
fi
"$BT/apksigner" sign --ks signing/lab-development.jks --ks-key-alias hifi-lab --ks-pass pass:android --key-pass pass:android --out build/instrumentation/amhifi-tests.apk build/instrumentation/aligned.apk
"$BT/apksigner" verify --verbose build/instrumentation/amhifi-tests.apk
"$BT/zipalign" -c 16384 build/instrumentation/amhifi-tests.apk
