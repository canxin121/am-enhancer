#!/usr/bin/env python3
from pathlib import Path
import subprocess,json,re,hashlib,zipfile,struct,datetime,os
R=Path(__file__).resolve().parents[1];OLD=R.parent/'applemusic-hifi-lsposed-v3.5';APK=R/'dist/applemusic-usb-hifi-0.4.0-rc8.apk'
SDK=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'));BT=SDK/'build-tools/34.0.0';LLVM=Path(os.environ.get('ANDROID_NDK_HOME','/home/canxin/Git/android_research/tools/android-ndk-r30'))/'toolchains/llvm/prebuilt/linux-x86_64/bin'
def run(*args):return subprocess.check_output([str(x) for x in args],text=True,stderr=subprocess.STDOUT,timeout=60)
def check(value,message):
 if not value:raise AssertionError(message)
sha=hashlib.sha256(APK.read_bytes()).hexdigest();sig=run(BT/'apksigner','verify','--verbose','--print-certs',APK);previous=run(BT/'apksigner','verify','--print-certs',OLD/'dist/applemusic-usb-hifi-0.3.5-rc7.apk')
cert=re.search(r'certificate SHA-256 digest: ([a-f0-9]+)',sig).group(1);check(cert==re.search(r'certificate SHA-256 digest: ([a-f0-9]+)',previous).group(1),'Module signer changed')
run(BT/'zipalign','-c','16384',APK);badging=run(BT/'aapt','dump','badging',APK);check("versionCode='4008'" in badging and "name='org.research.amhifi'" in badging,'Wrong package/version')
permission=run(BT/'aapt','dump','permissions',APK)
for forbidden in ('android.permission.INTERNET','SYSTEM_ALERT_WINDOW','BIND_ACCESSIBILITY_SERVICE','MANAGE_EXTERNAL_STORAGE','RECORD_AUDIO','MODIFY_PHONE_STATE'):check(forbidden not in permission,'Unexpected privileged/global permission: '+forbidden)
report={'version':'0.4.0-rc8','versionCode':4008,'created_utc_server':datetime.datetime.now(datetime.timezone.utc).isoformat(),'apk':str(APK),'apk_bytes':APK.stat().st_size,'apk_sha256':sha,'same_module_signer':True,'signer_sha256':cert,'no_overlay_accessibility_or_global_system_permissions_added':True,'native':{}}
expected=set(re.findall(r'static native [\w\[\]]+ (native\w+)\(', (R/'app/src/main/java/org/research/amhifi/NativeUsb.java').read_text()))
with APK.open('rb') as raw,zipfile.ZipFile(APK) as z:
 check(z.testzip() is None,'APK ZIP invalid');check(z.read('assets/xposed_init').strip()==b'org.research.amhifi.HookEntry','Hook entrypoint')
 check(struct.unpack_from('<I',z.read('assets/legacy-sink.dex'),96)[0]==1,'Unexpected bridge class count')
 check(b'88ba590ec2e1ea33' not in z.read('classes.dex'),'Host certificate pin reintroduced')
 for abi,machine in [('arm64-v8a',183),('armeabi-v7a',40),('x86_64',62)]:
  name='lib/'+abi+'/libamhifi_usb.so';i=z.getinfo(name);data=z.read(name);check(i.compress_type==zipfile.ZIP_STORED,'Native lib compressed')
  raw.seek(i.header_offset);header=raw.read(30);fn,extra=struct.unpack_from('<HH',header,26);offset=i.header_offset+30+fn+extra;check(offset%16384==0,'Native APK alignment')
  check(struct.unpack_from('<H',data,18)[0]==machine,'Wrong ELF ABI');is64=data[4]==2;phoff=struct.unpack_from('<Q' if is64 else '<I',data,32 if is64 else 28)[0];ent,total=struct.unpack_from('<HH',data,54 if is64 else 42)
  for n in range(total):
   pos=phoff+n*ent
   if struct.unpack_from('<I',data,pos)[0]==1:check(struct.unpack_from('<Q' if is64 else '<I',data,pos+(48 if is64 else 28))[0]>=16384,'ELF alignment')
  symbols=run(LLVM/'llvm-nm','--dynamic','--defined-only',R/'build/libs'/abi/'libamhifi_usb.so')
  for method in expected:check('Java_org_research_amhifi_NativeUsb_'+method in symbols,'JNI missing '+method)
  report['native'][abi]={'bytes':len(data),'sha256':hashlib.sha256(data).hexdigest(),'jni_methods_verified':len(expected),'alignment_verified':True}
 check(len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3,'Test native probe leaked into APK')
