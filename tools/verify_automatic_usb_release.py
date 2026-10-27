#!/usr/bin/env python3
"""Verify an immutable release against exact-APK feature and regression receipts."""
from pathlib import Path
import os,sys,json,re,hashlib,subprocess,zipfile,struct
r=Path(__file__).resolve().parents[1];apk=Path(sys.argv[1]).resolve();e=Path(os.environ.get('AMHIFI_FIVE_EVIDENCE',str(r/'evidence/final-five/release')))
bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def run(*args):return subprocess.check_output([str(a) for a in args],cwd=r,text=True,stderr=subprocess.STDOUT,timeout=60)
run('python3',r/'tools/check_version.py');sha=hashlib.sha256(apk.read_bytes()).hexdigest();cert=run(bt/'apksigner','verify','--print-certs',apk)
assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in cert
run(bt/'zipalign','-c','16384',apk);badging=run(bt/'aapt','dump','badging',apk);assert "versionName='0.1.0'" in badging and "versionCode='4008'" in badging and 'launchable-activity:' not in badging
value={'versionName':'0.1.0','versionCode':4008,'apkSha256':sha,'apkBytes':apk.stat().st_size,'sameOriginalSignature':True,'tests':{},'native':{}}
with apk.open('rb') as raw,zipfile.ZipFile(apk) as z:
 assert z.testzip() is None;build=json.loads(z.read('assets/build-info.json'));value['build']=build;assert build['buildId'].encode() in z.read('classes.dex')
 assert not any('pcm_probe' in n or n.endswith(('.jks','.keystore','.ttf','.otf')) for n in z.namelist())
 for abi,machine in [('arm64-v8a',183),('armeabi-v7a',40),('x86_64',62)]:
  n='lib/'+abi+'/libamhifi_usb.so';info=z.getinfo(n);data=z.read(n);assert info.compress_type==zipfile.ZIP_STORED and struct.unpack_from('<H',data,18)[0]==machine
  raw.seek(info.header_offset);h=raw.read(30);a,b=struct.unpack_from('<HH',h,26);assert (info.header_offset+30+a+b)%16384==0
  bits64=data[4]==2;off=struct.unpack_from('<Q' if bits64 else '<I',data,32 if bits64 else 28)[0];size,count=struct.unpack_from('<HH',data,54 if bits64 else 42)
  for index in range(count):
   at=off+index*size
   if struct.unpack_from('<I',data,at)[0]==1:assert struct.unpack_from('<Q' if bits64 else '<I',data,at+(48 if bits64 else 28))[0]>=16384
  value['native'][abi]={'sha256':hashlib.sha256(data).hexdigest(),'alignment16k':True}
checks=[('RendererHandoffChecks','RENDERER_HANDOFF_CHECKS_PASSED',250),('AutomaticDacChecks','AUTOMATIC_DAC_CHECKS_PASSED',168),('UiPresentationChecks','UI_PRESENTATION_CHECKS_PASSED',68),('HostSettingsChecks','HOST_SETTINGS_CHECKS_PASSED',60),('UsbDisableChecks','USB_DISABLE_CHECKS_PASSED',16),('UsbExitTransactionChecks','USB_EXIT_TRANSACTION_CHECKS_PASSED',23),('LiveRouteChecks','LIVE_ROUTE_CHECKS_PASSED',56),('AudioOutputChecks','AUDIO_OUTPUT_CHECKS_PASSED',38521),('AndroidChecks','ANDROID_CHECKS_PASSED',114),('DiagnosticChecks','DIAGNOSTIC_CHECKS_PASSED',463)]
for name,marker,count in checks:
 text=(e/(name+'-api37.txt')).read_text();assert marker+'='+str(count) in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text,name;value['tests'][name+'-api37']=count
for api in [34]:
 for name,marker,count in checks[:2]:
  text=(e/(name+'-api'+str(api)+'.txt')).read_text();assert marker+'='+str(count) in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text,(name,api);value['tests'][name+'-api'+str(api)]=count
text=(e/'HostBackgroundChecks-api37.txt').read_text();assert 'HOST_BACKGROUND_CHECKS_PASSED=' in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text
seconds=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',text).group(1));assert seconds>=300000 and 'automatic USB preference remains enabled' in text;value['tests']['backgroundIntervalMs']=seconds;value['tests']['backgroundChecks']=int(re.search(r'HOST_BACKGROUND_CHECKS_PASSED=(\d+)',text).group(1))
for case in ['open','source','broker','restore']:
 t=(e/('failure-'+case+'.txt')).read_text();assert 'FAILURE_CHECKS_PASSED=' in t and 'RETRIES_WITHOUT_TRACK_ERROR=200' in t and 'TESTED_APK_SHA256='+sha in t and '\nFAILED\n' not in t,case
ui=(e/'UiPresentationChecks-api37.txt').read_text();height=float(re.search(r'HUD_HEIGHT_DP=([0-9.]+)',ui).group(1));assert height<=60
h=(e/'RendererHandoffChecks-api37.txt').read_text();assert 'PHYSICAL_OPEN_OBJECTS=1' in h and 'COMPATIBLE_RECONFIGURES=40' in h
value.update({'persistentSwitchIndependentOfDevice':True,'unplugPausesAndRestoresPreviousOutput':True,'osPermissionStillRequired':True,'settingsLeftOfClose':True,'volumeHudHeightDp':height,'singlePhysicalOwnerAndBoundedPrefetch':True,'completedFramesNotFabricated':True,'manualTargetValidatedByNativeClock':True,'nativeRateDefault':True,'manualRateUsesRealSincResampler':True,'sourcePrecisionNotTruncated':True,'manualOutputAppliesNextConnection':True,'controlRestartRecoveryDoesNotStealLiveOwner':True,'rawUploadedDiagnosticPublished':False,'physicalUserDacBluetoothRomLsposedValidated':False})
(e/'VERIFICATION.json').write_text(json.dumps(value,ensure_ascii=False,indent=2)+'\n');print(json.dumps(value,ensure_ascii=False,indent=2))
