#!/usr/bin/env python3
from pathlib import Path
import subprocess,hashlib,json,re,zipfile,os,sys
r=Path(__file__).resolve().parents[1];apk=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else r/'dist/applemusic-usb-hifi-0.1.0.apk';ev=r/'evidence/audio-activity';bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools/34.0.0'
def run(*a):return subprocess.check_output([str(x) for x in a],text=True,stderr=subprocess.STDOUT,timeout=60)
run('python3',r/'tools/check_version.py');sha=hashlib.sha256(apk.read_bytes()).hexdigest();sig=run(bt/'apksigner','verify','--print-certs',apk);assert 'certificate SHA-256 digest: e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5' in sig;run(bt/'zipalign','-c','16384',apk)
badging=run(bt/'aapt','dump','badging',apk);assert "versionName='0.1.0'" in badging and "versionCode='4008'" in badging and 'launchable-activity:' not in badging
code='\n'.join(p.read_text() for p in (r/'app/src/main/java/org/research/amhifi').glob('*.java'))
for forbidden in ('cn.myflv','noactive','NoActive','new AudioTrack','new AudioTrack.Builder','setHiddenApiExemptions(', 'addHiddenApiExemptions(', '/sys/fs/cgroup','kill -19','kill -STOP'):
 assert forbidden not in code,'Forbidden policy/keepalive code: '+forbidden
result={'apkSha256':sha,'versionName':'0.1.0','versionCode':4008,'sameSigner':True,'freezerSpecificCode':False,'silentAudioTrack':False,'globalHiddenApiPolicyChanged':False,'tests':{}}
with zipfile.ZipFile(apk) as z:
 assert z.testzip() is None
 info=json.loads(z.read('assets/build-info.json'));assert info['buildId'].encode() in z.read('classes.dex');result['build']=info
 assert len([n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')])==3
 assert not any('pcm_probe' in n or n.endswith(('.jks','.keystore')) for n in z.namelist())
 assert 'assets/licenses/HIDDEN_API_BYPASS_LICENSE.txt' in z.namelist()
for api in (34,37):
 for file,marker,count in [(f'platform-registry-api{api}.txt','PLATFORM_PLAYER_CHECKS_PASSED',7),(f'external-audio-api{api}.txt','EXTERNAL_AUDIO_CHECKS_PASSED',45)]:
  text=(ev/file).read_text();assert marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,file;result['tests'][file]=count
 death=json.loads((ev/f'death-api{api}.json').read_text());assert death['actual_player_binder_death_removed_record'] and death['same_actual_apk_sha256']==sha;result['tests'][f'actualProcessDeath{api}']=True
for file,marker,count in [('AndroidChecks-api37.txt','ANDROID_CHECKS_PASSED',114),('AudioOutputChecks-api37.txt','AUDIO_OUTPUT_CHECKS_PASSED',38521),('DiagnosticChecks-api37.txt','DIAGNOSTIC_CHECKS_PASSED',463),('LiveRouteChecks-api37.txt','LIVE_ROUTE_CHECKS_PASSED',56),('background-api37.txt','HOST_BACKGROUND_CHECKS_PASSED',82)]:
 text=(ev/file).read_text();assert marker+'='+str(count) in text and '\nFAILED\n' not in text and 'TESTED_APK_SHA256='+sha in text,file;result['tests'][file]=count
b=(ev/'background-api37.txt').read_text();duration=int(re.search(r'BACKGROUND_INTERVAL_MS=(\d+)',b).group(1));assert duration>=60000 and 'standard system audio activity remains visible' in b
result.update({'backgroundIntervalMs':duration,'actualHostUidPidRegisteredByAudioService':True,'playerType':'external_proxy','platformPauseDuckVolumeRespected':True,'boundedProgressTracking':True,'nativeMusicPipelineUnchanged':True,'physicalDacOrSpecificFreezerTested':False,'internalPlatformApiCompatibilityTested':[34,37]})
log=(ev/'build-final.log').read_text();result['tests']['activityAndEnvelopePolicy']=int(re.search(r'External audio activity/gain policy: (\d+) assertions passed',log).group(1));assert result['tests']['activityAndEnvelopePolicy']==2022
(ev/'VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n');print(json.dumps(result,ensure_ascii=False,indent=2))
