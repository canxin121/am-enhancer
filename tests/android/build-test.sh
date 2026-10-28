#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
SDK="${ANDROID_SDK_ROOT:-/home/canxin/Programs/Android}"
BT="$SDK/build-tools/34.0.0"; ANDROID="$SDK/platforms/android-34/android.jar"
mkdir -p build/instrumentation/{classes,dex}
NDK="${ANDROID_NDK_HOME:-/home/canxin/Git/android_research/tools/android-ndk-r30}"
cmake -S tests/native-probe -B build/native-probe -G Ninja -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=x86_64 -DANDROID_PLATFORM=android-30 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Debug
cmake --build build/native-probe --target amhifi_pcm_probe -j 8
javac -parameters --release 8 -cp "$ANDROID" -d build/instrumentation/classes tests/android/AndroidChecks.java tests/android/PolicyChecks.java tests/android/FailureChecks.java tests/android/FaultUiFixture.java tests/android/NativePcmProbe.java tests/android/AudioOutputChecks.java tests/android/DiagnosticChecks.java tests/android/UsbVolumeChecks.java tests/android/HostSettingsChecks.java tests/android/UsbVolumeBackendChecks.java tests/android/LiveRouteChecks.java tests/android/HostBackgroundChecks.java tests/android/PlatformPlayerChecks.java tests/android/ExternalAudioChecks.java tests/android/UsbDisableChecks.java tests/android/UsbExitTransactionChecks.java tests/android/UiPresentationChecks.java tests/android/AutomaticDacChecks.java tests/android/RendererHandoffChecks.java tests/android/UsbAttachPolicyChecks.java tests/android/EnhancerUpdateChecks.java tests/android/IconBrandingChecks.java tests/android/ContentLanguageChecks.java
jar cf build/instrumentation/classes.jar -C build/instrumentation/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --output build/instrumentation/dex build/instrumentation/classes.jar
"$BT/aapt2" link -o build/instrumentation/resources.apk -I "$ANDROID" --manifest tests/android/AndroidManifest.xml
python3 - <<'INNER'
import shutil,zipfile
shutil.copyfile('build/instrumentation/resources.apk','build/instrumentation/unsigned.apk')
with zipfile.ZipFile('build/instrumentation/unsigned.apk','a') as z:
 z.write('build/instrumentation/dex/classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
 z.write('build/native-probe/libamhifi_pcm_probe.so','lib/x86_64/libamhifi_pcm_probe.so',compress_type=zipfile.ZIP_STORED)
INNER
"$BT/zipalign" -f 16384 build/instrumentation/unsigned.apk build/instrumentation/aligned.apk
"$BT/apksigner" sign --ks signing/lab-development.jks --ks-key-alias hifi-lab --ks-pass pass:android --key-pass pass:android --out build/instrumentation/amhifi-tests.apk build/instrumentation/aligned.apk
