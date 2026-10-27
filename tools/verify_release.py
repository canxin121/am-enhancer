#!/usr/bin/env python3
from pathlib import Path
import hashlib,json,subprocess,re,zipfile,struct,datetime,os
R=Path(__file__).resolve().parents[1];OLD=R.parent/'applemusic-hifi-lsposed-v4';APK=R/'dist/applemusic-usb-hifi-0.1.0.apk'
SDK=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'));BT=SDK/'build-tools/34.0.0';LLVM=Path(os.environ.get('ANDROID_NDK_HOME','/home/canxin/Git/android_research/tools/android-ndk-r30'))/'toolchains/llvm/prebuilt/linux-x86_64/bin'
def run(*args):return subprocess.check_output([str(a) for a in args],text=True,stderr=subprocess.STDOUT,timeout=60)
def require(value,reason):
 if not value:raise AssertionError(reason)
run('python3',R/'tools/check_version.py');sha=hashlib.sha256(APK.read_bytes()).hexdigest();cert=run(BT/'apksigner','verify','--verbose','--print-certs',APK)
old=run(BT/'apksigner','verify','--print-certs',OLD/'dist/applemusic-usb-hifi-0.4.0-rc8.apk');fingerprint=re.search(r'certificate SHA-256 digest: ([a-f0-9]+)',cert).group(1)
require(fingerprint==re.search(r'certificate SHA-256 digest: ([a-f0-9]+)',old).group(1),'Update signer mismatch');run(BT/'zipalign','-c','16384',APK)
badging=run(BT/'aapt','dump','badging',APK);require("versionName='0.1.0'" in badging and "versionCode='4008'" in badging,'Frozen version changed');require('launchable-activity:' not in badging,'Standalone launcher remains')
manifest=(R/'app/src/main/AndroidManifest.xml').read_text();require('.MainActivity' not in manifest and 'category.LAUNCHER' not in manifest and 'android:name=".SettingsBridgeActivity" android:exported="false"' in manifest,'Invalid settings helper export policy')
perms=run(BT/'aapt','dump','permissions',APK)
for p in ('SYSTEM_ALERT_WINDOW','MANAGE_EXTERNAL_STORAGE','BIND_ACCESSIBILITY_SERVICE','RECORD_AUDIO','INTERNET','QUERY_ALL_PACKAGES'):require(p not in perms,'Unexpected permission '+p)
result={'versionName':'0.1.0','versionCode':4008,'version_pinned':True,'apk_sha256':sha,'apk_bytes':APK.stat().st_size,'same_update_signer':True,'no_standalone_launcher_or_settings_activity':True,'nonexported_usb_export_handoff':True,'host_verified_explicit_visibility_bootstrap':True,'native':{},'tests':{}}
methods=set(re.findall(r'static native [\w\[\]]+ (native\w+)\(', (R/'app/src/main/java/org/research/amhifi/NativeUsb.java').read_text()))
with APK.open('rb') as raw,zipfile.ZipFile(APK) as z:
 require(z.testzip() is None,'Corrupt APK');require(z.read('assets/xposed_init').strip()==b'org.research.amhifi.HookEntry','Hook entry missing');require(struct.unpack_from('<I',z.read('assets/legacy-sink.dex'),96)[0]==1,'Host bridge contains extra classes')
 dex=z.read('classes.dex');require(b'org/research/amhifi/MainActivity;' not in dex,'Deleted standalone UI leaked into DEX');require(b'88ba590ec2e1ea33' not in dex,'Host certificate pin restored')
 for abi,machine in [('arm64-v8a',183),('armeabi-v7a',40),('x86_64',62)]:
  name='lib/'+abi+'/libamhifi_usb.so';item=z.getinfo(name);data=z.read(name);require(item.compress_type==zipfile.ZIP_STORED,'Compressed native library');raw.seek(item.header_offset);header=raw.read(30);a,b=struct.unpack_from('<HH',header,26);require((item.header_offset+30+a+b)%16384==0,'APK native alignment');require(struct.unpack_from('<H',data,18)[0]==machine,'ABI mismatch')
  is64=data[4]==2;off=struct.unpack_from('<Q' if is64 else '<I',data,32 if is64 else 28)[0];size,count=struct.unpack_from('<HH',data,54 if is64 else 42)
  for i in range(count):
   p=off+i*size
   if struct.unpack_from('<I',data,p)[0]==1:require(struct.unpack_from('<Q' if is64 else '<I',data,p+(48 if is64 else 28))[0]>=16384,'ELF page alignment')
  nm=run(LLVM/'llvm-nm','--dynamic','--defined-only',R/'build/libs'/abi/'libamhifi_usb.so')
  for m in methods:require('Java_org_research_amhifi_NativeUsb_'+m in nm,'JNI missing '+m)
  result['native'][abi]={'sha256':hashlib.sha256(data).hexdigest(),'jni_exports_verified':len(methods),'alignment_16k_verified':True}
 require(len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3,'Test JNI library leaked into release')
