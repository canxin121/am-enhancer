#!/usr/bin/env python3
from pathlib import Path
import subprocess,hashlib,zipfile,struct,re,json,datetime,os
R=Path(__file__).resolve().parents[1];OLD=R.parent/'applemusic-hifi-lsposed-v3.4';APK=R/'dist/applemusic-usb-hifi-0.3.5-rc7.apk'
SDK=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'));BT=SDK/'build-tools/34.0.0';NDK=Path(os.environ.get('ANDROID_NDK_HOME','/home/canxin/Git/android_research/tools/android-ndk-r30'))/'toolchains/llvm/prebuilt/linux-x86_64/bin'
def run(*args):return subprocess.check_output([str(a) for a in args],text=True,stderr=subprocess.STDOUT,timeout=60)
def require(ok,message):
 if not ok:raise AssertionError(message)
sha=hashlib.sha256(APK.read_bytes()).hexdigest()
cert=run(BT/'apksigner','verify','--verbose','--print-certs',APK);oldcert=run(BT/'apksigner','verify','--print-certs',OLD/'dist/applemusic-usb-hifi-0.3.4-rc6.apk')
cert_hash=re.search(r'certificate SHA-256 digest: ([a-f0-9]+)',cert).group(1);require(cert_hash==re.search(r'certificate SHA-256 digest: ([a-f0-9]+)',oldcert).group(1),'Update signer changed')
run(BT/'zipalign','-c','16384',APK);badging=run(BT/'aapt','dump','badging',APK);require("versionCode='3057'" in badging and "versionName='0.3.5-rc7'" in badging,'Version mismatch')
permissions=run(BT/'aapt','dump','permissions',APK);require('android.permission.INTERNET' not in permissions and 'MANAGE_EXTERNAL_STORAGE' not in permissions,'Unexpected network/storage permission')
core=json.loads((R/'evidence/UI_ONLY_SOURCE_CHECK.json').read_text())
for name in core['unchanged_files']:require((R/name).read_bytes()==(OLD/name).read_bytes(),'Core changed after comparison: '+name)
for name in ('Compatibility.java','HookEntry.java'):
 rel=Path('app/src/main/java/org/research/amhifi')/name
 require((R/rel).read_text().replace('0.3.5-rc7','0.3.4-rc6').replace('3057','3046')==(OLD/rel).read_text(),'Unexpected logic change '+name)
report={'version':'0.3.5-rc7','versionCode':3057,'verified_utc_server':datetime.datetime.now(datetime.timezone.utc).isoformat(),'apk':str(APK),'apk_bytes':APK.stat().st_size,'apk_sha256':sha,'same_signer_as_previous':True,'certificate_sha256':cert_hash,'audio_usb_permission_log_source_files_unchanged':len(core['unchanged_files']),'native':{},'no_new_network_or_broad_storage_permission':True}
expected=set(re.findall(r'static native [\w\[\]]+ (native\w+)\(', (R/'app/src/main/java/org/research/amhifi/NativeUsb.java').read_text()))
with APK.open('rb') as raw,zipfile.ZipFile(APK) as z:
 require(z.testzip() is None,'ZIP corrupt');require(z.read('assets/xposed_init').strip()==b'org.research.amhifi.HookEntry','Hook entrypoint wrong')
 dex=z.read('classes.dex');require(b'org/research/amhifi/GlyphView;' not in dex and b'HeroWave' not in dex,'Decorative classes remain')
 require(b'88ba590ec2e1ea33' not in dex and b'signedApple' not in dex,'Host signature pin accidentally restored')
 require(struct.unpack_from('<I',z.read('assets/legacy-sink.dex'),96)[0]==1,'Bridge classes changed')
 for abi,machine in [('arm64-v8a',183),('armeabi-v7a',40),('x86_64',62)]:
  name='lib/'+abi+'/libamhifi_usb.so';info=z.getinfo(name);data=z.read(name);require(info.compress_type==zipfile.ZIP_STORED,'Native compression wrong')
  raw.seek(info.header_offset);hdr=raw.read(30);a,b=struct.unpack_from('<HH',hdr,26);offset=info.header_offset+30+a+b;require(offset%16384==0,'Native APK offset not aligned');require(struct.unpack_from('<H',data,18)[0]==machine,'Wrong ABI')
  is64=data[4]==2;phoff=struct.unpack_from('<Q' if is64 else '<I',data,32 if is64 else 28)[0];ent,n=struct.unpack_from('<HH',data,54 if is64 else 42)
  for i in range(n):
   pos=phoff+i*ent
   if struct.unpack_from('<I',data,pos)[0]==1:require(struct.unpack_from('<Q' if is64 else '<I',data,pos+(48 if is64 else 28))[0]>=16384,'Native ELF alignment wrong')
  exports=run(NDK/'llvm-nm','--dynamic','--defined-only',R/'build/libs'/abi/'libamhifi_usb.so')
  for method in expected:require('Java_org_research_amhifi_NativeUsb_'+method in exports,'Missing JNI '+method)
  report['native'][abi]={'bytes':len(data),'sha256':hashlib.sha256(data).hexdigest(),'jni_exports_checked':len(expected),'apk_offset_16k_aligned':True,'elf_16k_aligned':True}
 require(len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3,'Unexpected native test library')
