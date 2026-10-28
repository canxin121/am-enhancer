#!/usr/bin/env python3
"""Exercise logging controls and the real Android document picker on a clean emulator only."""
from pathlib import Path
import os,subprocess,time,xml.etree.ElementTree as ET,re,json,zipfile,hashlib
R=Path(__file__).resolve().parents[1];OUT=R/'evidence/diagnostic-ui';OUT.mkdir(parents=True,exist_ok=True);SERIAL=os.environ.get('AMHIFI_TEST_SERIAL','emulator-5594');ADB=['adb','-s',SERIAL];checks=[]
def run(*args,timeout=25):return subprocess.check_output(ADB+list(args),text=True,stderr=subprocess.STDOUT,timeout=timeout)
def tree():
 run('shell','uiautomator','dump','/sdcard/amhifi-diag.xml');t=ET.fromstring(run('shell','cat','/sdcard/amhifi-diag.xml'))
 if any(n.get('text')=='Viewing full screen' for n in t.iter('node')):
  n=next((n for n in t.iter('node') if n.get('text')=='Got it'),None)
  if n is not None:tapnode(n);return tree()
 return t
def tapnode(n):
 x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')));run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));time.sleep(.5)
def tap(label):
 for i in range(9):
  t=tree();n=next((n for n in t.iter('node') if n.get('text')==label or n.get('content-desc')==label),None)
  if n is not None:tapnode(n);return
  run('shell','input','swipe','540','1800','540','720','280');time.sleep(.25)
 raise AssertionError('Missing UI control: '+label)
def save(name,required=()):
 t=tree();visible=[n.get('text') or n.get('content-desc') for n in t.iter('node')]
 for item in required:assert item in visible,(name,item,visible)
 (OUT/(name+'.xml')).write_text(ET.tostring(t,encoding='unicode'))
 with (OUT/(name+'.png')).open('wb') as f:subprocess.run(ADB+['exec-out','screencap','-p'],stdout=f,check=True,timeout=15)
 checks.append({'name':name,'passed':True})
assert run('shell','getprop','ro.kernel.qemu').strip()=='1','Refuse a real phone'
run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(1);tap('设置')
for attempt in range(7):
 current=tree();switch=next((n for n in current.iter('node') if n.get('content-desc')=='详细日志15分钟'),None)
 if switch is not None:break
 run('shell','input','swipe','540','1800','540','720','280')
assert switch is not None,'Detailed logging switch missing'
if switch.get('checked')!='true':tapnode(switch)
assert next(n for n in tree().iter('node') if n.get('content-desc')=='详细日志15分钟').get('checked')=='true'
save('detailed-logging-enabled',['详细记录 15 分钟'])
tap('查看近期日志');save('recent-events-dialog',['近期本地事件','关闭']);tap('关闭')
tap('导出完整日志包（ZIP）');save('export-consent',['导出本地诊断包','选择保存位置']);tap('选择保存位置');save('document-picker')
t=tree();edits=[n for n in t.iter('node') if n.get('class')=='android.widget.EditText'];assert edits,'No save-file name in document picker'
filename=edits[0].get('text','');assert filename.startswith('AMEnhancer-0.3.4-rc6-') and filename.endswith('.zip'),filename
button=next((n for n in t.iter('node') if n.get('resource-id','').endswith('/button1') and n.get('enabled')=='true'),None)
if button is None:button=next((n for n in t.iter('node') if n.get('text') in ('SAVE','Save','保存')),None)
assert button is not None,'No document picker save action';tapnode(button)
# Wait only for the known on-device export to become nonempty; no asynchronous work is promised.
path=None
for i in range(12):
 paths=run('shell','find','/sdcard/Download','-maxdepth','2','-type','f','-name',filename).strip().splitlines()
 if paths:
  size=run('shell','stat','-c','%s',paths[0]).strip()
  if size.isdigit() and int(size)>100:path=paths[0];break
 time.sleep(.5)
assert path,'SAF did not create the selected ZIP in emulator Downloads'
local=OUT/'actual-saf-export.zip';run('pull',path,str(local));
with zipfile.ZipFile(local) as z:
 assert z.testzip() is None
 for name in ('summary.txt','state.json','first_error.json','environment.json','manifest.json','README.txt'):assert name in z.namelist()
 manifest=json.loads(z.read('manifest.json'))
 for item in manifest['entries']:assert hashlib.sha256(z.read(item['name'])).hexdigest()==item['sha256']
 assert json.loads(z.read('environment.json'))['android_api']==int(run('shell','getprop','ro.build.version.sdk').strip())
checks.append({'name':'actual_saf_zip_saved_and_manifest_verified','passed':True,'bytes':local.stat().st_size})
run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');tap('设置');tap('清除历史日志');save('clear-history-confirmation',['清除本地历史日志？','取消']);tap('取消')
# Restore normal logging; preserve first-error state and user-selected data (this is a synthetic emulator).
t=tree();switch=next((n for n in t.iter('node') if n.get('content-desc')=='详细日志15分钟'),None)
if switch is not None and switch.get('checked')=='true':tapnode(switch)
(OUT/'DIAGNOSTIC_UI_TESTS.json').write_text(json.dumps({'api':int(run('shell','getprop','ro.build.version.sdk').strip()),'checks':checks,'broad_storage_permission_used':False,'exported_file':str(local),'physical_usb_tested':False},ensure_ascii=False,indent=2)+'\n')
print(json.dumps(checks,ensure_ascii=False,indent=2));print('DIAGNOSTIC_UI_SCENARIOS_PASSED='+str(len(checks)))
