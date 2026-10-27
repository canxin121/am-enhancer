# Verified build 0.1.0

The display version and Android versionCode are fixed at 0.1.0 / 4008. Artifact SHA-256, not an automatic patch version, identifies a revision.

APK SHA-256: `366b52446baf17f266006971e4d8ce90c9f0f08fa3e68be7079c8aa69bdc9a66`

## Executed checks

| Scope | Passed checks |
|---|---:|
| Real Apple 6.5.3 preference resources, host UID settings and SAF export | 52 |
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

Native gain and precision tests passed AddressSanitizer and UndefinedBehaviorSanitizer (2 targets). The APK signature, same-update signer, three ABIs, 24 JNI exports per ABI and 16 KB native/APK alignment were checked. There is no launcher/settings Activity. The private helper Activity hands off to system USB consent or file saving. A separate explicit-only bootstrap Activity verifies the OS-supplied Apple calling identity and grants just the control URI, so a real no-queries host can resolve the provider. It is not a settings screen or launcher. No overlay, accessibility, microphone, network or broad-storage permission was added.

Settings tests use the actual Apple 6.5.3 Preference, PreferenceCategory, SettingsFragment field/method shapes, AppTheme, row resources and view-holder binding. They render in a clearly labeled synthetic host Activity under the installed target-package UID. The ZIP was saved by the Android picker and every entry hash was checked. One-shot PendingIntent replay and missing-USB authorization were tested.

**Not verified:** actual LSPosed injection into the user’s logged-in Apple process; their ROM; physical DAC sound; independent bit-perfect or audible-quality measurement. No test claims these.

The sanitized receipt is [verification/release-0.1.0.json](../verification/release-0.1.0.json). Detailed local logs, source APKs and decompiled files remain outside Git.

## Provider visibility regression

The previous fixture's explicit query declaration has been removed. A plain independently signed host Activity with no queries and no instrumentation reproduced the exact old `Unknown authority` failure. The repaired APK passed seven access scenarios: initial bootstrap, a secondary host process, module-process restart, actual emulator reboot, spoofed unrelated caller rejection, production config/volume-observer recovery, and the before/after comparison. URI persistence is performed by production code, not required test scaffolding. USB remains unarmed and unleased after bootstrap. The native settings flow and actual ZIP save were re-run on the exact revised APK, with 52 checks.

See [provider-visibility-fix.json](../verification/provider-visibility-fix.json) and [repair explanation](PROVIDER_VISIBILITY_FIX.md).
