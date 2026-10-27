#!/usr/bin/env python3
from pathlib import Path
import os,subprocess,hashlib,json,re,zipfile,struct,sys
r=Path(__file__).resolve().parents[1];apk=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else r/'dist/applemusic-usb-hifi-0.1.0.apk';e=r/'evidence/runtime-fix';bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def run(*args):return subprocess.check_output([str(a) for a in args],text=True,stderr=subprocess.STDOUT,timeout=60)
run('python3',r/'tools/check_version.py');sha=hashlib.sha256(apk.read_bytes()).hexdigest();signature=run(bt/'apksigner','verify','--print-certs',apk)
assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in signature
run(bt/'zipalign','-c','16384',apk);badging=run(bt/'aapt','dump','badging',apk);assert "versionName='0.1.0'" in badging and "versionCode='4008'" in badging and 'launchable-activity:' not in badging
with zipfile.ZipFile(apk) as z:
 assert z.testzip() is None
 build=json.loads(z.read('assets/build-info.json'));assert len(build['buildId'])==64
 dex=z.read('classes.dex');assert build['buildId'].encode() in dex
 for mark in ['RUNTIME_BOUND','RUNTIME_MISMATCH','CONFIG_OBSERVER_READY','HOST_FGS_PREPARE','LIVE_ROUTE_APPLIED']:assert mark.encode() in dex,mark
 assert len([name for name in z.namelist() if name.startswith('lib/') and name.endswith('.so')])==3
 assert not any('pcm_probe' in name or name.endswith(('.jks','.keystore')) for name in z.namelist())
result={'versionName':'0.1.0','versionCode':4008,'apkSha256':sha,'apkBytes':apk.stat().st_size,'build':build,'sameSigningIdentity':True,'buildIdEmbeddedInExecutingDex':True,'currentCodeMarkersPresent':True,'tests':{}}
for file,marker,count in [('live-route-api37.txt','LIVE_ROUTE_CHECKS_PASSED',56),('background-api37.txt','HOST_BACKGROUND_CHECKS_PASSED',80),('host-settings-api37.txt','HOST_SETTINGS_CHECKS_PASSED',55),('interfaces-api37.txt','ANDROID_CHECKS_PASSED',114),('pcm-api37.txt','AUDIO_OUTPUT_CHECKS_PASSED',38521),('diagnostics-api37.txt','DIAGNOSTIC_CHECKS_PASSED',463),('diagnostics-reopen-api37.txt','DIAGNOSTIC_CHECKS_PASSED',1)]:
 text=(e/file).read_text();assert marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,'Not exact verified APK: '+file;result['tests'][file]=count
b=(e/'background-api37.txt').read_text();assert 'BEFORE the first PCM frame' in b and 'no automatic resume after legitimate focus loss' in b;duration=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',b).group(1));assert duration>=60000
s=(e/'host-settings-api37.txt').read_text();assert 'old injected build is distinguishable' in s and 'executing-bytecode identity agrees' in s
l=(e/'live-route-api37.txt').read_text();assert 'real provider preference notification' in l and '2s fallback poll' in l
for case in ('open','source','broker','restore'):
 text=(e/('failure-'+case+'.txt')).read_text();assert 'FAILURE_CHECKS_PASSED=' in text and 'RETRIES_WITHOUT_TRACK_ERROR=200' in text and 'TESTED_APK_SHA256='+sha in text
result.update({'backgroundIntervalMs':duration,'foregroundReadyBeforePCM':True,'actualConfigNotificationHotSwitch':True,'staleInjectionExplicitlyRejected':True,'userLogOldImplementationObserved':True,'distinguishesInstalledAndExecutingCode':True,'physicalUserROMOrLSPosedInjectionTested':False,'realPhysicalDacTested':False,'standaloneUpdaterChangesIncluded':False})
(e/'VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n');print(json.dumps(result,ensure_ascii=False,indent=2))
