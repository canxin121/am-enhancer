#!/usr/bin/env python3
import struct,zipfile,json,re,hashlib,subprocess
from pathlib import Path
BASE=Path('/home/canxin/Git/android_research');R=Path(__file__).resolve().parents[1];BT=Path('/home/canxin/Programs/Android/build-tools/34.0.0')
TARGETS=['Lcom/google/android/exoplayer2/audio/AudioSink;','Lcom/apple/android/music/playback/renderer/SVAudioRendererV2;','Lcom/google/android/exoplayer2/PlaybackParameters;','Lcom/apple/android/music/playback/player/VocalAttenuationStateProvider;','Lcom/google/android/exoplayer2/audio/AudioSink$ConfigurationException;','Lcom/google/android/exoplayer2/audio/AudioSink$WriteException;']
def dex(data):
 def u32(p):return struct.unpack_from('<I',data,p)[0]
 def leb(p):
  n=0;shift=0
  while True:
   v=data[p];p+=1;n|=(v&127)<<shift
   if not v&128:return n,p
   shift+=7
   if shift>35:raise ValueError('bad leb128')
 strings=[]
 for k in range(u32(56)):
  pos=u32(u32(60)+k*4);_,pos=leb(pos);end=data.index(0,pos);strings.append(data[pos:end].decode('utf-8','replace'))
 types=[strings[u32(u32(68)+k*4)] for k in range(u32(64))]
 protos=[]
 for k in range(u32(72)):
  p=u32(76)+k*12;ret=types[u32(p+4)];q=u32(p+8);args=[] if not q else [types[struct.unpack_from('<H',data,q+4+i*2)[0]] for i in range(u32(q))];protos.append('('+''.join(args)+')'+ret)
 methods=[]
 for k in range(u32(88)):
  cls,proto,name=struct.unpack_from('<HHI',data,u32(92)+8*k);methods.append((types[cls],strings[name],protos[proto]))
 fields=[]
 for k in range(u32(80)):
  cls,typ,name=struct.unpack_from('<HHI',data,u32(84)+8*k);fields.append((types[cls],strings[name],types[typ]))
 found={}
 for k in range(u32(96)):
  p=u32(100)+32*k;typ=types[u32(p)]
  if typ not in TARGETS:continue
  pos=u32(p+24);entry={'fields':{},'methods':[]}
  if pos:
   ns,pos=leb(pos);ni,pos=leb(pos);nd,pos=leb(pos);nv,pos=leb(pos)
   for count in [ns,ni]:
    idx=0
    for _ in range(count):
     delta,pos=leb(pos);access,pos=leb(pos);idx+=delta;_,name,t=fields[idx];entry['fields'][name]=t
   for count in [nd,nv]:
    idx=0
    for _ in range(count):
     delta,pos=leb(pos);access,pos=leb(pos);code,pos=leb(pos);idx+=delta;_,name,proto=methods[idx];entry['methods'].append(name+proto)
  entry['methods'].sort();found[typ]=entry
 return found
reports=[]
for path in [BASE/'apks/apple-music-xiaomi.apk',BASE/'apks/apple-versions/apple-music-5.1.1.apk',BASE/'apks/apple-versions/apple-music-4.9.7.apk',BASE/'apks/apple-versions/apple-music-6.5.3.apk']:
 cert=subprocess.check_output([str(BT/'apksigner'),'verify','--print-certs',str(path)],text=True)
 assert '88ba590ec2e1ea33c4458daf59489faee2cef297a9b4071e18cf82ef531100aa' in cert
 badging=subprocess.check_output([str(BT/'aapt'),'dump','badging',str(path)],text=True);code=int(re.search("versionCode='(\\d+)'",badging).group(1));version=re.search("versionName='([^']+)'",badging).group(1)
 found={}
 with zipfile.ZipFile(path) as z:
  for name in z.namelist():
   if re.fullmatch(r'classes\d*\.dex',name):found.update(dex(z.read(name)))
 iface=found.get(TARGETS[0],{});renderer=found.get(TARGETS[1],{});fp=hashlib.sha256(json.dumps(iface.get('methods',[]),sort_keys=True).encode()).hexdigest()
 report={'path':str(path),'version':version,'versionCode':code,'bytes':path.stat().st_size,'sha256':hashlib.file_digest(path.open('rb'),'sha256').hexdigest(),'signature_matches_baseline':True,'interface_fingerprint':fp,'classes':found,'runtime_usb_tested':False}
 reports.append(report);print(version,code,'declared interface methods',len(iface.get('methods',[])),'fingerprint',fp[:16],'renderer_fields',{k:renderer.get('fields',{}).get(k) for k in ['audioSink','isSoundCheckEnabled','inputFormat','vocalAttenuationStateProvider']})
ref=reports[0]['classes'];checks=[]
for q in reports:
 cls=q['classes'];ok=cls.get(TARGETS[0],{}).get('methods')==ref.get(TARGETS[0],{}).get('methods')
 for k in ['audioSink','isSoundCheckEnabled','inputFormat','vocalAttenuationStateProvider']:ok=ok and cls.get(TARGETS[1],{}).get('fields',{}).get(k)==ref.get(TARGETS[1],{}).get('fields',{}).get(k)
 for k in TARGETS[2:]:ok=ok and cls.get(k)==ref.get(k)
 q['strict_structure_matches_baseline']=bool(ok);checks.append((q['version'],q['versionCode'],bool(ok)))
(R/'evidence/MULTIVERSION_STATIC.json').write_text(json.dumps(reports,ensure_ascii=False,indent=2)+'\n');print('STRICT CHECKS',checks)
