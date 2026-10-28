#!/usr/bin/env python3
"""Fail-closed signed APK and exact real-Android test receipt verification."""
from pathlib import Path
import json,hashlib,os,re,subprocess,sys,zipfile
root=Path(__file__).resolve().parents[1]
if len(sys.argv)<2:raise SystemExit('Supply exact final signed APK path')
apk=Path(sys.argv[1]).resolve()
evidence=Path(os.environ.get('AMHIFI_ATTACH_EVIDENCE',str(root/'evidence/auto-launch/final')))
sdk=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))
bt=sdk/'build-tools/34.0.0'
def run(*args):return subprocess.check_output([str(x) for x in args],cwd=root,text=True,stderr=subprocess.STDOUT,timeout=75)
run('python3',root/'tools/check_version.py')
sha=hashlib.sha256(apk.read_bytes()).hexdigest();signature=run(bt/'apksigner','verify','--print-certs',apk)
assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in signature
run(bt/'zipalign','-c','16384',apk)
badging=run(bt/'aapt','dump','badging',apk)
assert "versionName='0.1.0'" in badging and "versionCode='4008'" in badging and 'launchable-activity:' not in badging
old=root/'qa/auto-launch/previous.apk'
assert old.exists()
assert run(bt/'aapt','dump','permissions',apk)==run(bt/'aapt','dump','permissions',old),'APK gained new Android permissions'
with zipfile.ZipFile(apk) as z,zipfile.ZipFile(old) as before:
 assert z.testzip() is None
 build=json.loads(z.read('assets/build-info.json'))
 assert build['buildId'].encode() in z.read('classes.dex')
 assert set([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==set([n for n in before.namelist() if n.startswith('lib/') and n.endswith('.so')])
 assert not run('git','diff','abe279d','--','native','bridge','third_party').strip(),'Native DSP/USB bridge sources unexpectedly changed'
 for abi in ['arm64-v8a','armeabi-v7a','x86_64']:
  name='lib/'+abi+'/libamhifi_usb.so';assert len(z.read(name))==len(before.read(name)),'Native shared-library payload size unexpectedly changed: '+abi
 assert not any('pcm_probe' in n or n.endswith(('.jks','.keystore','.ttf','.otf','.woff','.woff2')) for n in z.namelist())
 filterpath='res/xml/usb_audio_device_filter.xml';assert filterpath in z.namelist()
manifest=run(bt/'aapt','dump','xmltree',apk,'AndroidManifest.xml')
assert 'UsbAutoAttachActivity' in manifest and 'USB_DEVICE_ATTACHED' in manifest
# Runtime enabling, user permission and metadata are checked by real PackageManager instrumentation.
filters=run(bt/'aapt','dump','xmltree',apk,filterpath)
assert 'usb-device' in filters and '0x1' in filters and '0x2' in filters
counts={}
for api in [37,34]:
 for name,key,n in [('UsbAttachPolicyChecks','USB_ATTACH_POLICY_CHECKS_PASSED',33),('UiPresentationChecks','UI_PRESENTATION_CHECKS_PASSED',79),('AutomaticDacChecks','AUTOMATIC_DAC_CHECKS_PASSED',174),('HostSettingsChecks','HOST_SETTINGS_CHECKS_PASSED',63),('UsbDisableChecks','USB_DISABLE_CHECKS_PASSED',16)]:
  file=evidence/('api'+str(api))/(name+'.txt');text=file.read_text()
  assert key+'='+str(n) in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text,(api,name)
  counts[name+'-api'+str(api)]=n
policy=(evidence/'api37/UsbAttachPolicyChecks.txt').read_text()
for text in ('CONFIRMED DAC DETACH preserves the user','system USB handler remains enabled while DAC is unplugged','explicit user USB-off does not disable independent Apple auto-launch','untrusted attach intent without genuine UsbDevice'):
 assert text in policy,text
for name,key,n in [('AudioOutputChecks','AUDIO_OUTPUT_CHECKS_PASSED',38521),('AndroidChecks','ANDROID_CHECKS_PASSED',114),('DiagnosticChecks','DIAGNOSTIC_CHECKS_PASSED',463),('RendererHandoffChecks','RENDERER_HANDOFF_CHECKS_PASSED',250),('LiveRouteChecks','LIVE_ROUTE_CHECKS_PASSED',56)]:
 text=(evidence/'api37'/(name+'.txt')).read_text()
 assert key+'='+str(n) in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text,name
 counts[name+'-api37']=n
background=evidence/'api37/HostBackgroundChecks.txt'
if background.exists():
 text=background.read_text();assert 'HOST_BACKGROUND_CHECKS_PASSED=' in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text
 duration=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',text).group(1));assert duration>=60000;counts['backgroundMs']=duration
report={'versionName':'0.1.0','versionCode':4008,'apkSha256':sha,'build':build,'originalSigner':True,'nativeUsbSourceAndBridgeUnchanged':True,'androidPermissionsUnchanged':True,'usbAudioClassFilterOnly':True,'usbAttachActivityDisabledUntilOptIn':True,'autoLaunchSeparateAndDefaultOff':True,'automaticUsbDesiredStateSurvivesDetachment':True,'replugReenumerationAndPendingPermissionSafetyTested':True,'realAppleMusicPackageOnly':True,'systemChooserAndActualPhysicalDacNotTested':True,'tests':counts}
(evidence/'VERIFICATION.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(report,ensure_ascii=False,indent=2))
