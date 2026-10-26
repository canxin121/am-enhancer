#!/usr/bin/env python3
"""Test only on the disposable read-only API36 emulator launched for this patch.
Never run against a user's phone: fixture package names are deliberate identity tests.
"""
from pathlib import Path
import subprocess,json,hashlib,re,sys
R=Path(__file__).resolve().parents[1];A=['adb','-s','emulator-5600'];OUT=R/'evidence';OUT.mkdir(exist_ok=True)
def run(*args,timeout=60):return subprocess.check_output(A+list(args),text=True,stderr=subprocess.STDOUT,timeout=timeout)
assert run('shell','getprop','ro.kernel.qemu').strip()=='1','Refuse non-emulator target'
assert run('shell','getprop','ro.build.version.sdk').strip()=='36','Wrong disposable emulator'
for pkg in ('com.apple.android.music','org.research.amhifi.unrelated'):
 assert not run('shell','pm','list','packages',pkg).strip(),'Refuse to overwrite any pre-existing fixture-named package'
run('install','--no-incremental','-r',str(R/'dist/applemusic-usb-hifi-0.4.0-rc8.apk'))
run('install','--no-incremental','-r',str(R/'build/instrumentation/amhifi-tests.apk'))
installed=[];results=[]
try:
 for scenario,fixture in [('absent',None),('known','host-known'),('unknown','host-unknown')]:
  if fixture:
   print(run('install','--no-incremental','-r',str(R/'build/fixtures'/f'{fixture}.apk')),flush=True)
   if 'com.apple.android.music' not in installed:installed.append('com.apple.android.music')
  log=run('shell','am','instrument','-w','-e','scenario',scenario,'org.research.amhifi.tests/.PolicyChecks')
  (OUT/('policy-'+scenario+'.txt')).write_text(log)
  assert 'FAILED' not in log and 'POLICY_CHECKS_PASSED=' in log,log
  results.append({'scenario':scenario,'checks':int(re.search(r'POLICY_CHECKS_PASSED=(\d+)',log).group(1)),'passed':True})
  print(log,flush=True)
  if scenario=='known':
   run('shell','am','start','-W','-n','com.apple.android.music/org.research.amhifi.fixture.PermissionProbe')
   probe=run('logcat','-d','-t','500','-s','AMHiFiPolicyProbe:I','*:S')
   (OUT/'policy-host-ipc.txt').write_text(probe)
   assert 'PROBE_PASS package=com.apple.android.music' in probe and 'HOST_UID_READ_ALLOWED' in probe and 'HOST_LOG_HISTORY_DENIED' in probe and 'VOLUME_WITHOUT_LEASE_DENIED' in probe and 'HOST_UID_NATIVE_DLOPEN_OK' in probe and 'UI_ONLY_STOP_REJECTED' in probe and 'USB_NOT_ARMED_REJECTED' in probe,probe
   print('PASS installed alternate-certificate host IPC + UI-only stop + disarmed USB guards',flush=True)
   run('install','--no-incremental','-r',str(R/'build/fixtures/unrelated.apk'));installed.append('org.research.amhifi.unrelated')
   run('shell','am','start','-W','-n','org.research.amhifi.unrelated/org.research.amhifi.fixture.PermissionProbe')
   probe=run('logcat','-d','-t','500','-s','AMHiFiPolicyProbe:I','*:S')
   (OUT/'policy-unrelated-ipc.txt').write_text(probe)
   assert 'PROBE_PASS package=org.research.amhifi.unrelated' in probe and 'READ_DENIED' in probe,probe
   print('PASS unrelated app, even sharing fixture certificate, cannot read USB broker',flush=True)
finally:
 for pkg in installed:
  print('CLEANUP',pkg,run('uninstall',pkg).strip(),flush=True)
record={'scenarios':results,'cross_uid_host_allowed':True,'host_cannot_read_or_clear_diagnostic_history':True,'native_loaded_from_separate_host_uid':True,'cross_uid_unrelated_denied':True,'host_cannot_use_ui_only_stop':True,'disarmed_usb_not_bypassed':True,'physical_device_or_usb_used':False,'fixtures_removed':True,'apk_sha256':hashlib.sha256((R/'dist/applemusic-usb-hifi-0.4.0-rc8.apk').read_bytes()).hexdigest()}
(OUT/'HOST_POLICY_TESTS.json').write_text(json.dumps(record,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(record,ensure_ascii=False,indent=2))
