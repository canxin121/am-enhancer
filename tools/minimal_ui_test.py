#!/usr/bin/env python3
"""Real interaction checks for the one-page UI. Uses only the dedicated empty emulator."""
from pathlib import Path
import os,subprocess,time,xml.etree.ElementTree as E,re,json,zipfile,hashlib
R=Path(__file__).resolve().parents[1];OUT=R/'evidence/minimal-ui';OUT.mkdir(parents=True,exist_ok=True)
ADB=['adb','-s',os.environ.get('AMHIFI_TEST_SERIAL','emulator-5598')];checks=[]
def run(*args,timeout=30):return subprocess.check_output(ADB+list(args),text=True,stderr=subprocess.STDOUT,timeout=timeout)
def nodes():
 run('shell','uiautomator','dump','/sdcard/amhifi-minimal.xml');tree=E.fromstring(run('shell','cat','/sdcard/amhifi-minimal.xml'))
 if any(n.get('text')=='Viewing full screen' for n in tree.iter('node')):
  hint=next((n for n in tree.iter('node') if n.get('text')=='Got it'),None)
  if hint is not None:press(hint);return nodes()
 return tree
def press(node):
 x1,y1,x2,y2=map(int,re.findall(r'\d+',node.get('bounds')));run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));time.sleep(.45)
def tap(text):
 for _ in range(6):
  tree=nodes();node=next((n for n in tree.iter('node') if n.get('text')==text or n.get('content-desc')==text),None)
  if node is not None:press(node);return
  run('shell','input','swipe','540','1800','540','650','250');time.sleep(.2)
 raise AssertionError('Control not found: '+text)
def screenshot(name,required=(),forbidden=()):
 tree=nodes();texts=[n.get('text') for n in tree.iter('node') if n.get('text')]
 for text in required:assert text in texts,(name,text,texts)
 for text in forbidden:assert text not in texts,(name,'forbidden',text)
 (OUT/(name+'.xml')).write_text(E.tostring(tree,encoding='unicode'))
 with (OUT/(name+'.png')).open('wb') as f:subprocess.run(ADB+['exec-out','screencap','-p'],stdout=f,check=True,timeout=15)
 assert run('shell','pidof','cn.cxits.amenhancer').strip(),'App exited'
 checks.append({'name':name,'passed':True})
 return tree
