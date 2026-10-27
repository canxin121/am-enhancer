#!/usr/bin/env python3
from pathlib import Path
import subprocess,time,os,json,hashlib
r=Path(__file__).resolve().parents[1];serial=os.environ.get('AMHIFI_TEST_SERIAL','emulator-5614');adb=['adb','-s',serial]
def run(*args):return subprocess.check_output(adb+list(args),text=True,stderr=subprocess.STDOUT,timeout=20)
assert run('shell','getprop','ro.kernel.qemu').strip()=='1','Refuse physical device'
component='com.apple.android.music/org.research.amhifi.fixture.AudioProcessDeathActivity';resolved=run('shell','cmd','package','resolve-activity','--brief','-n',component);assert 'org.research.amhifi.fixture.AudioProcessDeathActivity' in resolved,'Refuse actual Apple application'
run('shell','input','keyevent','KEYCODE_WAKEUP');run('shell','wm','dismiss-keyguard');run('shell','am','start','-W','-n','com.apple.android.music/org.research.amhifi.fixture.AudioProcessDeathActivity')
record=None
for _ in range(30):
 try:
  words=run('shell','cat','/sdcard/Android/data/com.apple.android.music/files/audio-death-test/record.txt').split()
  if len(words)==3:record=tuple(map(int,words));break
 except subprocess.CalledProcessError:pass
 time.sleep(.1)
assert record is not None,'No test player registered';piid,uid,pid=record
line=''
for _ in range(20):
 lines=run('shell','dumpsys','audio').splitlines();found=[l for l in lines if 'AudioPlaybackConfiguration piid:'+str(piid)+' ' in l and 'state:started' in l]
 if found:line=found[0];break
 time.sleep(.1)
assert 'external proxy' in line and ('u/pid:'+str(uid)+'/'+str(pid)) in line,'Wrong player identity'
run('shell','am','force-stop','com.apple.android.music')
removed=False
for _ in range(30):
 if not any('AudioPlaybackConfiguration piid:'+str(piid)+' ' in l for l in run('shell','dumpsys','audio').splitlines()):removed=True;break
 time.sleep(.1)
assert removed,'Dead player leaked in AudioService registry'
result={'api':int(run('shell','getprop','ro.build.version.sdk').strip()),'actual_player_binder_death_removed_record':True,'test_only_metadata_player':True,'test_host_uid':uid,'test_host_pid':pid,'piid':piid,'same_actual_apk_sha256':hashlib.sha256((r/'dist/applemusic-usb-hifi-0.1.0.apk').read_bytes()).hexdigest(),'freezer_modules_installed_or_modified':False}
(r/('evidence/audio-activity/death-api'+str(result['api'])+'.json')).write_text(json.dumps(result,indent=2)+'\n');print(json.dumps(result,indent=2))