unchanged=json.loads((R/'evidence/NATIVE_UNCHANGED.json').read_text())
for name in unchanged['unchanged_files']:check((R/name).read_bytes()==(OLD/name).read_bytes(),'Working native/bridge source changed unexpectedly: '+name)
report['native_bridge_files_unchanged']=unchanged['count']
report['volume_platform_tests']={}
for api,expected_pass in [(34,38),(36,41),(37,41)]:
 text=(R/f'evidence/usb-volume-api{api}.txt').read_text()
 check(f'USB_VOLUME_CHECKS_PASSED={expected_pass}' in text and '\nFAILED\n' not in text,'Volume suite not completed '+str(api))
 check('TESTED_APK_SHA256='+sha in text,'Volume suite used different APK')
 bg='BACKGROUND_SYSTEM_KEYEVENT_WORKED=true' in text;screen='SCREEN_OFF_SYSTEM_KEYEVENT_WORKED=true' in text
 check(bg==(api>=36) and screen==(api>=36),'Platform matrix does not match recorded expectation')
 report['volume_platform_tests'][str(api)]={'passed_assertions':expected_pass,'foreground_keys_hud_touch_and_native_gain_tested':True,'background_key_delivery':bg,'screen_off_key_delivery':screen,'dac_lease_simulated':True}
report['api37_environment']={}
for filename in ('API37_IMAGE_VERIFIED.json','API37_EMULATOR_VERIFIED.json'):
 value=json.loads((R/'evidence'/filename).read_text());report['api37_environment'][filename]=value
check((R/'evidence/api37-runtime-sdk.txt').read_text().strip()=='37','Test runtime was not actually API37')
report['apple_interface_and_pcm_regressions']={}
for api in (36,37):
 result={}
 for name,marker,num in [(f'android-api{api}-fourversions.txt','ANDROID_CHECKS_PASSED',98),(f'soundcheck-output-api{api}.txt','AUDIO_OUTPUT_CHECKS_PASSED',38521)]:
  text=(R/'evidence'/name).read_text();check(marker+'='+str(num) in text and 'TESTED_APK_SHA256='+sha in text,'Regression failed or wrong APK '+name);result[marker]=num
 report['apple_interface_and_pcm_regressions'][str(api)]=result
for name,marker,num in [('diagnostics-api36.txt','DIAGNOSTIC_CHECKS_PASSED',462),('diagnostics-reopen-api36.txt','DIAGNOSTIC_CHECKS_PASSED',1)]:
 text=(R/'evidence'/name).read_text();check(marker+'='+str(num) in text and 'TESTED_APK_SHA256='+sha in text,'Diagnostics regression '+name)
policy=json.loads((R/'evidence/HOST_POLICY_TESTS.json').read_text());check(policy['apk_sha256']==sha and policy['cross_uid_unrelated_denied'] and policy['host_cannot_read_or_clear_diagnostic_history'],'Caller/history policy regression missing')
probe=(R/'evidence/policy-host-ipc.txt').read_text();check('VOLUME_WITHOUT_LEASE_DENIED' in probe,'Volume active-lease guard not exercised')
report['caller_isolation_and_no_lease_volume_rejection_verified']=True
report['diagnostic_export_backend_regression_passed']=True
report['host_signature_pinning']=False
log=(R/'evidence/build-verified.log').read_text();report['pure_java_assertions']={}
for name,pattern in [('playback',r'AMHiFi core: (\d+) assertions passed'),('gain_clock',r'Playback gain/clock/flush: (\d+) assertions passed'),('usb_user_volume',r'USB user volume: (\d+) assertions passed'),('privacy',r'Log privacy: (\d+) assertions passed')]:report['pure_java_assertions'][name]=int(re.search(pattern,log).group(1))
check('100% tests passed, 0 tests failed out of 2' in log,'Native PCM regression failed')
report.update({'foreground_hud_is_host_window_not_system_overlay':True,'existing_media_session_reused':True,'new_user_volume_default':35,'reconnect_volume_cap':60,'key_step':2,'digital_attenuation_not_bitperfect_below_unity':True,'system_music_stream_not_written_by_module':True,'api37_emulator_tested':True,'physical_device_key_or_dac_tested':False,'real_apple_lsposed_injection_tested':False,'api34_background_limitation_explicit':True})
(R/'evidence/apk-signature.txt').write_text(sig);(R/'evidence/apk-badging.txt').write_text(badging);(R/'evidence/VERIFICATION.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n');print(json.dumps(report,ensure_ascii=False,indent=2))
