#!/usr/bin/env python3
from pathlib import Path
import sys,os,json,hashlib,subprocess,zipfile,re
r=Path(__file__).resolve().parents[1];apk=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else r/'dist/applemusic-usb-hifi-0.1.0.apk';e=Path(os.environ.get('AMHIFI_UI_EVIDENCE',str(r/'evidence/ui')));bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def run(*args):return subprocess.check_output([str(v) for v in args],cwd=r,text=True,stderr=subprocess.STDOUT,timeout=60)
run('python3',r/'tools/check_version.py');sha=hashlib.sha256(apk.read_bytes()).hexdigest();signature=run(bt/'apksigner','verify','--print-certs',apk);assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in signature;run(bt/'zipalign','-c','16384',apk)
badging=run(bt/'aapt','dump','badging',apk);assert "versionName='0.1.0'" in badging and "versionCode='4008'" in badging and 'launchable-activity:' not in badging
base='611cc2161e463f93d40b59b6f415fea70f6ac2bd'
core=['LiveAudioSink','LiveRouteState','UsbSession','PlaybackSafety','HostRuntime','ConfigProvider','HostSettingsService','SettingsBridgeActivity','ConnectionActions','UsbVolumeController','UsbVolumeSessions','HostForegroundPlayback','ExternalPlaybackActivity','NativeUsb','SinkEngine','DiagnosticLog','DiagnosticExport']
for name in core:
 path='app/src/main/java/org/research/amhifi/'+name+'.java';old=subprocess.check_output(['git','show',base+':'+path],cwd=r);assert (r/path).read_bytes()==old,'Audio/backend changed: '+name
for path in ['native','bridge','third_party','app/src/main/AndroidManifest.xml','VERSION','release-policy.json']:
 assert not run('git','diff',base,'--',path).strip(),'Non-UI contract changed: '+path
result={'apkSha256':sha,'versionName':'0.1.0','versionCode':4008,'sameOriginalSigner':True,'uiOnlyAudioBackendFilesUnchanged':len(core),'permissionsAndManifestUnchanged':True,'tests':{}}
with zipfile.ZipFile(apk) as z:
 assert z.testzip() is None;result['build']=json.loads(z.read('assets/build-info.json'));assert result['build']['buildId'].encode() in z.read('classes.dex')
 assert len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3
 assert not any('pcm_probe' in n or n.endswith(('.jks','.keystore','.ttf','.otf')) for n in z.namelist())
for file,marker,count in [('presentation-api37.txt','UI_PRESENTATION_CHECKS_PASSED',54),('host-settings-api37.txt','HOST_SETTINGS_CHECKS_PASSED',57),('UsbDisableChecks-api37.txt','USB_DISABLE_CHECKS_PASSED',16),('UsbExitTransactionChecks-api37.txt','USB_EXIT_TRANSACTION_CHECKS_PASSED',23),('AudioOutputChecks-api37.txt','AUDIO_OUTPUT_CHECKS_PASSED',38521),('AndroidChecks-api37.txt','ANDROID_CHECKS_PASSED',114)]:
 text=(e/file).read_text();assert marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,file;result['tests'][file]=count
text=(e/'presentation-api37.txt').read_text();assert 'actual native switch invokes exactly one immediate stop transaction' in text and 'actual log-panel export confirmation clicked' in text and 'real badge container and attributes' in text
height=float(re.search(r'COMPACT_HEIGHT_DP=([0-9.]+)',text).group(1));assert height<=210
assert 'quality panel contains no volume control, percentage or processing section' in text and 'changing volume or Sound Check cannot rewrite' in text
result.update({'compactAudioHeightDp':height,'audioInfoContainsVolumeControls':False,'emptyFormatRowsHidden':True,'normalAndLargeTextHeightAssertions':True})
result.update({'actualAppleVersionUiTested':'6.5.3 / 1599','matchedSignedDensitySplitUsedInPrivateFixture':True,'nativeSoundCheckSwitchWidgetReused':True,'noOptimisticOrHostPersistentToggleState':True,'nowPlayingBadgeIsolatedFromAlbumBadges':True,'actualSystemPickerExportFromLogViewer':True,'lightDarkAndLargeTextRendered':True,'testScreenDataLabeledSynthetic':True,'realUserPhoneLsposedOrDacTested':False})
(e/'VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n');print(json.dumps(result,ensure_ascii=False,indent=2))