def more(item):tap('更多选项');tap(item)
assert run('shell','getprop','ro.kernel.qemu').strip()=='1','Refuse real device'
font=run('shell','settings','get','system','font_scale').strip()
rotation=run('shell','settings','get','system','user_rotation').strip()
auto=run('shell','settings','get','system','accelerometer_rotation').strip()
try:
 run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(1)
 more('外观');tap('浅色')
 t=screenshot('home-light',['AM Enhancer','USB 设备','未检测到设备','状态','未连接','连接','导出日志'],['概览','设置','设备','原样输出，\n专注聆听。','USB EXCLUSIVE'])
 primary=next(n for n in t.iter('node') if n.get('text')=='连接');assert primary.get('enabled')=='false','No DAC must not enable connection'
 assert len([n for n in t.iter('node') if n.get('class')=='android.widget.Button'])==2,'Home contains unexpected visible action buttons'
 tap('选择 USB 设备');screenshot('empty-device-refresh',['未检测到设备','未连接'])
 tap('更多选项');screenshot('compact-menu',['打开 Apple Music','日志选项','外观','版本兼容']);tap('打开 Apple Music');screenshot('missing-host',['未安装 Apple Music']);tap('知道了')
 more('外观');tap('深色');screenshot('home-dark',['AM Enhancer','未连接','导出日志'])
 more('版本兼容');screenshot('compatibility-dialog',['版本兼容','尝试未验证版本','保存']);tap('取消')
 more('日志选项');screenshot('log-menu',['日志选项','查看近期日志','复制诊断摘要']);
 tree=nodes();item='关闭详细记录' if any(n.get('text')=='关闭详细记录' for n in tree.iter('node')) else '详细记录 15 分钟';tap(item)
 more('日志选项');tap('查看近期日志');screenshot('recent-events',['近期日志','关闭']);tap('关闭')
 tap('导出日志');screenshot('export-consent',['导出日志','选择保存位置']);tap('选择保存位置');tree=screenshot('save-picker')
 edit=next((n for n in tree.iter('node') if n.get('class')=='android.widget.EditText'),None);assert edit is not None,'Missing document name';name=edit.get('text','');assert name.startswith('AMEnhancer-0.3.5-rc7-') and name.endswith('.zip'),name
 save=next((n for n in tree.iter('node') if n.get('resource-id','').endswith('/button1') and n.get('enabled')=='true'),None)
 if save is None:save=next((n for n in tree.iter('node') if n.get('text') in ('SAVE','Save','保存')),None)
 assert save is not None;press(save)
 remote=None
 for _ in range(12):
  found=run('shell','find','/sdcard/Download','-maxdepth','2','-type','f','-name',name).strip().splitlines()
  if found and int(run('shell','stat','-c','%s',found[0]).strip())>100:remote=found[0];break
  time.sleep(.4)
 assert remote is not None,'ZIP was not saved by SAF'
 archive=OUT/'actual-minimal-ui-export.zip';run('pull',remote,str(archive))
 with zipfile.ZipFile(archive) as z:
  assert z.testzip() is None
  for item in json.loads(z.read('manifest.json'))['entries']:assert hashlib.sha256(z.read(item['name'])).hexdigest()==item['sha256']
 checks.append({'name':'actual_zip_export_and_integrity','passed':True,'bytes':archive.stat().st_size})
 run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');more('日志选项');tap('清除历史日志');screenshot('clear-logs-confirm',['清除历史日志？','取消']);tap('取消')
 more('关于');screenshot('about',['AM Enhancer 0.3.5-rc7','开源许可']);tap('关闭')
 run('shell','settings','put','system','font_scale','1.5');run('shell','am','force-stop','cn.cxits.amenhancer');run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(.7)
 screenshot('home-large-text',['AM Enhancer','未检测到设备','连接','导出日志'])
 run('shell','settings','put','system','font_scale','1.0');run('shell','am','force-stop','cn.cxits.amenhancer');run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity')
 result=run('shell','am','instrument','-w','cn.cxits.amenhancer.tests/.FaultUiFixture');assert 'FAULT_UI_FIXTURE_OK' in result,result
 run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(.6);screenshot('fault-inline',['输出已暂停','查看原因','停止并释放'])
 tap('查看原因');screenshot('fault-detail',['输出错误','关闭']);tap('关闭');tap('停止并释放');screenshot('stop-confirm',['停止 USB 输出？','停止并释放']);tap('停止并释放');time.sleep(2.2);screenshot('fault-cleared',['未连接','连接'])
 run('shell','settings','put','system','accelerometer_rotation','0');run('shell','settings','put','system','user_rotation','1');time.sleep(1)
 screenshot('landscape',['AM Enhancer','USB 设备']);tap('导出日志');screenshot('landscape-export',['导出日志','选择保存位置']);tap('取消')
finally:
 run('shell','settings','put','system','font_scale',font if font not in ('','null') else '1.0')
 run('shell','settings','put','system','user_rotation',rotation if rotation not in ('','null') else '0')
 run('shell','settings','put','system','accelerometer_rotation',auto if auto not in ('','null') else '1')
 receipt={'api':int(run('shell','getprop','ro.build.version.sdk').strip()),'checks':checks,'apk_sha256':hashlib.sha256((R/'dist/am-enhancer-0.3.5-rc7.apk').read_bytes()).hexdigest(),'physical_dac_used':False,'test_display_settings_restored':True}
 (OUT/'MINIMAL_UI_TESTS.json').write_text(json.dumps(receipt,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(checks,ensure_ascii=False,indent=2));print('MINIMAL_UI_CHECKS_PASSED='+str(len(checks)))
