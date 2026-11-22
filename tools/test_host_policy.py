#!/usr/bin/env python3
"""Check host-version and broker policy on an isolated Android emulator."""
from pathlib import Path
import argparse,subprocess,json,hashlib,re
R=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--serial',required=True,help='ADB serial of the isolated emulator')
parser.add_argument('--module-apk',type=Path,default=R/'dist/am-enhancer-0.1.0.apk')
parser.add_argument('--test-apk',type=Path,default=R/'build/instrumentation/amhifi-tests.apk')
args=parser.parse_args()
A=['adb','-s',args.serial]
OUT=R/'build/host-policy-tests';OUT.mkdir(parents=True,exist_ok=True)
def run(*args,timeout=60):return subprocess.check_output(A+list(args),text=True,stderr=subprocess.STDOUT,timeout=timeout)
assert run('shell','getprop','ro.kernel.qemu').strip()=='1','Refuse non-emulator target'
for pkg in ('com.apple.android.music','cn.cxits.amenhancer.unrelated'):
 assert not run('shell','pm','list','packages',pkg).strip(),'Refuse to overwrite any pre-existing fixture-named package'
run('install','--no-incremental','-r',str(args.module_apk))
run('install','--no-incremental','-r',str(args.test_apk))
installed=[];results=[]
try:
 for scenario,fixture in [('absent',None),('retired','host-retired'),('known','host-known'),('unknown','host-unknown')]:
  if fixture:
   print(run('install','--no-incremental','-r',str(R/'build/fixtures'/f'{fixture}.apk')),flush=True)
   if 'com.apple.android.music' not in installed:installed.append('com.apple.android.music')
  log=run('shell','am','instrument','-w','-e','scenario',scenario,'cn.cxits.amenhancer.tests/.PolicyChecks')
  (OUT/('policy-'+scenario+'.txt')).write_text(log)
  assert 'FAILED' not in log and 'POLICY_CHECKS_PASSED=' in log,log
  results.append({'scenario':scenario,'checks':int(re.search(r'POLICY_CHECKS_PASSED=(\d+)',log).group(1)),'passed':True})
  print(log,flush=True)
  if scenario=='known':
   run('shell','am','start','-W','-n','com.apple.android.music/cn.cxits.amenhancer.fixture.PermissionProbe')
   probe=run('logcat','-d','-t','500','-s','AMEnhancerPolicyProbe:I','*:S')
   (OUT/'policy-host-ipc.txt').write_text(probe)
   assert 'PROBE_PASS package=com.apple.android.music' in probe and 'HOST_UID_READ_ALLOWED' in probe and 'HOST_LOG_HISTORY_DENIED' in probe and 'VOLUME_WITHOUT_LEASE_DENIED' in probe and 'HOST_UID_NATIVE_DLOPEN_OK' in probe and 'UI_ONLY_STOP_REJECTED' in probe and 'USB_NOT_ARMED_REJECTED' in probe,probe
   print('PASS installed alternate-certificate host IPC + UI-only stop + disarmed USB guards',flush=True)
   run('install','--no-incremental','-r',str(R/'build/fixtures/unrelated.apk'));installed.append('cn.cxits.amenhancer.unrelated')
   run('shell','am','start','-W','-n','cn.cxits.amenhancer.unrelated/cn.cxits.amenhancer.fixture.PermissionProbe')
   probe=run('logcat','-d','-t','500','-s','AMEnhancerPolicyProbe:I','*:S')
   (OUT/'policy-unrelated-ipc.txt').write_text(probe)
   assert 'PROBE_PASS package=cn.cxits.amenhancer.unrelated' in probe and 'READ_DENIED' in probe,probe
   print('PASS unrelated app, even sharing fixture certificate, cannot read USB broker',flush=True)
finally:
 for pkg in installed:
  print('CLEANUP',pkg,run('uninstall',pkg).strip(),flush=True)
record={'scenarios':results,'cross_uid_host_allowed':True,'host_cannot_read_or_clear_diagnostic_history':True,'native_loaded_from_separate_host_uid':True,'cross_uid_unrelated_denied':True,'host_cannot_use_ui_only_stop':True,'disarmed_usb_not_bypassed':True,'physical_device_or_usb_used':False,'fixtures_removed':True,'apk_sha256':hashlib.sha256(args.module_apk.read_bytes()).hexdigest()}
(OUT/'HOST_POLICY_TESTS.json').write_text(json.dumps(record,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(record,ensure_ascii=False,indent=2))
