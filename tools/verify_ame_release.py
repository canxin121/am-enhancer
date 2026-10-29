#!/usr/bin/env python3
"""Exact signed AM Enhancer APK and Android14/17 release integrity check."""
from pathlib import Path
import json,zipfile,hashlib,os,re,subprocess,sys
r=Path(__file__).resolve().parents[1]
if len(sys.argv)!=2:raise SystemExit('supply exact APK')
a=Path(sys.argv[1]).resolve();e=Path(os.environ.get('AMENHANCER_EVIDENCE',str(r/'evidence/update/final')))
b=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def run(*items):return subprocess.check_output([str(item) for item in items],cwd=r,text=True,stderr=subprocess.STDOUT,timeout=65)
run('python3',r/'tools/check_version.py');sha=hashlib.sha256(a.read_bytes()).hexdigest()
sign=run(b/'apksigner','verify','--print-certs',a)
assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in sign
run(b/'zipalign','-c','16384',a)
badge=run(b/'aapt','dump','badging',a)
for phrase in ["name='cn.cxits.amenhancer'","versionName='0.1.0'","versionCode='4008'","application: label='AM Enhancer'"]:
 assert phrase in badge,phrase
assert 'launchable-activity:' not in badge
manifest=run(b/'aapt','dump','xmltree',a,'AndroidManifest.xml')
for identifier in ('EnhancerUpdateInstaller','UsbAutoAttachActivity','cn.cxits.amenhancer.config'):
 assert identifier in manifest,identifier
assert 'org.research.amhifi' not in manifest
permissions=run(b/'aapt','dump','permissions',a)
assert 'android.permission.INTERNET' in permissions and 'android.permission.REQUEST_INSTALL_PACKAGES' in permissions
with zipfile.ZipFile(a) as z:
 assert z.testzip() is None
 build=json.loads(z.read('assets/build-info.json'))
 assert build['buildId'].encode() in z.read('classes.dex')
 assert z.read('assets/xposed_init').decode().strip()=='cn.cxits.amenhancer.HookEntry'
 assert hashlib.sha256(z.read('assets/update-certificate.der')).hexdigest()=='e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5'
 assert len([v for v in z.namelist() if v.startswith('lib/') and v.endswith('.so')])==3
 for arch in ('arm64-v8a','armeabi-v7a','x86_64'):
  data=z.read('lib/'+arch+'/libamhifi_usb.so')
  assert b'Java_cn_cxits_amenhancer_NativeUsb_nativeOpen' in data,arch
  assert b'Java_org_research_amhifi_NativeUsb_' not in data,arch
 embedded=z.read('assets/legacy-sink.dex')
 assert b'cn/cxits/amenhancer/bridge/LegacyAudioSinkBridge' in embedded
 assert b'org/research/amhifi' not in embedded

 assert all('pcm_probe' not in v and not v.endswith(('.jks','.keystore','.ttf','.otf','.woff','.woff2')) for v in z.namelist())
counts={}
for api in [37,34]:
 for name,mark,mincount in [('EnhancerUpdateChecks','ENHANCER_UPDATE_CHECKS_PASSED',26),('HostSettingsChecks','HOST_SETTINGS_CHECKS_PASSED',70),('UsbAttachPolicyChecks','USB_ATTACH_POLICY_CHECKS_PASSED',25),('AutomaticDacChecks','AUTOMATIC_DAC_CHECKS_PASSED',165),('UsbDisableChecks','USB_DISABLE_CHECKS_PASSED',16),('RendererHandoffChecks','RENDERER_HANDOFF_CHECKS_PASSED',250)]:
  text=(e/('api'+str(api))/(name+'.txt')).read_text()
  assert '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,(api,name)
  matched=re.search(re.escape(mark)+r'=(\d+)',text);assert matched and int(matched.group(1))>=mincount,(api,name)
  counts[name+'-api'+str(api)]=int(matched.group(1))
for must in ('eleven direct native settings rows','direct native link projectGithub','direct native link releaseGithub','direct native link authorGithub','direct native link blog','update check and installation are separate native settings rows'):
 assert must in (e/'api37/HostSettingsChecks.txt').read_text(),must
for must in ('real public signed feed correctly reports no published update','tampered signed update payload is rejected','APK with previous internal package is refused'):
 assert must in (e/'api37/EnhancerUpdateChecks.txt').read_text(),must
for name,mark,minimum in [('AudioOutputChecks','AUDIO_OUTPUT_CHECKS_PASSED',38000),('DiagnosticChecks','DIAGNOSTIC_CHECKS_PASSED',460),('LiveRouteChecks','LIVE_ROUTE_CHECKS_PASSED',56),('AndroidChecks','ANDROID_CHECKS_PASSED',114)]:
 text=(e/'api37'/(name+'.txt')).read_text();assert 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text
 val=int(re.search(re.escape(mark)+r'=(\d+)',text).group(1));assert val>=minimum;counts[name+'-api37']=val
bg=e/'api37/HostBackgroundChecks.txt'
if bg.exists():
 text=bg.read_text();assert 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text
 val=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',text).group(1));assert val>=70000;counts['backgroundMs']=val
result={'package':'cn.cxits.amenhancer','displayName':'AM Enhancer','versionName':'0.1.0','versionCode':4008,'apkSha256':sha,'sameDeveloperCertificate':True,'build':build,'newLsposedEntrypoint':True,'signedPublicUpdateFeedValidated':True,'currentPublishedUpdateAvailable':False,'elevenTopLevelApplePreferences':True,'manualUpdateRequestsUserConsent':True,'actualPhysicalDacAndUserPhoneNotVerified':True,'tests':counts}
(e/'VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(result,ensure_ascii=False,indent=2))
