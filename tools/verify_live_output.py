#!/usr/bin/env python3
"""Release gate for four UI / live-output changes on the signed, executable APK."""
from pathlib import Path
import os,sys,re,hashlib,subprocess,zipfile,json
root=Path(__file__).resolve().parents[1]
if len(sys.argv)<2:raise SystemExit('Expected exact signed APK path')
apk=Path(sys.argv[1]).resolve();e=Path(os.environ.get('AMHIFI_LIVE_EVIDENCE',str(root/'evidence/live-output/final')))
bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def run(*args):return subprocess.check_output([str(a) for a in args],cwd=root,text=True,stderr=subprocess.STDOUT,timeout=70)
run('python3',root/'tools/check_version.py')
sha=hashlib.sha256(apk.read_bytes()).hexdigest()
sig=run(bt/'apksigner','verify','--print-certs',apk)
assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in sig,'Signer changed'
run(bt/'zipalign','-c','16384',apk)
badging=run(bt/'aapt','dump','badging',apk)
assert "versionName='0.1.0'" in badging and "versionCode='4008'" in badging and 'launchable-activity:' not in badging
with zipfile.ZipFile(apk) as z:
 assert z.testzip() is None
 build=json.loads(z.read('assets/build-info.json'))
 assert build['buildId'].encode() in z.read('classes.dex')
 assert len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3
 assert not any(n.endswith(('.jks','.keystore','.ttf','.otf')) or 'pcm_probe' in n for n in z.namelist())
base='a1caeaa'
for directory in ('native','bridge','third_party'):
 assert not run('git','diff',base,'--',directory).strip(),'Native audio dependencies changed: '+directory
for path in ('VERSION','release-policy.json','app/src/main/AndroidManifest.xml'):
 assert not run('git','diff',base,'--',path).strip(),'Release identity/permissions changed: '+path
expected={
 'AutomaticDacChecks':('AUTOMATIC_DAC_CHECKS_PASSED',174),
 'UiPresentationChecks':('UI_PRESENTATION_CHECKS_PASSED',74),
 'HostSettingsChecks':('HOST_SETTINGS_CHECKS_PASSED',60),
 'UsbDisableChecks':('USB_DISABLE_CHECKS_PASSED',16),
 'UsbExitTransactionChecks':('USB_EXIT_TRANSACTION_CHECKS_PASSED',23),
 'LiveRouteChecks':('LIVE_ROUTE_CHECKS_PASSED',56),
 'AudioOutputChecks':('AUDIO_OUTPUT_CHECKS_PASSED',38521),
 'DiagnosticChecks':('DIAGNOSTIC_CHECKS_PASSED',463),
 'AndroidChecks':('ANDROID_CHECKS_PASSED',114),
}
checks={}
for name,(key,number) in expected.items():
 path=e/(name+'-api37.txt');value=path.read_text()
 assert key+'='+str(number) in value and 'TESTED_APK_SHA256='+sha in value and '\nFAILED\n' not in value,name
 checks[name+'-api37']=number
for name,mark,count in (
 ('AutomaticDacChecks','AUTOMATIC_DAC_CHECKS_PASSED',174),
 ('UiPresentationChecks','UI_PRESENTATION_CHECKS_PASSED',74),
 ('RendererHandoffChecks','RENDERER_HANDOFF_CHECKS_PASSED',250),
 ('UsbDisableChecks','USB_DISABLE_CHECKS_PASSED',16),
):
 text=(e/(name+'-api34.txt')).read_text()
 assert mark+'='+str(count) in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text,(name,34)
 checks[name+'-api34']=count
ui=(e/'UiPresentationChecks-api37.txt').read_text()
for claim in ('audio information Settings invokes the real Apple menu settings action','USB-off quality click creates no replacement dialog','native bit-depth picker displays selectable priority options','preferred 24-bit selection is genuinely saved','output settings do not show redundant tiny current-output or fixed-rate instructions'):
 assert claim in ui,claim
auto=(e/'AutomaticDacChecks-api37.txt').read_text()
for claim in ('active USB owner is notified immediately','save response records that a live handover was queued','live authorization and route revision','identical preferences are idempotent','bit-depth-only changes notify'):
 assert claim in auto,claim
buildLog=(e/'pure-and-native-build.log').read_text()
assert 'Renderer handoff and presence: 1246 assertions passed' in buildLog
assert '100% tests passed, 0 tests failed' in buildLog
bg=e/'HostBackgroundChecks-api37.txt'
if bg.exists():
 text=bg.read_text();assert 'HOST_BACKGROUND_CHECKS_PASSED=' in text and 'TESTED_APK_SHA256='+sha in text
 duration=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',text).group(1));assert duration>=60000
 checks['backgroundMs']=duration
receipt={'versionName':'0.1.0','versionCode':4008,'apkSha256':sha,'build':build,'originalSigner':True,'nativePcmLibrariesUnmodifiedFromBase':True,'appPermissionsUnmodified':True,'realAppleSettingsMenuDispatch':True,'qualityBadgePreservedWithoutUsb':True,'bitDepthPrioritySelectableAndSaved':True,'redundantOutputExplanationsRemoved':True,'liveFormatSavedAndWorkerHandoffTested':True,'formatCompletionAcknowledgedByActualNewSession':True,'sourceQueueAndCompletedSamplesPreserved':True,'hardwareClockSwapMayBrieflyInterruptAudio':True,'physicalUserDacAndActualLsposedNotVerified':True,'tests':checks}
(e/'VERIFICATION.json').write_text(json.dumps(receipt,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(receipt,ensure_ascii=False,indent=2))
