#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
SDK="${ANDROID_SDK_ROOT:-/home/canxin/Programs/Android}"; BT="$SDK/build-tools/34.0.0"; ANDROID="$SDK/platforms/android-34/android.jar"
mkdir -p build/host-settings/{classes,dex}
javac --release 8 -cp "$ANDROID" -d build/host-settings/classes tests/host-settings/SettingsFixtureActivity.java tests/host-settings/MediaPlaybackService.java tests/host-settings/AudioProcessDeathActivity.java tests/visibility/VisibilityProbeActivity.java tests/visibility/SecondaryProbeActivity.java
jar cf build/host-settings/classes.jar -C build/host-settings/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --output build/host-settings/dex build/host-settings/classes.jar
"$BT/aapt2" link -o build/host-settings/resources.apk -I "$ANDROID" --manifest tests/host-settings/AndroidManifest.xml
python3 - <<'INNER'
import shutil,zipfile
shutil.copyfile('build/host-settings/resources.apk','build/host-settings/unsigned.apk')
with zipfile.ZipFile('build/host-settings/unsigned.apk','a',zipfile.ZIP_DEFLATED) as z:z.write('build/host-settings/dex/classes.dex','classes.dex')
INNER
"$BT/zipalign" -f 4 build/host-settings/unsigned.apk build/host-settings/aligned.apk
"$BT/apksigner" sign --ks signing/lab-development.jks --ks-key-alias hifi-lab --ks-pass pass:android --key-pass pass:android --out build/host-settings/host-settings-fixture.apk build/host-settings/aligned.apk
