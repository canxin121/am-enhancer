#!/usr/bin/env python3
"""Build identity is independent of the user-pinned Android/display version."""
from pathlib import Path
import hashlib,json,time,os,subprocess
r=Path(__file__).resolve().parents[1];digest=hashlib.sha256()
for root in ('app/src/main','native','bridge','third_party'):
 for path in sorted((r/root).rglob('*')):
  if not path.is_file() or path.name in ('build-info.json','legacy-sink.dex') or '.git' in path.parts:continue
  digest.update(path.relative_to(r).as_posix().encode()+b'\0');digest.update(path.read_bytes())
for name in ('build.sh','VERSION','release-policy.json'):
 digest.update(name.encode()+b'\0'+(r/name).read_bytes())
try:commit=subprocess.check_output(['git','rev-parse','HEAD'],cwd=r,text=True).strip()
except Exception:commit='unknown'
value={'schema':1,'buildId':digest.hexdigest(),'buildEpoch':int(os.environ.get('AMHIFI_BUILD_EPOCH',str(int(time.time())))),'sourceCommit':commit,'versionName':'0.1.0','versionCode':4008}
(r/'app/src/main/assets/build-info.json').write_text(json.dumps(value,separators=(',',':'))+'\n')
print('Build identity:',value['buildId'][:12],'; version remains 0.1.0 / 4008')
