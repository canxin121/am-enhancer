from pathlib import Path
from urllib.request import Request,urlopen
import concurrent.futures,hashlib,zipfile,json,shutil,time
root=Path('/home/canxin/Git/android_research/tools/emulator-api37');prefix=root/'emulator-linux_x64-16428233.part';archive=root/'emulator-linux_x64-16428233.zip';parts=root/'parts';parts.mkdir(exist_ok=True)
url='https://dl.google.com/android/repository/emulator-linux_x64-16428233.zip';size=349654171;expected='cd7362ea55dfb86a418958138dc396e74165dd01';base=prefix.stat().st_size if prefix.exists() else 0;chunk=4*1024*1024;deadline=time.monotonic()+360
if not archive.exists():
 def get(i):
  a=base+i*chunk;b=min(size,a+chunk)-1;p=parts/f'{a}-{b}'
  if p.exists() and p.stat().st_size==b-a+1:return
  for attempt in range(3):
   if time.monotonic()>deadline:raise TimeoutError('bounded tool download')
   try:
    with urlopen(Request(url,headers={'Range':f'bytes={a}-{b}','User-Agent':'AMEnhancer emulator compatibility validation'}),timeout=25) as r:
     assert r.status==206 and r.headers.get('Content-Range','').startswith(f'bytes {a}-{b}/')
     data=r.read(b-a+2)
    assert len(data)==b-a+1;p.write_bytes(data);return
   except Exception:
    if attempt==2:raise
 with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:list(pool.map(get,range((size-base+chunk-1)//chunk)))
 with archive.open('wb') as out:
  if prefix.exists():
   with prefix.open('rb') as src:shutil.copyfileobj(src,out,1024*1024)
  for i in range((size-base+chunk-1)//chunk):
   a=base+i*chunk;b=min(size,a+chunk)-1;out.write((parts/f'{a}-{b}').read_bytes())
assert archive.stat().st_size==size
with archive.open('rb') as f:assert hashlib.file_digest(f,'sha1').hexdigest()==expected,'Official checksum mismatch'
with zipfile.ZipFile(archive) as z:
 for i in z.infolist():
  p=(root/i.filename).resolve();assert p.is_relative_to(root.resolve());z.extract(i,root)
  if (i.external_attr>>16)&0o111:p.chmod(p.stat().st_mode|0o755)
result={'version':'37.2.12','url':url,'archive':str(archive),'sha1':expected,'official_checksum_verified':True,'separate_tool_install':True}
Path('/home/canxin/Git/android_research/projects/applemusic-hifi-lsposed-v4/evidence/API37_EMULATOR_VERIFIED.json').write_text(json.dumps(result,indent=2)+'\n');print(json.dumps(result,indent=2),flush=True)
