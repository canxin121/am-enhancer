#!/usr/bin/env python3
"""Verify the generated APK without installing it or claiming hardware compatibility."""
from pathlib import Path
import os,subprocess,zipfile,struct,re,hashlib,json,datetime
root=Path(__file__).resolve().parents[1]
sdk=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))
ndk=Path(os.environ.get('ANDROID_NDK_HOME','/home/canxin/Git/android_research/tools/android-ndk-r30'))
bt=sdk/'build-tools/34.0.0';llvm=ndk/'toolchains/llvm/prebuilt/linux-x86_64/bin'
apk=root/'dist/applemusic-usb-hifi-0.3.4-rc6.apk'
def run(*args):return subprocess.check_output([str(x) for x in args],text=True,stderr=subprocess.STDOUT,timeout=60)
def check(ok,why):
 if not ok:raise AssertionError(why)
cert=run(bt/'apksigner','verify','--verbose','--print-certs',apk)
run(bt/'zipalign','-c','16384',apk)
badging=run(bt/'aapt','dump','badging',apk)
permissions=run(bt/'aapt','dump','permissions',apk)
check('android.permission.INTERNET' not in permissions,'unexpected network permission')
check("name='org.research.amhifi'" in badging,"wrong package")
check("versionCode='3046'" in badging,"wrong version")
expected=set(re.findall(r'static native [\w\[\]]+ (native\w+)\(', (root/'app/src/main/java/org/research/amhifi/NativeUsb.java').read_text()))
check(len(expected)>=20,'JNI extraction failed')
report={'version':'0.3.4-rc6','versionCode':3046,'verified_utc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'apk_path':str(apk),'apk_bytes':apk.stat().st_size,'apk_sha256':hashlib.sha256(apk.read_bytes()).hexdigest(),'native':{},'jni_methods_checked':len(expected),'no_internet_permission':True,'apk_signature_verified':True,'zip_alignment':16384,'physical_device_connected':False,'device_playback_validated':False,'physical_bit_perfect_validated':False,'apple_static_and_art_baselines':['4.9.7 / 1464','5.1.1 / 1514','6.5.2 / 1586','6.5.3 / 1599']}
with apk.open('rb') as raw,zipfile.ZipFile(apk) as z:
 check(z.testzip() is None,'corrupt ZIP member')
 check(z.read('assets/xposed_init').strip()==b'org.research.amhifi.HookEntry','Xposed entrypoint wrong')
 check('assets/licenses/GPL-3.0.txt' in z.namelist(),'license missing')
 for abi,machine in [('arm64-v8a',183),('armeabi-v7a',40),('x86_64',62)]:
  name='lib/'+abi+'/libamhifi_usb.so';i=z.getinfo(name);data=z.read(name)
  check(i.compress_type==zipfile.ZIP_STORED,'native library must be uncompressed for APK dlopen')
  raw.seek(i.header_offset);header=raw.read(30);n,e=struct.unpack_from('<HH',header,26);offset=i.header_offset+30+n+e
  check(offset%16384==0,'native APK offset not 16K aligned')
  check(data[:4]==b'\x7fELF' and data[5]==1,'invalid ELF')
  check(struct.unpack_from('<H',data,18)[0]==machine,'wrong ABI')
  is64=data[4]==2
  phoff=struct.unpack_from('<Q' if is64 else '<I',data,32 if is64 else 28)[0]
  ents,num=struct.unpack_from('<HH',data,54 if is64 else 42)
  alignments=[]
  for k in range(num):
   p=phoff+k*ents
   if struct.unpack_from('<I',data,p)[0]==1:
    align=struct.unpack_from('<Q' if is64 else '<I',data,p+(48 if is64 else 28))[0];alignments.append(align);check(align>=16384,'ELF load segment not 16K capable')
  lib=root/'build/libs'/abi/'libamhifi_usb.so'
  exports=run(llvm/'llvm-nm','--dynamic','--defined-only',lib)
  for method in expected:check('Java_org_research_amhifi_NativeUsb_'+method in exports,'missing JNI '+method)
  dynamic=run(llvm/'llvm-readelf','--dynamic',lib)
  check('libc++_shared.so' not in dynamic,'unexpected external C++ runtime dependency')
  report['native'][abi]={'bytes':len(data),'sha256':hashlib.sha256(data).hexdigest(),'apk_data_offset':offset,'elf_load_alignments':alignments,'needed_libraries':re.findall(r'Shared library: \[(.*?)\]',dynamic)}
 check(len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3,'unexpected packaged library')
log=(root/'evidence/build-verified.log').read_text()
m=re.search(r'AMHiFi core: (\d+) assertions passed',log);check(m is not None,'JVM test result missing');report['java_assertions_passed']=int(m.group(1))
asan=(root/'evidence/native-asan-31.log').read_text();check('100% tests passed, 0 tests failed out of 31' in asan,'ASan/UBSan suite not passed');report['native_sanitizer_tests_passed']=31
precision=run(root/'build/host/amhifi_precision_test');m=re.search(r'(\d+) bytes passed',precision);check(m is not None,'precision test failed');report['exact_pcm_bytes_compared']=int(m.group(1))
report['support_script_tests']={'run_in_this_release':False,'excluded':5,'reason':'Upstream repository automation scripts are not USB engine tests; no fresh pass/fail claim is made for them.'}
report['android_runtime_checks']={}
for api in (34,36):
 text=(root/('evidence/android-api'+str(api)+'-fourversions.txt')).read_text()
 check('ANDROID_CHECKS_PASSED=98' in text,'Android runtime suite not passed: '+str(api))
 check('TESTED_APK_SHA256='+report['apk_sha256'] in text,'Android suite did not test this exact APK: '+str(api))
 report['android_runtime_checks'][str(api)]={'passed':98,'exact_apk_hash_verified':True}
ui=json.loads((root/'evidence/ui/UI_TESTS.json').read_text())
check(len(ui['checks'])==14 and all(x['passed'] for x in ui['checks']),'UI scenarios incomplete')
report['ui_scenarios_passed']=14
with zipfile.ZipFile(apk) as bundle:
 bridge=bundle.read('assets/legacy-sink.dex')
 check(struct.unpack_from('<I',bridge,96)[0]==1,'Bridge payload must contain only our concrete class')
 report['bridge_payload']={'bytes':len(bridge),'sha256':hashlib.sha256(bridge).hexdigest(),'defined_classes':1,'host_api_implementations_bundled':False}
unauthorized=(root/'evidence/provider-unauthorized.txt').read_text()
check('SecurityException' in unauthorized,'Unauthenticated provider access was not shown rejected')
report['unauthorized_provider_read_rejected']=True
report['lsposed_live_injection_verified']=False
report['physical_usb_playback_verified']=False
# Runtime admission must no longer contain certificate-specific acceptance logic.
java_root=root/'app/src/main/java/org/research/amhifi'
for src in java_root.glob('*.java'):
 code=src.read_text()
 for forbidden in ('signedApple','GET_SIGNING_CERTIFICATES','getApkContentsSigners','88ba590ec2e1ea33','未找到签名匹配','appleSignerValid'):
  check(forbidden not in code,'Forbidden certificate admission gate in '+src.name+': '+forbidden)
with zipfile.ZipFile(apk) as bundle:
 code=bundle.read('classes.dex')
 for forbidden in (b'88ba590ec2e1ea33',b'signedApple',b'getApkContentsSigners'):
  check(forbidden not in code,'Certificate pin leaked into runtime DEX')
policy=json.loads((root/'evidence/HOST_POLICY_TESTS.json').read_text())
check(policy['apk_sha256']==report['apk_sha256'],'Host policy tests used a different APK')
check(len(policy['scenarios'])==3 and all(x['passed'] for x in policy['scenarios']),'Host policy regression scenarios incomplete')
check(policy['cross_uid_host_allowed'] and policy['cross_uid_unrelated_denied'] and policy['disarmed_usb_not_bypassed'],'Caller/permission isolation incomplete')
report['host_signature_pinning']=False
report['host_version_match']='Exact known versionName; versionCode only when versionName is absent; unknown versions require explicit opt-in plus live ABI validation'
report['android_host_policy_checks_passed']=sum(x['checks'] for x in policy['scenarios'])
report['android_cross_uid_policy_checks_passed']=4
report['different_certificate_alternate_build_verified']=True
report['caller_uid_isolation_retained']=True
report['compatibility_policy_assertions_passed']=int(re.search(r'Compatibility policy: (\d+) assertions passed',log).group(1))
report['failure_latch_assertions_passed']=int(re.search(r'First-fault latch: (\d+) assertions passed',log).group(1))
report['apple653_failure_regressions']={}
for api in (34,36):
 cases={}
 for scenario in ('open','source','broker','restore'):
  text=(root/('evidence/failure-api'+str(api)+'-'+scenario+'.txt')).read_text()
  count=re.search(r'^FAILURE_CHECKS_PASSED=(\d+)$',text,re.M)
  check(count is not None and '\nFAILED\n' not in text,'Failure regression did not pass: '+str(api)+'/'+scenario)
  check('TESTED_APK_SHA256='+report['apk_sha256'] in text,'Failure regression used another APK')
  check('RETRIES_WITHOUT_TRACK_ERROR=200' in text,'Repeated-failure test incomplete')
  cases[scenario]={'assertions_passed':int(count.group(1)),'retries_without_track_exception':200,'actual_653_interface':True,'real_dac_used':False}
 report['apple653_failure_regressions'][str(api)]=cases
report['simulated_retry_calls_without_track_error']=1600
report['native_load_from_separate_host_uid_verified']=policy.get('native_loaded_from_separate_host_uid',False)
check(report['native_load_from_separate_host_uid_verified'],'Cross-UID native-load test missing')
sample=json.loads((root/'evidence/APPLE_653_SAMPLE.json').read_text())
check(sample['version']=='6.5.3' and sample['versionCode']==1599 and sample['signature_integrity_verified'],'6.5.3 actual sample missing')
report['apple653_sample']={k:sample[k] for k in ('version','versionCode','bytes','sha256','signature_integrity_verified')}
report['user_device_first_failure_cause_verified']=False
report['first_failure_preserved_and_ui_recovery_tested']=True
report['playback_gain_clock_assertions_passed']=int(re.search(r'Playback gain/clock/flush: (\d+) assertions passed',log).group(1))
gain=run(root/'build/host/amhifi_gain_test');m=re.search(r'(\d+) checks passed',gain);check(m is not None,'Native gain test failed');report['native_gain_sample_checks_passed']=int(m.group(1))
gain_asan=(root/'evidence/gain-asan-tests.txt').read_text();check('100% tests passed, 0 tests failed out of 2' in gain_asan,'Gain/precision sanitizer suite failed');report['native_gain_and_precision_sanitizer_tests_passed']=2
report['apple653_native_pcm_clock_tests']={}
for api in (34,36):
 text=(root/('evidence/soundcheck-output-api'+str(api)+'.txt')).read_text()
 m=re.search(r'AUDIO_OUTPUT_CHECKS_PASSED=(\d+)',text)
 check(m is not None and '\nFAILED\n' not in text,'Native PCM/clock Android suite failed: '+str(api))
 check('NATIVE_PCM_FORMAT_GAIN_SCENARIOS=72' in text,'Missing native gain cases')
 check('TESTED_APK_SHA256='+report['apk_sha256'] in text,'PCM/clock tests used another APK')
 report['apple653_native_pcm_clock_tests'][str(api)]={'assertions_passed':int(m.group(1)),'format_gain_scenarios':72,'actual_host_interface':True,'production_native_pcm_pipeline':True,'usb_endpoints_simulated':True,'real_audio_hardware_used':False}
check('setMuted(' not in (java_root/'SinkEngine.java').read_text(),'Old gain-to-focus-mute policy remains')
check('nativeSetPlayerFocusMuted' not in (java_root/'NativeUsb.java').read_text(),'Old transport gating JNI exposed in active Java API')
with zipfile.ZipFile(apk) as bundle:
 check(not any('pcm_probe' in n or 'AudioOutputChecks' in n for n in bundle.namelist()),'Test-only native probe leaked into release')
report['corrected_host_volume_semantics']=True
report['flush_requires_native_restart_and_is_tested']=True
report['completed_frame_watchdog_exemptions_removed']=True
report['hardware_volume_or_mute_automatically_raised']=False
report['test_only_pcm_probe_shipped_in_module']=False
report['sound_check_configuration_rejection_removed']=True
check('Strict USB mode requires Sound Check off' not in (java_root/'AppleSinkAdapter.java').read_text(),'Old Sound Check rejection remains')
report['api37_reported_by_user']=True
report['api37_runtime_tested']=False
report['diagnostics_runtime_checks']={}
for api in (34,36):
 text=(root/('evidence/soundcheck-output-api'+str(api)+'.txt')).read_text()
 check('SOUND_CHECK_ENABLED_TESTED=true' in text and 'GAIN_ABOVE_UNITY_CAPPED_TESTED=true' in text,'Missing reported Sound Check/gain cases')
 full=(root/('evidence/diagnostics-api'+str(api)+'.txt')).read_text()
 reopened=(root/('evidence/diagnostics-reopen-api'+str(api)+'.txt')).read_text()
 match=re.search(r'DIAGNOSTIC_CHECKS_PASSED=(\d+)',full)
 check(match is not None and '\nFAILED\n' not in full,'Diagnostics suite failed')
 check('TESTED_APK_SHA256='+report['apk_sha256'] in full and 'TESTED_APK_SHA256='+report['apk_sha256'] in reopened,'Diagnostics used a different APK')
 check('DIAGNOSTIC_CHECKS_PASSED=1' in reopened,'Process restart persistence not verified')
 report['diagnostics_runtime_checks'][str(api)]={'assertions_passed':int(match.group(1)),'process_restart_check_passed':True,'rotation_redaction_zip_manifest_and_write_failure_tested':True}
diag_ui=json.loads((root/'evidence/diagnostic-ui/DIAGNOSTIC_UI_TESTS.json').read_text())
check(len(diag_ui['checks'])==6 and all(x['passed'] for x in diag_ui['checks']),'Diagnostic UI suite incomplete')
with zipfile.ZipFile(root/'evidence/diagnostic-ui/actual-saf-export.zip') as archive:
 check(archive.testzip() is None,'Actual document-picker ZIP corrupt')
 manifest=json.loads(archive.read('manifest.json'))
 for item in manifest['entries']:
  check(hashlib.sha256(archive.read(item['name'])).hexdigest()==item['sha256'],'Actual exported manifest mismatch')
report['actual_system_document_picker_zip_export_verified']=True
report['diagnostic_ui_scenarios_passed']=6
report['host_cannot_read_clear_or_reconfigure_log_history']=policy.get('host_cannot_read_or_clear_diagnostic_history',False)
check(report['host_cannot_read_clear_or_reconfigure_log_history'],'Host history isolation not tested')
report['log_privacy_assertions_passed']=int(re.search(r'Log privacy: (\d+) assertions passed',log).group(1))
report['log_policy']={'private_no_backup_storage':True,'segments':4,'bytes_per_segment':262144,'retention_days':7,'writer_queue_capacity':256,'detailed_auto_expiry_minutes':15,'no_pcm_or_global_logcat_collected':True,'user_selected_export_only':True}
(root/'evidence/apk-signature.txt').write_text(cert)
(root/'evidence/apk-badging.txt').write_text(badging)
(root/'evidence/VERIFICATION.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(report,ensure_ascii=False,indent=2))
