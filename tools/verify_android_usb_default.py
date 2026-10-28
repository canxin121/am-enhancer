#!/usr/bin/env python3
"""Final signed APK integrity and Android USB default-app eligibility gate."""
from pathlib import Path
import hashlib,zipfile,subprocess,os,sys,json,re
r=Path(__file__).resolve().parents[1]
if len(sys.argv)<2:raise SystemExit('supply final signed APK')
apk=Path(sys.argv[1]).resolve()
e=Path(os.environ.get('AMHIFI_SYSTEM_DEFAULT_EVIDENCE',str(r/'evidence/default/final')))
bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def call(*a):return subprocess.check_output([str(x) for x in a],cwd=r,text=True,stderr=subprocess.STDOUT,timeout=65)
call('python3',r/'tools/check_version.py');sha=hashlib.sha256(apk.read_bytes()).hexdigest()
signer=call(bt/'apksigner','verify','--print-certs',apk)
assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in signer
call(bt/'zipalign','-c','16384',apk)
info=call(bt/'aapt','dump','badging',apk)
assert "versionName='0.1.0'" in info and "versionCode='4008'" in info and 'launchable-activity:' not in info
old=r/'qa/default/previous.apk';assert old.exists()
assert call(bt/'aapt','dump','permissions',apk)==call(bt/'aapt','dump','permissions',old)
with zipfile.ZipFile(apk) as z:
 assert z.testzip() is None
 build=json.loads(z.read('assets/build-info.json'));assert build['buildId'].encode() in z.read('classes.dex')
 assert all('pcm_probe' not in n and not n.endswith(('.jks','.keystore','.ttf','.otf','.woff','.woff2')) for n in z.namelist())
 assert len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3
manifest=call(bt/'aapt','dump','xmltree',apk,'AndroidManifest.xml')
assert 'UsbAutoAttachActivity' in manifest and 'UsbPackageUpdatedReceiver' in manifest and 'USB_DEVICE_ATTACHED' in manifest and 'MY_PACKAGE_REPLACED' in manifest
assert 'android:enabled(0x0101000e)=(type 0x12)0xffffffff' in manifest
filterxml=call(bt/'aapt','dump','xmltree',apk,'res/xml/usb_audio_device_filter.xml')
assert 'usb-device' in filterxml and '0x1' in filterxml and '0x2' in filterxml
assert not call('git','diff','d54ccef','--','native','bridge','third_party').strip()
assert not call('git','diff','d54ccef','--','app/src/main/java/cn/cxits/amenhancer/LogPanel.java').strip(),'Existing log viewer must be unchanged'
counts={}
for api in (37,34):
 for name,prefix in [('UsbAttachPolicyChecks','USB_ATTACH_POLICY_CHECKS_PASSED'),('AutomaticDacChecks','AUTOMATIC_DAC_CHECKS_PASSED'),('HostSettingsChecks','HOST_SETTINGS_CHECKS_PASSED'),('UsbDisableChecks','USB_DISABLE_CHECKS_PASSED')]:
  text=(e/('api'+str(api))/(name+'.txt')).read_text()
  assert '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,(api,name)
  count=re.search(re.escape(prefix)+r'=(\d+)',text);expected={'UsbAttachPolicyChecks':27,'AutomaticDacChecks':174,'HostSettingsChecks':60,'UsbDisableChecks':16}[name];assert count and int(count.group(1))==expected,(api,name)
  counts[name+'-api'+str(api)]=int(count.group(1))
policy=(e/'api37/UsbAttachPolicyChecks.txt').read_text()
for phrase in ('Android PackageManager can discover the system-default USB candidate','module no longer pretends to know Android','explicit USB off does not override Android','package-replaced receiver restores OS default-app candidate eligibility','DAC unplug releases only session'):
 assert phrase in policy,phrase
for name,prefix in [('AudioOutputChecks','AUDIO_OUTPUT_CHECKS_PASSED'),('RendererHandoffChecks','RENDERER_HANDOFF_CHECKS_PASSED'),('LiveRouteChecks','LIVE_ROUTE_CHECKS_PASSED'),('DiagnosticChecks','DIAGNOSTIC_CHECKS_PASSED'),('AndroidChecks','ANDROID_CHECKS_PASSED')]:
 text=(e/'api37'/(name+'.txt')).read_text();assert 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text
 count=int(re.search(re.escape(prefix)+r'=(\d+)',text).group(1));assert count=={'AudioOutputChecks':38521,'RendererHandoffChecks':250,'LiveRouteChecks':56,'DiagnosticChecks':463,'AndroidChecks':114}[name];counts[name+'-api37']=count
bg=e/'api37/HostBackgroundChecks.txt'
if bg.exists():
 text=bg.read_text();assert 'HOST_BACKGROUND_CHECKS_PASSED=' in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text
 counts['backgroundMs']=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',text).group(1));assert counts['backgroundMs']>=60000
result={'versionName':'0.1.0','versionCode':4008,'apkSha256':sha,'originalSigningCertificate':True,'build':build,'androidPermissionsUnchanged':True,'nativeAudioSourceUnchanged':True,'systemUsbDefaultHandlerEnabled':True,'audioStreamingFilterPresent':True,'localAutoLaunchSwitchRemoved':True,'androidDefaultSelectionControlsOpeningMusic':True,'automaticUsbDesiredStateIndependentAndPersistent':True,'legacyComponentDisabledOverrideRecovered':True,'physicalUserRomSystemUsbDialogNotTested':True,'tests':counts}
(e/'VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(result,ensure_ascii=False,indent=2))
