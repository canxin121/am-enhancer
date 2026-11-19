#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
python3 tools/check_version.py
python3 tools/bootstrap-platform-audio.py
source tools/android-build-env.sh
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
python3 tools/verify_sha256.py --check deps/SHA256SUMS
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
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/SystemGainEnvelope.java app/src/main/java/cn/cxits/amenhancer/UsbFocusCoexistence.java tests/UsbFocusCoexistenceTests.java
java -cp build/test-java cn.cxits.amenhancer.UsbFocusCoexistenceTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/PcmOutputPolicy.java tests/PcmOutputPolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.PcmOutputPolicyTests
javac -parameters --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/LogPrivacy.java tests/LogPrivacyTests.java
java -cp build/test-java cn.cxits.amenhancer.LogPrivacyTests
javac -parameters --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/Compatibility.java tests/CompatibilityTests.java
java -cp build/test-java cn.cxits.amenhancer.CompatibilityTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/NativeSettingsOpenPolicy.java tests/NativeSettingsOpenPolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.NativeSettingsOpenPolicyTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/RendererCompatibility.java tests/RendererCompatibilityTests.java
java -cp build/test-java cn.cxits.amenhancer.RendererCompatibilityTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguagePolicy.java tests/ContentLanguagePolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguagePolicyTests
bash tools/test_content_language_trace.sh
python3 tests/test_content_capture.py
python3 tests/test_content_provider_capture.py
python3 tests/test_content_performance_capture.py
python3 tests/test_content_performance_runtime.py
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageCache.java tests/ContentLanguageCacheTests.java tests/ContentLanguagePipelineTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageCacheTests
java -cp build/test-java cn.cxits.amenhancer.ContentLanguagePipelineTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageFieldResolver.java tests/ContentLanguageFieldResolverTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageFieldResolverTests
javac --release 8 -cp build/test-java -d build/test-java tests/ContentLanguageAlbumEditorialTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageAlbumEditorialTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageLyricsCache.java tests/ContentLanguageFailureIsolationTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageFailureIsolationTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageVisibleQueue.java tests/ContentLanguageVisibleQueueTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageVisibleQueueTests
javac --release 8 -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageAdbDiagnostics.java tests/ContentLanguageAdbDiagnosticsTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageAdbDiagnosticsTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageSourcePolicy.java tests/ContentLanguageSourcePolicyTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageSourcePolicyTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageCollectionProof.java tests/ContentLanguageCollectionProofTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageCollectionProofTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageSelection.java tests/ContentLanguageSelectionTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageSelectionTests
javac --release 8 -cp build/test-java -d build/test-java app/src/main/java/cn/cxits/amenhancer/ContentLanguageMetadataProvenance.java tests/ContentLanguageMetadataProvenanceTests.java
java -cp build/test-java cn.cxits.amenhancer.ContentLanguageMetadataProvenanceTests
# Production hook/coordinator code exercised against synthetic host contracts; no device is started.
python3 tests/test_content_request_fixtures.py
python3 tests/test_content_http_concurrency_fixtures.py
python3 tests/test_content_editorial_recovery_fixtures.py
python3 tests/test_content_editorial_recovery_diagnostics_fixtures.py
python3 tests/test_content_editorial_offline_null_fixtures.py
python3 tests/test_content_preferences_fixtures.py
python3 tests/test_content_unified_configuration.py
python3 tests/test_content_display_fixtures.py
python3 tests/test_content_artist_origin_fixtures.py
python3 tests/test_content_render_fixtures.py
python3 tests/test_content_library_display_fixtures.py
python3 tests/test_content_header_fixtures.py
python3 tests/test_content_album_toolbar_fixtures.py
python3 tests/test_content_biography_fixtures.py
python3 tests/test_content_album_editorial_fixtures.py
python3 tests/test_content_metadata_fixtures.py
python3 tests/test_content_queue_display_fixtures.py
python3 tests/test_content_visible_rows_fixtures.py
python3 tests/test_content_library_rows_fixtures.py
python3 tests/test_content_inventory_fixtures.py
python3 tests/test_module_access_fixtures.py
python3 tests/test_host_access_regrant_fixtures.py
python3 tests/test_host_cold_activity_fixtures.py
python3 tests/test_content_lyrics_fixtures.py
python3 tests/test_content_lyrics_layout_fixtures.py
python3 tests/test_content_lyrics_feedback.py "$ANDROID"
python3 tests/test_apple_music_700_abi.py
python3 tests/test_apple_music_700_settings_fixtures.py
python3 tests/test_apple_music_700_catalog_fixtures.py
python3 tests/test_apple_music_700_lyrics_fixtures.py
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
 "$AMHIFI_LLVM_STRIP" --strip-unneeded "build/native-$ABI/libamhifi_usb.so" -o "build/libs/$ABI/libamhifi_usb.so"
done
# Compile API declarations only to a separate classpath, never into the runtime payload.
mkdir -p build/bridge/{stubs,classes,dex}
STUBS=()
while IFS= read -r source; do STUBS+=("$source"); done < <(find bridge/stubs -name '*.java' -type f | sort)
javac -parameters --release 8 -d build/bridge/stubs "${STUBS[@]}"
jar cf build/bridge/compile-only-api.jar -C build/bridge/stubs .
javac -parameters --release 8 -cp build/bridge/compile-only-api.jar -d build/bridge/classes bridge/src/cn/cxits/amenhancer/bridge/LegacyAudioSinkBridge.java
jar cf build/bridge/implementation.jar -C build/bridge/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --classpath build/bridge/compile-only-api.jar --output build/bridge/dex build/bridge/implementation.jar
cp build/bridge/dex/classes.dex app/src/main/assets/legacy-sink.dex
"$BT/aapt2" compile --dir app/src/main/res -o build/resources.zip
"$BT/aapt2" link -o build/resources.apk -I "$ANDROID" --manifest app/src/main/AndroidManifest.xml build/resources.zip -A app/src/main/assets --java build/generated
SOURCES=()
while IFS= read -r source; do SOURCES+=("$source"); done < <(find app/src/main/java build/generated -name '*.java' -type f | sort)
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
 python3 tools/verify_sha256.py dist/am-enhancer-0.1.0-unsigned.apk
 printf '\nCompilation complete: unsigned APK only; no signing key accessed.\n'
 exit 0
fi
mkdir -p signing
chmod 700 signing
# The existing developer key was checked before building; never create a new signer implicitly.
"$BT/apksigner" sign --ks signing/lab-development.jks --ks-key-alias hifi-lab --ks-pass pass:android --key-pass pass:android --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out dist/am-enhancer-0.1.0.apk build/aligned.apk
"$BT/apksigner" verify --verbose --print-certs dist/am-enhancer-0.1.0.apk
"$BT/zipalign" -c 16384 dist/am-enhancer-0.1.0.apk
python3 tools/verify_sha256.py dist/am-enhancer-0.1.0.apk
printf '\nBuilt the actual USB-backend module. USB hardware output still requires physical validation.\n'