ui=json.loads((R/'evidence/minimal-ui/MINIMAL_UI_TESTS.json').read_text());require(ui['apk_sha256']==sha and len(ui['checks'])==20 and all(x['passed'] for x in ui['checks']),'UI suite incomplete')
report['minimal_ui_scenarios_passed']=len(ui['checks']);report['ui_test_api']=ui['api']
with zipfile.ZipFile(R/'evidence/minimal-ui/actual-minimal-ui-export.zip') as z:
 for item in json.loads(z.read('manifest.json'))['entries']:require(hashlib.sha256(z.read(item['name'])).hexdigest()==item['sha256'],'User-facing export failed integrity check')
report['real_system_zip_export_verified']=True
for filename,marker,count in [('android-api36-fourversions.txt','ANDROID_CHECKS_PASSED',98),('soundcheck-output-api36.txt','AUDIO_OUTPUT_CHECKS_PASSED',38521),('diagnostics-api36.txt','DIAGNOSTIC_CHECKS_PASSED',462),('diagnostics-reopen-api36.txt','DIAGNOSTIC_CHECKS_PASSED',1)]:
 text=(R/'evidence'/filename).read_text();require(marker+'='+str(count) in text and 'TESTED_APK_SHA256='+sha in text and '\nFAILED\n' not in text,'Runtime check does not cover final APK: '+filename)
report['api36_checks']={'host_interface':98,'sound_check_native_pcm_assertions':38521,'diagnostics':462,'diagnostics_process_restart':1}
report['host_java_assertions']={}
log=(R/'evidence/build-verified.log').read_text()
for name,regex in [('playback',r'AMHiFi core: (\d+) assertions passed'),('gain_clock_flush',r'Playback gain/clock/flush: (\d+) assertions passed'),('log_privacy',r'Log privacy: (\d+) assertions passed'),('version_policy',r'Compatibility policy: (\d+) assertions passed'),('first_fault_latch',r'First-fault latch: (\d+) assertions passed')]:
 report['host_java_assertions'][name]=int(re.search(regex,log).group(1))
require('100% tests passed, 0 tests failed out of 2' in log,'Native tests failed')
report.update({'layout':'single-page monochrome','decorative_banner_and_cards_removed':True,'bottom_navigation_removed':True,'log_export_and_safety_consent_retained':True,'api37_runtime_tested':False,'physical_dac_playback_verified':False,'live_lsposed_injection_verified':False})
(R/'evidence/apk-signature.txt').write_text(cert);(R/'evidence/apk-badging.txt').write_text(badging);(R/'evidence/VERIFICATION.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n');print(json.dumps(report,ensure_ascii=False,indent=2))
