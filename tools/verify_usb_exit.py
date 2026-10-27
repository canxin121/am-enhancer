#!/usr/bin/env python3
from pathlib import Path
import os,sys,re,json,hashlib,subprocess,zipfile
r=Path(__file__).resolve().parents[1];apk=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else r/'dist/applemusic-usb-hifi-0.1.0.apk';e=Path(os.environ.get('AMHIFI_USB_EXIT_EVIDENCE',str(r/'evidence/usb-disable')));bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def run(*a):return subprocess.check_output([str(v) for v in a],text=True,stderr=subprocess.STDOUT,timeout=60)
run('python3',r/'tools/check_version.py');sha=hashlib.sha256(apk.read_bytes()).hexdigest();sig=run(bt/'apksigner','verify','--print-certs',apk);assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in sig;run(bt/'zipalign','-c','16384',apk);badging=run(bt/'aapt','dump','badging',apk);assert "versionName='0.1.0'" in badging and "versionCode='4008'" in badging and 'launchable-activity:' not in badging
baseline=(e/'baseline-old-apk.txt').read_text();assert 'after disable the REAL Apple sink primes PCM BEFORE play' in baseline and 'FAILED' in baseline
result={'versionName':'0.1.0','versionCode':4008,'apkSha256':sha,'sameOriginalSigner':True,'oldApkDeadlockReproducedOnActualAppleSink':True,'tests':{}}
with zipfile.ZipFile(apk) as z:
 assert z.testzip() is None;result['build']=json.loads(z.read('assets/build-info.json'));assert result['build']['buildId'].encode() in z.read('classes.dex')
 assert len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3
 assert not any('pcm_probe' in n or n.endswith(('.jks','.keystore')) for n in z.namelist())
for api in (34,37):
 for name,marker,count in [('UsbDisableChecks','USB_DISABLE_CHECKS_PASSED',16),('UsbExitTransactionChecks','USB_EXIT_TRANSACTION_CHECKS_PASSED',23)]:
  text=(e/(name+'-api'+str(api)+'.txt')).read_text();assert marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,(api,name);result['tests'][name+'-api'+str(api)]=count
for name,marker,count in [('LiveRouteChecks','LIVE_ROUTE_CHECKS_PASSED',56),('HostSettingsChecks','HOST_SETTINGS_CHECKS_PASSED',59),('AndroidChecks','ANDROID_CHECKS_PASSED',114),('AudioOutputChecks','AUDIO_OUTPUT_CHECKS_PASSED',38521),('DiagnosticChecks','DIAGNOSTIC_CHECKS_PASSED',463),('HostBackgroundChecks','HOST_BACKGROUND_CHECKS_PASSED',82),('ExternalAudioChecks','EXTERNAL_AUDIO_CHECKS_PASSED',45)]:
 text=(e/(name+'-api37.txt')).read_text();assert marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,name;result['tests'][name]=count
for case in ('open','source','broker','restore'):
 text=(e/('failure-'+case+'.txt')).read_text();assert 'FAILURE_CHECKS_PASSED=' in text and 'RETRIES_WITHOUT_TRACK_ERROR=200' in text and 'TESTED_APK_SHA256='+sha in text,case
result.update({'actualSystemAudioTrackPlaybackAfterExit':True,'sameProcessNoAppRestart':True,'pausedPrimingAllowed':True,'stopIsSingleNativeSettingsAction':True,'usbVolumeZeroDoesNotChangeSystemStream':True,'staleUsbSnapshotsAndFaultsRejected':True,'ordinaryOutputFollowsSystemDeviceSelection':True,'autoSpeakerPlaybackOnStop':False,'physicalBluetoothOrUsbHardwareTested':False,'realLsposedInjectedUserRomTested':False,'nativePcmDriverChanged':False})
(e/'VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n');print(json.dumps(result,ensure_ascii=False,indent=2))
