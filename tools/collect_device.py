#!/usr/bin/env python3
"""Bounded, read-only ADB diagnostics. No install, grants, settings writes, log clearing or PCM capture.
Capture once while stock playback is running and again under the module; compare the two directories.
"""
import argparse,datetime,json,re,subprocess,sys
from pathlib import Path

def main():
    p=argparse.ArgumentParser();p.add_argument('--serial');p.add_argument('--out',type=Path,required=True);p.add_argument('--root',action='store_true',help='explicitly allow su for dumpsys and /proc/asound reads');p.add_argument('--pull-apk',action='store_true',help='copy the installed base APK and all split APKs for static analysis');a=p.parse_args()
    def run(args,limit=4_000_000,timeout=20):
        try:
            r=subprocess.run(args,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=timeout,check=False)
            return {'returncode':r.returncode,'text':r.stdout[:limit].decode('utf-8','replace'),'truncated':len(r.stdout)>limit}
        except subprocess.TimeoutExpired:return {'returncode':124,'text':'command timed out','truncated':False}
    devices=run(['adb','devices'])['text'];available=[line.split()[0] for line in devices.splitlines()[1:] if len(line.split())>=2 and line.split()[1]=='device']
    if a.serial and a.serial not in available:sys.exit('Selected device is not connected/authorized. Nothing collected.')
    if not a.serial:
        if len(available)!=1:sys.exit('Exactly one authorized device or --serial is required. Nothing collected.')
        a.serial=available[0]
    adb=['adb','-s',a.serial]
    a.out.mkdir(parents=True,exist_ok=True)
    commands={
        'model':['shell','getprop','ro.product.model'], 'sdk':['shell','getprop','ro.build.version.sdk'],
        'hardware':['shell','getprop','ro.hardware'], 'build_fingerprint':['shell','getprop','ro.build.fingerprint'],
        'apple_package':['shell','dumpsys','package','com.apple.android.music'],
        'audio_flinger':['shell','dumpsys','media.audio_flinger'],
        'audio_policy':['shell','dumpsys','media.audio_policy'],
        'audio_service':['shell','dumpsys','audio'], 'usb_service':['shell','dumpsys','usb'],
        'module_log':['logcat','-d','-t','1200','-s','AMEnhancer:I','*:S']}
    if a.root:
        for k in ('audio_flinger','audio_policy','audio_service','usb_service'):
            commands[k]=['shell','su','-c',' '.join(commands[k][1:])]
        commands['asound']=['shell','su','-c','cat /proc/asound/cards; cat /proc/asound/card*/stream*']
    manifest={'time_utc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'root_requested':a.root,'commands':{}}
    for name,args in commands.items():
        r=run(adb+args);(a.out/(name+'.txt')).write_text(r.pop('text'));manifest['commands'][name]=r;print(name,r)
    if a.pull_apk:
        result=run(adb+['shell','pm','path','com.apple.android.music']);(a.out/'apk_paths.txt').write_text(result['text'])
        folder=a.out/'apk';folder.mkdir(exist_ok=True)
        for index,line in enumerate(result['text'].splitlines()):
            if not line.startswith('package:'):continue
            remote=line[len('package:'):].strip()
            if not remote.startswith('/data/app/') or not remote.endswith('.apk'):continue
            dest=folder/(str(index)+'-'+Path(remote).name)
            r=run(adb+['pull',remote,str(dest)],timeout=180);print('pull',dest.name,r['returncode'])
    (a.out/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')
    print('Saved locally:',a.out,'Review/redact diagnostics before sharing; dumpsys can contain device names or playback metadata.')
if __name__=='__main__':main()
