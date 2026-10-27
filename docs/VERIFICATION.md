# Verified 0.1.0 live-route/background revision

VersionName and versionCode remain fixed at **0.1.0 / 4008**. This revision is identified by commit and artifact digest.

APK SHA-256: `4056ccfd3aef57a08698d5e7621ceca6d02ef264e5861b33db7132660df5bf5f`

| Executed test | Result |
|---|---:|
| Existing renderer -> USB -> normal route, actual Apple ABI and production PCM | 54 checks |
| Actual Android host-like foreground service, background/screen-off, buffering and focus | 79 checks / 66.052 seconds |
| Four Apple versions: audio/player/seek/service/focus ABI | 114 checks |
| Sound Check, production PCM sample gain and media clock | 38,521 checks |
| Log privacy/rotation/ZIP and stale-revision fault rejection | 463 checks |
| Log survival after process restart | 1 check |
| Native Apple settings and actual system ZIP save | 52 checks |
| Retained output-failure protections | 4 cases × 200 retries |
| No-queries provider visibility repair | 7 scenarios including actual emulator reboot |
| Java playback core | 12,468 assertions |
| Native-rate output selection / USB gain scale | 15 / 1,983 assertions |
| Exact integer PCM and gain pipeline | 286,720 bytes / 288,681 checks |

All runtime receipts above validate the exact APK digest. Native precision and gain tests passed ASan/UBSan. Same signature, 3 native ABIs, JNI exports and 16 KB ELF/APK alignment were rechecked. No version increment, standalone settings Activity, global system hook or new runtime permission was added.

The separate module-UID controller-only fixture (without a host foreground service) passed 22 native/direct-controller checks but did **not** receive background/screen-off volume keys. This limitation remains explicitly reported. The real host-like foreground-service test separately passed actual background/screen-off key dispatch. These are different test scopes, not interchangeable success counts.

The route test does not restart the process, keeps ordinary output untouched before authorization, switches at renderer boundaries, avoids a second encoder-delay trim, preserves gain and sample-clock progression, pauses before returning to normal output and allows recovery only after explicit user configuration.

The background test uses production lifecycle code, a synthetic host Service and real Android17 focus/foreground APIs under the test audio-hardening mode. It holds foreground state over buffering and genuinely honors competing focus/pause. USB-playing/lease state and DAC endpoints are simulated. The command changes only the owned emulator, not production behavior or a user's device.

**Not verified:** end-to-end LSPosed injection into the user's real Apple process; their ROM's exact pause cause; actual long-duration physical DAC output; analog or bit-perfect measurements. The uploaded log demonstrated progressing USB before ordinary SINK_PAUSE, but did not record who initiated it. Raw user diagnostics stay outside Git and Release attachments.

Machine-readable receipts: [release](../verification/release-0.1.0.json), [live-route/background](../verification/live-route-background.json), [provider visibility](../verification/provider-visibility-fix.json).

Implementation and update instructions: [LIVE_ROUTE_AND_BACKGROUND.md](LIVE_ROUTE_AND_BACKGROUND.md).
