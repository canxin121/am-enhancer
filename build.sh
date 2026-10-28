#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
python3 tools/check_version.py
python3 tools/bootstrap-platform-audio.py
SDK="${ANDROID_SDK_ROOT:-/home/canxin/Programs/Android}"
NDK="${ANDROID_NDK_HOME:-/home/canxin/Git/android_research/tools/android-ndk-r30}"
BT="$SDK/build-tools/34.0.0"
ANDROID="$SDK/platforms/android-34/android.jar"
API=deps/xposed-api-82.jar
# Remove only this project's generated Java intermediates, so deleted classes cannot leak into an update.
python3 - <<'CLEAN'
from pathlib import Path
import shutil
for name in ('classes','generated','dex','test-java','bridge'):
 p=Path('build')/name
 if p.exists():shutil.rmtree(p)
CLEAN
mkdir -p build/{classes,generated,dex,test-java,libs} dist
python3 tools/write_build_info.py
(cd deps && sha256sum -c SHA256SUMS)
javac -parameters --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/{PcmFormat,PcmGate,FrameTimeline,Transport,SinkEngine,VolumePolicy,StreamState,ProgressGuard}.java tests/CoreTests.java
java -cp build/test-java cn.cxits.amenhancer.CoreTests
javac -parameters --release 8 -cp build/test-java -d build/test-java tests/PlaybackProgressTests.java
java -cp build/test-java cn.cxits.amenhancer.PlaybackProgressTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/PcmArbiter.java app/src/main/java/cn/cxits/amenhancer/UsbLeaseBusyException.java app/src/main/java/cn/cxits/amenhancer/UsbDrainPendingException.java app/src/main/java/cn/cxits/amenhancer/UsbPresenceGuard.java tests/RendererArbitrationTests.java
java -cp build/test-java cn.cxits.amenhancer.RendererArbitrationTests
javac -parameters --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/UsbVolumeScale.java tests/UsbVolumeScaleTests.java
java -cp build/test-java cn.cxits.amenhancer.UsbVolumeScaleTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/AudioActivityState.java app/src/main/java/cn/cxits/amenhancer/SystemGainEnvelope.java tests/AudioActivityPolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.AudioActivityPolicyTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/PcmOutputPolicy.java tests/PcmOutputPolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.PcmOutputPolicyTests
javac -parameters --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/LogPrivacy.java tests/LogPrivacyTests.java
java -cp build/test-java cn.cxits.amenhancer.LogPrivacyTests
javac -parameters --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/Compatibility.java tests/CompatibilityTests.java
java -cp build/test-java cn.cxits.amenhancer.CompatibilityTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/RendererCompatibility.java tests/RendererCompatibilityTests.java
java -cp build/test-java cn.cxits.amenhancer.RendererCompatibilityTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguagePolicy.java tests/ContentLanguagePolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguagePolicyTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageCache.java tests/ContentLanguageCacheTests.java tests/ContentLanguagePipelineTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageCacheTests
java -cp build/test-java cn.cxits.amenhancer.ContentLanguagePipelineTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageSourcePolicy.java tests/ContentLanguageSourcePolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageSourcePolicyTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageSelection.java tests/ContentLanguageSelectionTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageSelectionTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageMetadataProvenance.java tests/ContentLanguageMetadataProvenanceTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageMetadataProvenanceTests
# Production hook/coordinator code exercised against synthetic host contracts; no device is started.
python3 tests/test_content_request_fixtures.py
python3 tests/test_content_display_fixtures.py
python3 tests/test_content_metadata_fixtures.py
python3 tests/test_content_inventory_fixtures.py
python3 tests/test_content_lyrics_fixtures.py
python3 tests/test_content_runtime_fixtures.py
javac -parameters --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/FailureLatch.java tests/FailureLatchTests.java
java -cp build/test-java cn.cxits.amenhancer.FailureLatchTests
cmake -S native -B build/host -G Ninja -DCMAKE_BUILD_TYPE=Debug
cmake --build build/host -j "${AMHIFI_BUILD_JOBS:-4}"
ctest --test-dir build/host --output-on-failure
for ABI in arm64-v8a armeabi-v7a x86_64; do
 cmake -S native -B "build/native-$ABI" -G Ninja -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-30 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
 cmake --build "build/native-$ABI" -j "${AMHIFI_BUILD_JOBS:-4}"
 mkdir -p "build/libs/$ABI"
 "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded "build/native-$ABI/libamhifi_usb.so" -o "build/libs/$ABI/libamhifi_usb.so"
