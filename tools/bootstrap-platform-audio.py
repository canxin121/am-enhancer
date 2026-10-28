#!/usr/bin/env python3
from pathlib import Path
from urllib.request import Request,urlopen
import hashlib,io,zipfile,json
r=Path(__file__).resolve().parents[1];meta=json.loads((r/'third_party/AndroidHiddenApiBypass/ORIGIN.json').read_text());jar=r/'deps/hiddenapibypass-6.1.jar'
if jar.exists() and hashlib.sha256(jar.read_bytes()).hexdigest()==meta['runtime_jar_sha256']:print('Platform audio compatibility dependency verified')
else:
 artifact=meta['hiddenapibypass-6.1.aar']
 with urlopen(Request(artifact['url'],headers={'User-Agent':'AMEnhancer-build'}),timeout=30) as f:data=f.read()
 assert hashlib.sha256(data).hexdigest()==artifact['sha256'],'Dependency checksum mismatch'
 with zipfile.ZipFile(io.BytesIO(data)) as z:content=z.read('classes.jar')
 assert hashlib.sha256(content).hexdigest()==meta['runtime_jar_sha256'];jar.parent.mkdir(exist_ok=True);jar.write_bytes(content);print('Pinned platform audio compatibility dependency acquired')
