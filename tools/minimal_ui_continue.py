#!/usr/bin/env python3
"""Continue bounded UI checks; prior screenshots/trees are validated, not silently counted."""
from pathlib import Path
import os,subprocess,time,xml.etree.ElementTree as E,re,json,hashlib
R=Path(__file__).resolve().parents[1];OUT=R/'evidence/minimal-ui';ADB=['adb','-s','emulator-5598'];checks=[]
def run(*args,timeout=30):return subprocess.check_output(ADB+list(args),text=True,stderr=subprocess.STDOUT,timeout=timeout)
def tree():
 run('shell','uiautomator','dump','/sdcard/amhifi-minimal.xml');return E.fromstring(run('shell','cat','/sdcard/amhifi-minimal.xml'))
def press(n):
 a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')));run('shell','input','tap',str((a+c)//2),str((b+d)//2));time.sleep(.4)
def tap(label):
 for _ in range(5):
  t=tree();n=next((n for n in t.iter('node') if n.get('text')==label or n.get('content-desc')==label),None)
  if n is not None:press(n);return
  outer=next(t.iter('node'));x1,y1,x2,y2=map(int,re.findall(r'\d+',outer.get('bounds')));run('shell','input','swipe',str((x1+x2)//2),str(y1+int((y2-y1)*.85)),str((x1+x2)//2),str(y1+int((y2-y1)*.25)),'250')
 raise AssertionError(label)
def save(name,required):
 t=tree();texts=[n.get('text') for n in t.iter('node')];assert all(x in texts for x in required),(name,texts)
 (OUT/(name+'.xml')).write_text(E.tostring(t,encoding='unicode'))
 with (OUT/(name+'.png')).open('wb') as f:subprocess.run(ADB+['exec-out','screencap','-p'],stdout=f,check=True,timeout=15)
 checks.append({'name':name,'passed':True})
 assert run('shell','pidof','cn.cxits.amenhancer').strip()
 priorSave()
def priorSave():
 (OUT/'MINIMAL_UI_TESTS.json').write_text(json.dumps({'api':36,'checks':checks,'apk_sha256':hashlib.sha256((R/'dist/am-enhancer-0.3.5-rc7.apk').read_bytes()).hexdigest(),'physical_dac_used':False},ensure_ascii=False,indent=2)+'\n')
assert run('shell','getprop','ro.kernel.qemu').strip()=='1'
prior={'home-light':['AM Enhancer','未连接','连接','导出日志'],'empty-device-refresh':['未检测到设备'],'compact-menu':['日志选项','外观'],'missing-host':['未安装 Apple Music'],'home-dark':['AM Enhancer','导出日志'],'compatibility-dialog':['尝试未验证版本'],'log-menu':['查看近期日志'],'recent-events':['近期日志'],'export-consent':['选择保存位置'],'save-picker':[],'clear-logs-confirm':['清除历史日志？'],'about':['AM Enhancer 0.3.5-rc7']}
for name,required in prior.items():
 t=E.parse(OUT/(name+'.xml'));texts=[n.get('text') for n in t.iter('node')];assert all(x in texts for x in required),name;assert (OUT/(name+'.png')).stat().st_size>1000;checks.append({'name':name,'passed':True,'saved_evidence_rechecked':True})
import zipfile
with zipfile.ZipFile(OUT/'actual-minimal-ui-export.zip') as z:
 assert z.testzip() is None
 for item in json.loads(z.read('manifest.json'))['entries']:assert hashlib.sha256(z.read(item['name'])).hexdigest()==item['sha256']
checks.append({'name':'actual_zip_export_and_integrity','passed':True})
priorSave()
try:
 run('shell','settings','put','system','font_scale','1.5');run('shell','am','force-stop','cn.cxits.amenhancer');run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(2)
 save('home-large-text',['AM Enhancer','未检测到设备','连接','导出日志'])
 run('shell','settings','put','system','font_scale','1.0');run('shell','am','force-stop','cn.cxits.amenhancer');run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity')
 result=run('shell','am','instrument','-w','cn.cxits.amenhancer.tests/.FaultUiFixture');assert 'FAULT_UI_FIXTURE_OK' in result,result
 run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(2);save('fault-inline',['输出已暂停','查看原因','停止并释放'])
 tap('查看原因');save('fault-detail',['输出错误','关闭']);tap('关闭');tap('停止并释放');save('stop-confirm',['停止 USB 输出？','停止并释放']);tap('停止并释放');time.sleep(2.1);save('fault-cleared',['未连接','连接'])
 run('shell','settings','put','system','accelerometer_rotation','0');run('shell','settings','put','system','user_rotation','1');time.sleep(1)
 save('landscape',['AM Enhancer','USB 设备']);tap('导出日志');save('landscape-export',['导出日志','选择保存位置']);tap('取消')
finally:
 run('shell','settings','put','system','font_scale','1.0');run('shell','settings','put','system','user_rotation','0');run('shell','settings','put','system','accelerometer_rotation','1');priorSave()
print('MINIMAL_UI_CHECKS_PASSED='+str(len(checks)));print(json.dumps(checks,ensure_ascii=False,indent=2))
