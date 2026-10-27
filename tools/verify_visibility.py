#!/usr/bin/env python3
from pathlib import Path
import json,hashlib,xml.etree.ElementTree as E
R=Path(__file__).resolve().parents[1];P=R/'evidence/provider-visibility'
def read(name):return json.loads((P/name).read_text())
def require(ok,message):
 if not ok:raise AssertionError(message)
for relative in ('tests/host-settings/AndroidManifest.xml','build/visibility/host.xml','build/visibility/unrelated.xml'):
 text=(R/relative).read_text();require('<queries' not in text and 'QUERY_ALL_PACKAGES' not in text,'Visibility test has unrealistic query allowance: '+relative)
old=read('old-apk-no-queries.json');require(old['api']==37 and not old['initial']['provider_resolved'] and not old['initial']['host_settings_ok'],'Old cold failure not reproduced')
require('Unknown authority org.research.amhifi.config' in old['initial']['call_error'],'Not the reported authority failure')
linked=read('fixed-host-bootstrap.json');require(not linked['initial']['host_settings_ok'],'Bootstrap test was preauthorized')
require(linked['bootstrap_result']==-1,'Host bootstrap failed')
for name,stage in [('fixed-host-bootstrap.json','after-bootstrap'),('fixed-secondary-process.json','initial'),('fixed-module-restart.json','initial'),('fixed-after-reboot.json','initial')]:
 b=read(name)[stage];require(b['provider_resolved'] and b['host_settings_ok'] and b['broker_client_available'] and b['volume_subscription_ok'] and b['persisted_read_grant'],'Access regression '+name);require(not b['armed'] and not b['leased'],'Bootstrap unexpectedly authorized USB output')
unrelated=read('unrelated-caller-denied.json');require(unrelated['bootstrap_result']==0 and not unrelated['after-bootstrap']['host_settings_ok'] and not unrelated['after-bootstrap']['persisted_read_grant'],'Unrelated spoofing accepted')
runtime=read('production-runtime-recovery.json');require(runtime['production_runtime_loaded_without_pm_lookup'],'Production modules not exercised')
require(not runtime['initial']['host_settings_ok'] and not runtime['initial']['production_config_poll_recovered'],'Production test preauthorized')
b=runtime['after-bootstrap'];require(b['production_config_poll_recovered'] and b['production_volume_observer_subscribed'] and b['persisted_read_grant'],'Production failed to recover/persist without test assistance')
manifest=E.fromstring((R/'app/src/main/AndroidManifest.xml').read_text());android='{http://schemas.android.com/apk/res/android}';application=manifest.find('application')
activity=next(a for a in application.findall('activity') if a.get(android+'name')=='.HostBootstrapActivity');require(activity.get(android+'exported')=='true' and not activity.findall('intent-filter'),'Bootstrap must be explicit-only, not a launcher/deeplink')
require('HostApp.PACKAGE.equals(caller)' in (R/'app/src/main/java/org/research/amhifi/HostBootstrapActivity.java').read_text(),'Missing platform caller check')
result={'apk_sha256':hashlib.sha256((R/'dist/applemusic-usb-hifi-0.1.0.apk').read_bytes()).hexdigest(),'old_apk_sha256':hashlib.sha256((R/'qa/provider-visibility/before.apk').read_bytes()).hexdigest(),'api':37,'standalone_no_queries_no_instrumentation_reproduction':True,'same_reported_unknown_authority_reproduced':True,'exact_uri_persistent_host_grant':True,'secondary_host_process':True,'module_process_restart':True,'real_emulator_reboot':True,'unrelated_spoofed_package_denied':True,'production_poll_and_volume_subscription_recovered':True,'bootstrap_does_not_arm_usb_or_create_lease':True,'host_native_settings_fixture_queries_removed':True,'runtime_scenarios_verified':7,'real_user_phone_or_usb_dac_tested':False}
(R/'evidence/PROVIDER_VISIBILITY_VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n');print(json.dumps(result,ensure_ascii=False,indent=2))
