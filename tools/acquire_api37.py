from pathlib import Path
import json,urllib.request,hashlib,zipfile,time,shutil
R=Path('/home/canxin/Git/android_research/projects/applemusic-hifi-lsposed-v4');T=Path('/home/canxin/Git/android_research/tools/android-api37');T.mkdir(exist_ok=True)
URL='https://dl.google.com/android/repository/sys-img/android/x86_64-37.0_r06.zip';EXPECTED='8842a57a6b146423debb46c1496a9c0986aa1b9e';SIZE=907680404
p=T/'x86_64-37.0_r06.zip';deadline=time.monotonic()+360
if not p.exists():
 with urllib.request.urlopen(urllib.request.Request(URL,headers={'User-Agent':'AMEnhancer emulator compatibility check'}),timeout=30) as response, p.with_suffix('.zip.part').open('wb') as out:
  total=0
  while True:
   block=response.read(1024*1024)
   if not block:break
   out.write(block);total+=len(block)
   if time.monotonic()>deadline:raise TimeoutError('bounded emulator download deadline')
 p.with_suffix('.zip.part').rename(p)
assert p.stat().st_size==SIZE,'wrong image archive size'
with p.open('rb') as f:sha1=hashlib.file_digest(f,'sha1').hexdigest()
assert sha1==EXPECTED,'official repository checksum mismatch'
with zipfile.ZipFile(p) as z:
 for entry in z.infolist():
  target=(T/entry.filename).resolve();assert target.is_relative_to(T.resolve()),'unsafe ZIP path'
 z.extractall(T)
paths=list(T.rglob('source.properties'))
result={'url':URL,'archive':str(p),'bytes':SIZE,'sha1':sha1,'official_repository_checksum_verified':True,'system_properties':{str(x):x.read_text() for x in paths}}
(R/'evidence/API37_IMAGE_VERIFIED.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(result,ensure_ascii=False,indent=2),flush=True)
