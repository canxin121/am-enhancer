#!/usr/bin/env python3
from pathlib import Path
import json,re
r=Path(__file__).resolve().parents[1];policy=json.loads((r/'release-policy.json').read_text())
assert policy['locked'] and policy['versionName']=='0.1.1' and policy['versionCode']==4009
assert (r/'VERSION').read_text().strip()==policy['versionName']
m=(r/'app/src/main/AndroidManifest.xml').read_text();c=(r/'app/src/main/java/cn/cxits/amenhancer/Compatibility.java').read_text()
assert 'versionName="0.1.1"' in m and 'versionCode="4009"' in m
assert 'VERSION="0.1.1"' in c and 'MODULE_VERSION_CODE=4009' in c
print('Version policy: 0.1.1 / 4009 locked; no automatic increments')
