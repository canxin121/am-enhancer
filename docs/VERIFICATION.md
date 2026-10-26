# Verified build 0.1.0

The display version and Android versionCode are fixed at 0.1.0 / 4008. Artifact SHA-256, not an automatic patch version, identifies a revision.

APK SHA-256: `241859955eab8c44d5b5555548cd5f3cb92d1245725ce027230e5a1772f7d337`

## Executed checks

| Scope | Passed checks |
|---|---:|
| Real Apple 6.5.3 preference resources, host UID settings and SAF export | 46 |
| Four actual Apple versions, ART audio/player interfaces | 98 |
| Production native PCM, Sound Check and clock/seek cases on API37 | 38,521 |
| Log rotation, redaction and ZIP integrity | 462 |
| Log history after process restart | 1 |
| Existing background/screen-off volume without module launcher | 25 |
| Java playback core | 12,468 |
| Native-rate integer output candidate policy | 15 |
| USB user-volume scale | 1,983 |
| Exact unity PCM comparison | 286,720 bytes |
| Actual integer PCM gain/consumption | 288,681 checks |

Native gain and precision tests passed AddressSanitizer and UndefinedBehaviorSanitizer (2 targets). The APK signature, same-update signer, three ABIs, 24 JNI exports per ABI and 16 KB native/APK alignment were checked. There is no launcher/settings Activity. The private helper Activity only hands off to system USB consent or file saving. No overlay, accessibility, microphone, network or broad-storage permission was added.

Settings tests use the actual Apple 6.5.3 Preference, PreferenceCategory, SettingsFragment field/method shapes, AppTheme, row resources and view-holder binding. They render in a clearly labeled synthetic host Activity under the installed target-package UID. The ZIP was saved by the Android picker and every entry hash was checked. One-shot PendingIntent replay and missing-USB authorization were tested.

**Not verified:** actual LSPosed injection into the user’s logged-in Apple process; their ROM; physical DAC sound; independent bit-perfect or audible-quality measurement. No test claims these.

The sanitized receipt is [verification/release-0.1.0.json](../verification/release-0.1.0.json). Detailed local logs, source APKs and decompiled files remain outside Git.
