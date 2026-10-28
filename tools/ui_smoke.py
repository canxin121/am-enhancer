#!/usr/bin/env python3
import subprocess,xml.etree.ElementTree as E,json,time,re,os
from pathlib import Path
R=Path(__file__).resolve().parents[1];OUT=R/'evidence/ui';OUT.mkdir(exist_ok=True);ADB=['adb','-s',os.environ.get('AMHIFI_TEST_SERIAL','emulator-5596')];events=[]
def run(*args,timeout=25):return subprocess.check_output(ADB+list(args),text=True,stderr=subprocess.STDOUT,timeout=timeout)
def dump():
 run('shell','uiautomator','dump','/sdcard/amhifi-ui.xml');text=run('shell','cat','/sdcard/amhifi-ui.xml');tree=E.fromstring(text)
 # A brand-new emulator may display Android's own immersive-mode education prompt.
 has_system_hint=any(n.get('text')=='Viewing full screen' for n in tree.iter('node'))
 hint=next((n for n in tree.iter('node') if has_system_hint and n.get('text')=='Got it'),None)
 if hint is not None:
  x1,y1,x2,y2=map(int,re.findall(r'\d+',hint.get('bounds')));run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));time.sleep(.5)
  run('shell','uiautomator','dump','/sdcard/amhifi-ui.xml');tree=E.fromstring(run('shell','cat','/sdcard/amhifi-ui.xml'))
 return tree
def texts(tree):return [n.get('text') for n in tree.iter('node') if n.get('text')]
def tap(label):
 for attempt in range(5):
  tree=dump();found=next((n for n in tree.iter('node') if n.get('text')==label or n.get('content-desc')==label),None)
  if found is not None:
   x1,y1,x2,y2=map(int,re.findall(r'\d+',found.get('bounds')));run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));time.sleep(.5);return
  run('shell','input','swipe','540','1800','540','750','300');time.sleep(.3)
 raise AssertionError('UI target not found: '+label)
def save(name,required):
 tree=dump();visible=texts(tree)
 for text in required:
  if text not in visible:raise AssertionError(name+' missing '+text+' : '+repr(visible))
 (OUT/(name+'.xml')).write_text(E.tostring(tree,encoding='unicode'))
 with (OUT/(name+'.png')).open('wb') as f:subprocess.run(ADB+['exec-out','screencap','-p'],stdout=f,check=True,timeout=15)
 pid=run('shell','pidof','cn.cxits.amenhancer').strip()
 if not pid:raise AssertionError('App is not alive')
 events.append({'screen':name,'required_texts':required,'pid':pid,'passed':True})
assert run('shell','getprop','ro.kernel.qemu').strip()=='1','UI smoke tests may only modify an emulator'
original=run('shell','settings','get','system','font_scale').strip()
try:
 run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(1)
 tap('设置');tap('浅色');tap('概览');save('home-light',['AM Enhancer','等待连接 USB DAC','连接 USB DAC'])
 host_installed='package:com.apple.android.music' in run('shell','pm','list','packages','com.apple.android.music').splitlines()
 if host_installed:
  # Preserve an existing app/account. Verify the launcher control without opening its login/media flow.
  save('existing-apple-launch-control',['打开 Apple Music','连接 USB DAC'])
 else:
  tap('打开 Apple Music');save('missing-apple-dialog',['还没有 Apple Music','知道了']);tap('知道了')
 tap('设备');save('devices-light',['连接你的 DAC','还没有找到 USB DAC','刷新设备']);tap('刷新设备');save('devices-refreshed',['还没有找到 USB DAC'])
 tap('设置');save('settings-light',['外观','跟随系统','浅色','深色'])
 tap('深色');save('settings-dark',['外观','深色'])
 tap('概览');save('home-dark',['AM Enhancer','等待连接 USB DAC'])
 tap('设备');save('devices-dark',['连接你的 DAC','还没有找到 USB DAC'])
 tap('设置')
 switch=next((n for n in dump().iter('node') if n.get('class')=='android.widget.Switch'),None)
 if switch is not None and switch.get('checked')=='true':tap('尝试其他版本')
 tap('尝试其他版本');save('compatibility-warning',['允许未验证版本？','取消']);tap('取消')
 tap('查看原始状态');assert '收起原始状态' in texts(dump());tap('复制诊断信息');save('diagnostics-dark',['复制诊断信息','导出完整日志包（ZIP）'])
 # The 1.3 font-scale test changes only this emulator, then restores its prior value.
 run('shell','settings','put','system','font_scale','1.3');run('shell','am','force-stop','cn.cxits.amenhancer');run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(1)
 tap('概览');save('home-dark-large-text',['AM Enhancer','跟随音乐，\n认真聆听。'])
 tap('设备');save('devices-dark-large-text',['连接你的 DAC','还没有找到 USB DAC'])
 # Seed only a synthetic broker error through the separate instrumentation APK.
 fixture=run('shell','am','instrument','-w','cn.cxits.amenhancer.tests/.FaultUiFixture')
 assert 'FAULT_UI_FIXTURE_OK' in fixture,fixture
 run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity');time.sleep(1)
 tap('概览');save('output-fault-screen',['输出故障 · 已请求暂停','已阻止重试'])
 tap('设备');tap('停止 USB 并释放设备');tap('停止并释放');time.sleep(.5)
 tap('概览');save('output-fault-cleared',['等待连接 USB DAC','未启用'])

finally:
 run('shell','settings','put','system','font_scale',original if original not in ('','null') else '1.0')
 run('shell','am','force-stop','cn.cxits.amenhancer');run('shell','am','start','-W','-n','cn.cxits.amenhancer/.MainActivity')
 (OUT/'UI_TESTS.json').write_text(json.dumps({'api':34,'checks':events,'font_scale_restored':original,'real_usb_tested':False,'existing_host_launch_skipped':locals().get('host_installed',False)},ensure_ascii=False,indent=2)+'\n')
print(json.dumps(events,ensure_ascii=False,indent=2));print('UI_SCREENS_PASSED='+str(len(events)))
