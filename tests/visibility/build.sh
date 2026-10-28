#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
SDK="${ANDROID_SDK_ROOT:-/home/canxin/Programs/Android}";BT="$SDK/build-tools/34.0.0";ANDROID="$SDK/platforms/android-34/android.jar"
mkdir -p build/visibility/{classes,dex}
if ! test -f build/visibility/test-only.jks; then keytool -genkeypair -keystore build/visibility/test-only.jks -storepass test-only -keypass test-only -alias fixture -keyalg RSA -keysize 2048 -validity 30 -dname 'CN=NO QUERIES VISIBILITY TEST - NOT APPLE' -noprompt; fi
javac --release 8 -cp "$ANDROID" -d build/visibility/classes tests/visibility/*.java
jar cf build/visibility/classes.jar -C build/visibility/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --output build/visibility/dex build/visibility/classes.jar
for ROLE in host unrelated; do
 export ROLE
 python3 - <<'INNER'
import os
from pathlib import Path
role=os.environ['ROLE'];pkg='com.apple.android.music' if role=='host' else 'cn.cxits.amenhancer.unrelated'
Path('build/visibility/'+role+'.xml').write_text(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}" android:versionCode="1599" android:versionName="6.5.3"><uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34"/><application android:label="NO QUERIES TEST - NOT APPLE" android:allowBackup="false" android:theme="@android:style/Theme.Material.Light.NoActionBar"><activity android:name="cn.cxits.amenhancer.visibilitytest.VisibilityProbeActivity" android:exported="true"/><activity android:name="cn.cxits.amenhancer.visibilitytest.SecondaryProbeActivity" android:process=":secondary" android:exported="true"/></application></manifest>')
INNER
 "$BT/aapt2" link -o "build/visibility/$ROLE-resources.apk" -I "$ANDROID" --manifest "build/visibility/$ROLE.xml"
 python3 - <<'INNER'
import os,shutil,zipfile
role=os.environ['ROLE'];dst='build/visibility/'+role+'-unsigned.apk';shutil.copyfile('build/visibility/'+role+'-resources.apk',dst)
with zipfile.ZipFile(dst,'a',zipfile.ZIP_DEFLATED) as z:z.write('build/visibility/dex/classes.dex','classes.dex')
INNER
 "$BT/zipalign" -f 4 "build/visibility/$ROLE-unsigned.apk" "build/visibility/$ROLE-aligned.apk"
 "$BT/apksigner" sign --ks build/visibility/test-only.jks --ks-key-alias fixture --ks-pass pass:test-only --key-pass pass:test-only --out "build/visibility/$ROLE.apk" "build/visibility/$ROLE-aligned.apk"
done
