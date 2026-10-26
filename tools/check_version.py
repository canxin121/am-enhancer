#!/usr/bin/env python3
from pathlib import Path
import json,re
r=Path(__file__).resolve().parents[1];policy=json.loads((r/'release-policy.json').read_text())
assert policy['locked'] and policy['versionName']=='0.1.0' and policy['versionCode']==4008
assert (r/'VERSION').read_text().strip()==policy['versionName']
m=(r/'app/src/main/AndroidManifest.xml').read_text();c=(r/'app/src/main/java/org/research/amhifi/Compatibility.java').read_text()
assert 'versionName="0.1.0"' in m and 'versionCode="4008"' in m
assert 'VERSION="0.1.0"' in c and 'MODULE_VERSION_CODE=4008' in c
print('Version policy: 0.1.0 / 4008 locked; no automatic increments')
