#!/usr/bin/env python3
"""Fail when any AM Enhancer Android launcher/USB chooser variant still uses old AM artwork."""
from pathlib import Path
import hashlib,os,struct,subprocess,sys,zipfile
root=Path(__file__).resolve().parents[1]
if len(sys.argv)!=2:raise SystemExit('Usage: python3 tools/verify_icon_branding.py module.apk')
apk=Path(sys.argv[1]).resolve()
source=root/'branding/user-selected-icon.webp'
expected='62702ae06b60887c168481c2d4307e69636ee9c76a317c536a4a46648b781ea9'
assert hashlib.sha256(source.read_bytes()).hexdigest()==expected,'User-selected icon source SHA changed'
assert not (root/'app/src/main/res/drawable/app_icon.xml').exists(),'Old AM monogram still exists'
for path in ('docs/assets/am-enhancer-icon.png','docs/assets/am-enhancer-icon-large.png','docs/assets/am-enhancer-favicon.png','.github/branding/social-preview.png'):
 assert (root/path).is_file(),path
assert 'docs/assets/am-enhancer-icon.png' in (root/'README.md').read_text()
bt=Path(os.environ.get('ANDROID_SDK_ROOT','/home/canxin/Programs/Android'))/'build-tools'/os.environ.get('AMHIFI_BUILD_TOOLS_VERSION','34.0.0')
badge=subprocess.check_output([str(bt/'aapt'),'dump','badging',str(apk)],text=True)
assert "name='cn.cxits.amenhancer'" in badge and "versionName='0.1.1'" in badge and "versionCode='4009'" in badge
assert "application: label='AM Enhancer' icon='res/mipmap-anydpi-v26/ic_launcher.xml'" in badge
expected_paths=[]
for density,dimension in [('ldpi',36),('mdpi',48),('hdpi',72),('xhdpi',96),('xxhdpi',144),('xxxhdpi',192)]:
 for suffix in ('','_round'):
  expected_paths.append((f'res/mipmap-{density}-v4/ic_launcher{suffix}.png',dimension))
for name in ('ic_launcher.xml','ic_launcher_round.xml'):
 expected_paths.append((f'res/mipmap-anydpi-v26/{name}',0))
for name in ('am_enhancer_adaptive_artwork.png','am_enhancer_full.png','am_enhancer_monochrome.png'):
 expected_paths.append((f'res/drawable-nodpi-v4/{name}',432 if name!='am_enhancer_full.png' else 384))
with zipfile.ZipFile(apk) as z:
 assert z.testzip() is None
 for name,size in expected_paths:
  assert name in z.namelist(),('Missing logo',name)
  data=z.read(name)
  if size:
   assert data[:8]==b'\x89PNG\r\n\x1a\n',('Not a PNG',name)
   x,y=struct.unpack('>II',data[16:24]);assert (x,y)==(size,size),(name,x,y,size)
   assert len(data)>500,('Unexpectedly empty icon',name)
 assert not any('app_icon.xml' in x for x in z.namelist()),'Obsolete AM vector survived resource packaging'
print('AM_ENHANCER_ICON_RESOURCES_PASSED='+str(len(expected_paths)))
print('USER_SELECTED_ICON_SHA256='+expected)
print('APK_SHA256='+hashlib.sha256(apk.read_bytes()).hexdigest())
