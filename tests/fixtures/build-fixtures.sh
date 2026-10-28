#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
SDK="${ANDROID_SDK_ROOT:-/home/canxin/Programs/Android}"; BT="$SDK/build-tools/34.0.0"; ANDROID="$SDK/platforms/android-34/android.jar"
mkdir -p build/fixtures/{classes,dex}
if ! test -f build/fixtures/test-only.jks; then
 keytool -genkeypair -keystore build/fixtures/test-only.jks -storepass fixture-pass -keypass fixture-pass -alias fixture -keyalg RSA -keysize 2048 -validity 30 -dname 'CN=AMEnhancer TEST FIXTURE NOT APPLE' -noprompt
fi
javac -parameters --release 8 -cp "$ANDROID" -d build/fixtures/classes tests/fixtures/PermissionProbe.java
jar cf build/fixtures/classes.jar -C build/fixtures/classes .
"$BT/d8" --min-api 30 --lib "$ANDROID" --output build/fixtures/dex build/fixtures/classes.jar
for NAME in host-known host-unknown unrelated; do
 export NAME
 python3 - <<'INNER'
from pathlib import Path
import os
name=os.environ['NAME'];pkg='cn.cxits.amenhancer.unrelated' if name=='unrelated' else 'com.apple.android.music'
version='9.9.9' if name=='host-unknown' else '6.5.2';code='888888' if name=='host-unknown' else '777777'
Path('build/fixtures/'+name+'.xml').write_text(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}" android:versionCode="{code}" android:versionName="{version}"><uses-sdk android:minSdkVersion="30" android:targetSdkVersion="34"/><queries><provider android:authorities="cn.cxits.amenhancer.config"/></queries><application android:label="TEST FIXTURE - NOT APPLE" android:allowBackup="false"><activity android:name="cn.cxits.amenhancer.fixture.PermissionProbe" android:exported="true"/></application></manifest>')
INNER
 "$BT/aapt2" link -o "build/fixtures/$NAME-resources.apk" -I "$ANDROID" --manifest "build/fixtures/$NAME.xml"
 python3 - <<'INNER'
from pathlib import Path
import os,shutil,zipfile
name=os.environ['NAME'];dst='build/fixtures/'+name+'-unsigned.apk';shutil.copyfile('build/fixtures/'+name+'-resources.apk',dst)
with zipfile.ZipFile(dst,'a',zipfile.ZIP_DEFLATED) as z:z.write('build/fixtures/dex/classes.dex','classes.dex')
INNER
 "$BT/zipalign" -f 4 "build/fixtures/$NAME-unsigned.apk" "build/fixtures/$NAME-aligned.apk"
 "$BT/apksigner" sign --ks build/fixtures/test-only.jks --ks-key-alias fixture --ks-pass pass:fixture-pass --key-pass pass:fixture-pass --out "build/fixtures/$NAME.apk" "build/fixtures/$NAME-aligned.apk"
done