done
# Compile API declarations only to a separate classpath, never into the runtime payload.
mkdir -p build/bridge/{stubs,classes,dex}
mapfile -t STUBS < <(find bridge/stubs -name '*.java' -type f | sort)
javac -parameters --release 8 -d build/bridge/stubs "${STUBS[@]}"
jar cf build/bridge/compile-only-api.jar -C build/bridge/stubs .
javac -parameters --release 8 -cp build/bridge/compile-only-api.jar -d build/bridge/classes bridge/src/cn/cxits/amenhancer/bridge/LegacyAudioSinkBridge.java
jar cf build/bridge/implementation.jar -C build/bridge/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --classpath build/bridge/compile-only-api.jar --output build/bridge/dex build/bridge/implementation.jar
cp build/bridge/dex/classes.dex app/src/main/assets/legacy-sink.dex
"$BT/aapt2" compile --dir app/src/main/res -o build/resources.zip
"$BT/aapt2" link -o build/resources.apk -I "$ANDROID" --manifest app/src/main/AndroidManifest.xml build/resources.zip -A app/src/main/assets --java build/generated
mapfile -t SOURCES < <(find app/src/main/java build/generated -name '*.java' -type f | sort)
javac -parameters --release 8 -cp "$ANDROID:$API:deps/hiddenapibypass-6.1.jar" -d build/classes "${SOURCES[@]}"
jar cf build/classes.jar -C build/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --classpath "$API" --output build/dex build/classes.jar deps/hiddenapibypass-6.1.jar
python3 - <<'INNER'
import shutil,zipfile
from pathlib import Path
shutil.copyfile('build/resources.apk','build/unsigned.apk')
with zipfile.ZipFile('build/unsigned.apk','a') as z:
 z.write('build/dex/classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
 for p in sorted(Path('build/libs').glob('*/*.so')):z.write(p,'lib/'+p.parent.name+'/'+p.name,compress_type=zipfile.ZIP_STORED)
INNER
# 16K-align all uncompressed entries; works with build-tools 34 and supports direct ZIP dlopen.
"$BT/zipalign" -f 16384 build/unsigned.apk build/aligned.apk
# Verify every launcher, round, adaptive and themed icon in the actual APK.
python3 tools/verify_icon_branding.py build/aligned.apk
if [[ "${AMHIFI_UNSIGNED_ONLY:-0}" == 1 ]]; then
 cp build/aligned.apk dist/am-enhancer-0.1.0-unsigned.apk
 "$BT/zipalign" -c 16384 dist/am-enhancer-0.1.0-unsigned.apk
 sha256sum dist/am-enhancer-0.1.0-unsigned.apk
 printf '\nCloud compilation complete: unsigned APK only; no signing key accessed.\n'
 exit 0
fi
mkdir -p signing
chmod 700 signing
if ! test -f signing/lab-development.jks; then
 keytool -genkeypair -keystore signing/lab-development.jks -storepass android -keypass android -alias hifi-lab -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=HiFi Lab Local Development,OU=Experimental" -noprompt
 chmod 600 signing/lab-development.jks
fi
"$BT/apksigner" sign --ks signing/lab-development.jks --ks-key-alias hifi-lab --ks-pass pass:android --key-pass pass:android --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out dist/am-enhancer-0.1.0.apk build/aligned.apk
"$BT/apksigner" verify --verbose --print-certs dist/am-enhancer-0.1.0.apk
"$BT/zipalign" -c 16384 dist/am-enhancer-0.1.0.apk
sha256sum dist/am-enhancer-0.1.0.apk
printf '\nBuilt the actual USB-backend module. USB hardware output still requires physical validation.\n'