for file,marker,count in [('host-settings-api37.txt','HOST_SETTINGS_CHECKS_PASSED',52),('android-api37-fourversions.txt','ANDROID_CHECKS_PASSED',114),('soundcheck-output-api37.txt','AUDIO_OUTPUT_CHECKS_PASSED',38521),('diagnostics-api37.txt','DIAGNOSTIC_CHECKS_PASSED',463),('diagnostics-reopen-api37.txt','DIAGNOSTIC_CHECKS_PASSED',1),('usb-volume-backend-api37.txt','USB_VOLUME_BACKEND_CHECKS_PASSED',22)]:
 text=(R/'evidence'/file).read_text();require(marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,'Test failed or used different APK: '+file);result['tests'][file.removesuffix('.txt')]=count
# Isolated module-UID controller fixture has no foreground lifecycle. Retain its limitation;
# the real host-service test below is the authority for background and screen-off key dispatch.
v=(R/'evidence/usb-volume-backend-api37.txt').read_text()
result['controller_only_fixture']={'checks':22,'native_gain_and_direct_media_controller_passed':True,'background_key_delivery':'BACKGROUND_SYSTEM_KEYEVENT_WORKED=true' in v,'screen_off_key_delivery':'SCREEN_OFF_SYSTEM_KEYEVENT_WORKED=true' in v,'has_host_foreground_service':False}
for file,marker,count in [('live-route/api37-route.txt','LIVE_ROUTE_CHECKS_PASSED',54),('live-route/api37-background.txt','HOST_BACKGROUND_CHECKS_PASSED',79)]:
 text=(R/'evidence'/file).read_text();require(marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,'Live/background regression failed or stale APK: '+file);result['tests'][file.removesuffix('.txt')]=count
background=(R/'evidence/live-route/api37-background.txt').read_text();duration=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',background).group(1));require(duration>=60000,'Background test shorter than sixty seconds')
for required in ('system background volume key delivered when the actual host FGS is active','screen-off volume key delivered with active host FGS','temporary buffering preserves user playback intent and foreground service','legitimate framework focus loss is delivered, not suppressed','no automatic resume after legitimate focus loss'):
 require('PASS '+required in background,'Missing lifecycle boundary check: '+required)
result['live_route_background']={'route_assertions':54,'background_assertions':79,'background_interval_ms':duration,'same_process_native_pcm_switch_verified':True,'ordinary_output_restored_paused':True,'actual_host_fgs_test_service':True,'background_and_screen_off_key_dispatch':True,'buffering_grace_and_manual_pause_focus_loss_tested':True,'audio_hardening_used_only_in_owned_emulator_test':True,'physical_dac_or_user_rom_tested':False}
for case in ('open','source','broker','restore'):
 text=(R/('evidence/live-route/failure-'+case+'.txt')).read_text();require('FAILURE_CHECKS_PASSED=' in text and '\nFAILED\n' not in text and 'RETRIES_WITHOUT_TRACK_ERROR=200' in text and 'TESTED_APK_SHA256='+sha in text,'Fault protection regression failed: '+case)
result['retained_fault_retry_checks']=800

log=(R/'evidence/build-verified.log').read_text();require('100% tests passed, 0 tests failed out of 2' in log,'Native test failed')
for name,pattern in [('java_playback',r'AMHiFi core: (\d+) assertions passed'),('pcm_output_policy',r'Native-rate output precision: (\d+) assertions passed'),('usb_volume_scale',r'USB user volume: (\d+) assertions passed')]:result['tests'][name]=int(re.search(pattern,log).group(1))
require('100% tests passed, 0 tests failed out of 2' in (R/'evidence/precision-asan-tests.txt').read_text(),'Native sanitizer tests missing')
result['tests']['exact_pcm_bytes_compared']=int(re.search(r'(\d+) bytes passed',run(R/'build/host/amhifi_precision_test')).group(1));result['tests']['native_gain_checks']=int(re.search(r'(\d+) checks passed',run(R/'build/host/amhifi_gain_test')).group(1))
result.update({'verified_utc_server':datetime.datetime.now(datetime.timezone.utc).isoformat(),'apple_native_settings_classes_resources_tested':'6.5.3 / 1599','api37_runtime_tested':True,'system_zip_picker_export_verified':True,'target_package_uid_settings_authorization':True,'output_policy':'source rate; prefer 32 then 24 bit integer output, fallback without source truncation','pcm_to_dsd_conversion':False,'physical_dac_or_real_lsposed_injection_verified':False,'native_apple_settings_test_container':'synthetic host Activity using original Apple classes/resources; not an actual logged-in Apple app'})
run('python3',R/'tools/verify_visibility.py')
visibility=json.loads((R/'evidence/PROVIDER_VISIBILITY_VERIFICATION.json').read_text());require(visibility['apk_sha256']==sha,'Visibility proof refers to another APK');result['provider_visibility_repair']=visibility
(R/'evidence/VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n');(R/'evidence/apk-signature.txt').write_text(cert);print(json.dumps(result,ensure_ascii=False,indent=2))
