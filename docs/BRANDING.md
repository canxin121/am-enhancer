# AM Enhancer · selected app and repository icon

**Source:** the user-selected red-gradient music-note picture (rounded-square red
background, two soft concentric sound rings, one white musical note). This is
not a new design or the previous black “AM” monogram.

Original attachment: the supplied 1254 × 1254-pixel red music-note PNG,
SHA-256 `c4923f73578fa1c4348844ff726379afcc3e41c7a38839a86f63fa70a9464ee6`.
To keep Git and APK resources lightweight, the committed generating source is a
visually equivalent 384 × 384 WebP encoding at
`branding/user-selected-icon.webp`, SHA-256
`62702ae06b60887c168481c2d4307e69636ee9c76a317c536a4a46648b781ea9`.
The uncompressed original remains with the user.

`tools/render_brand_icons.py` generates all variants without re-illustrating the
artwork:

- Six Android legacy PNG densities: ldpi, mdpi, hdpi, xhdpi, xxhdpi, xxxhdpi.
- Matching Android round-icon PNGs for older launchers.
- Android 8+ adaptive launcher and round-icon resources, with a separate
  foreground and Android 13+ themed monochrome musical-note mask.
- The original-style full-color resource for the app/USB-device chooser.
- The private project README icon, large icon, favicon and GitHub social-preview
  artwork. The public APK-only repository uses the same README icon and preview.

The Android manifest uses `@mipmap/ic_launcher` and
`@mipmap/ic_launcher_round` for the application. The USB attach Activity
inherits that icon, including the Android system USB permission chooser and
LSPosed's module listing. The former `drawable/app_icon.xml` (black “AM”)
is removed. App identity remains **AM Enhancer / cn.cxits.amenhancer**, with
**versionName 0.1.0 and versionCode 4008 unchanged**. No USB playback or
native audio code changes belong to this update.

Check generated files and the APK with
`python3 tools/verify_icon_branding.py dist/am-enhancer-0.1.0.apk`; the
`IconBrandingChecks` Android instrumentation confirms actual launcher and USB
chooser drawables, red/white pixels, themed support and all six densities on
Android 14 and Android 17. Android launchers may cache icons until the
launcher or device is refreshed.

**GitHub limitation:** uploading `.github/branding/social-preview.png` to a
repository does not activate GitHub's custom social preview. Its owner must
upload the provided 1280 × 640 PNG under **Settings → General → Social preview**
in the GitHub web UI; the GitHub repository itself has no independent profile
avatar (the account avatar is intentionally untouched). README headers take
effect immediately on push.
