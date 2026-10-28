#!/usr/bin/env python3
"""Generate all Android and repository image variants from the user-selected red music icon.

The source is a lightly compressed, color-accurate rendition of the selected image;
no old AM monogram is reused. Run this script after changing the selected icon.
"""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
from hashlib import sha256
import math
ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/'branding/user-selected-icon.webp'
EXPECTED='62702ae06b60887c168481c2d4307e69636ee9c76a317c536a4a46648b781ea9'
assert sha256(SOURCE.read_bytes()).hexdigest()==EXPECTED,'Selected icon source was unexpectedly changed'
with Image.open(SOURCE) as image:
 image.load()
 assert image.size==(384,384)
 base=image.convert('RGBA')
res=ROOT/'app/src/main/res'
root=res/'drawable-nodpi';root.mkdir(parents=True,exist_ok=True)
(base.resize((432,432),Image.Resampling.LANCZOS)).save(root/'am_enhancer_adaptive_artwork.png',optimize=True)
base.save(root/'am_enhancer_full.png',optimize=True)
# Extract the existing music-note silhouette for Android themed monochrome icons.
# Only central near-white note pixels, excluding the white exterior of the selected squircle.
from PIL import ImageFilter
mask=Image.new('L',base.size,0);pix=base.load();m=mask.load();c=192
for y in range(384):
 for x in range(384):
  distance=(x-c)*(x-c)+(y-c)*(y-c)
  if distance>132*132:continue
  rr,gg,bb,_=pix[x,y]
  m[x,y]=int(max(0,min(255,(min(gg,bb)-158)*3.8)))
# Preserve sharp note edges, not the red badge or outer pale rounded-square edges.
mono=Image.new('RGBA',base.size,(255,255,255,0));mono.putalpha(mask)
mono.resize((432,432),Image.Resampling.LANCZOS).save(root/'am_enhancer_monochrome.png',optimize=True)
# Standard legacy Android launcher densities, including older round-icon launchers.
sizes={'ldpi':36,'mdpi':48,'hdpi':72,'xhdpi':96,'xxhdpi':144,'xxxhdpi':192}
for density,size in sizes.items():
 folder=res/('mipmap-'+density);folder.mkdir(parents=True,exist_ok=True)
 resized=base.resize((size,size),Image.Resampling.LANCZOS)
 resized.save(folder/'ic_launcher.png',optimize=True)
 circle=Image.new('L',(size,size),0);draw=ImageDraw.Draw(circle);draw.ellipse((0,0,size-1,size-1),fill=255)
 rounded=resized.copy();rounded.putalpha(circle)
 rounded.save(folder/'ic_launcher_round.png',optimize=True)
# Android 8+ adaptive icons allow each device launcher to apply its own mask. The
# artwork stays intact around the central note and the OS clips only outer edges.
xml='''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
 <background android:drawable="@color/am_enhancer_icon_background"/>
 <foreground android:drawable="@drawable/am_enhancer_adaptive_artwork"/>
 <monochrome android:drawable="@drawable/am_enhancer_monochrome"/>
</adaptive-icon>
'''
folder=res/'mipmap-anydpi-v26';folder.mkdir(parents=True,exist_ok=True)
(folder/'ic_launcher.xml').write_text(xml)
(folder/'ic_launcher_round.xml').write_text(xml)
colors=res/'values/am_enhancer_brand.xml'
colors.write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources><color name="am_enhancer_icon_background">#DF102D</color></resources>\n')
# Source-backed README and release artwork. No synthetic replacement of the selected art.
art=ROOT/'docs/assets';art.mkdir(parents=True,exist_ok=True)
base.resize((512,512),Image.Resampling.LANCZOS).save(art/'am-enhancer-icon.png',optimize=True)
base.resize((1024,1024),Image.Resampling.LANCZOS).save(art/'am-enhancer-icon-large.png',optimize=True)
base.resize((64,64),Image.Resampling.LANCZOS).save(art/'am-enhancer-favicon.png',optimize=True)
# Optional GitHub repository social preview, to be applied in repository Settings.
width,height=1280,640
preview=Image.new('RGB',(width,height),'#FBFBFD')
canvas=ImageDraw.Draw(preview)
canvas.rounded_rectangle((18,18,width-19,height-19),radius=32,fill='#F6F6F8')
icon=base.resize((440,440),Image.Resampling.LANCZOS)
preview.paste(icon,(82,98),icon)
try:
 title=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',67)
 small=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',29)
except OSError:
 title=ImageFont.load_default();small=ImageFont.load_default()
canvas=ImageDraw.Draw(preview)
canvas.text((558,222),'AM Enhancer',font=title,fill='#1C1C1E')
canvas.text((561,322),'Enhance Apple Music on Android',font=small,fill='#58585F')
canvas.rounded_rectangle((562,398,709,406),radius=4,fill='#DF102D')
logo=ROOT/'.github/branding';logo.mkdir(parents=True,exist_ok=True)
preview.save(logo/'social-preview.png',optimize=True)
manifest=ROOT/'app/src/main/AndroidManifest.xml'
s=manifest.read_text()
old_manifest_icon='android:icon="@drawable/app_icon"'
new_manifest_icon='android:icon="@mipmap/ic_launcher" android:roundIcon="@mipmap/ic_launcher_round"'
if old_manifest_icon in s:s=s.replace(old_manifest_icon,new_manifest_icon)
else:assert new_manifest_icon in s,'Unexpected launcher icon in manifest'
manifest.write_text(s)
old=res/'drawable/app_icon.xml'
if old.exists():
 assert 'M15,72' in old.read_text(),'Unknown old icon vector; do not remove without review'
 old.unlink()
readme=ROOT/'README.md';s=readme.read_text();needle='# AM Enhancer · 0.1.0'
assert needle in s
image_html='<p align="center"><img src="docs/assets/am-enhancer-icon.png" alt="AM Enhancer selected music icon" width="132"></p>'
if image_html not in s:s=s.replace(needle,image_html+'\n\n'+needle,1)
readme.write_text(s)
print('SOURCE_SHA',EXPECTED)
print('ANDROID_DENSITIES',sizes)
print('TOTAL_BRAND_VARIANTS',len(list(res.rglob('ic_launcher*.png')))+len(list(res.rglob('ic_launcher*.xml')))+len(list(art.glob('am-enhancer-*'))))
print('GITHUB_PREVIEW',logo/'social-preview.png')
