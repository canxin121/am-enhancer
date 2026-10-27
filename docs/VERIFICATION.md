# Current generic external-playback repair

VersionName/Code remain **0.1.0 / 4008**. Current exact signed APK SHA-256: `970d35c795ae81963c27a3117dfb9d7256545a2ec4198d03c083f7dcec50625d`.

Build: `847985f836865d1c3072af7ec43daaca7df59c7f8d7194b11973ff7e022f11d1`; source `7516460d55a67f0e1fd574801010f1a7b5449e6f`; GitHub Actions run `40476283068`. Original-key local signing verified that cloud-compiled ZIP payload was unchanged.

API34 and API37 each passed 7 actual AudioService lifecycle checks and 45 host UID/native-PCM/callback checks. Real process-death cleanup was separately observed on both. The default hidden API policy stayed unchanged. A temporary test-only routing permission allowed control through the actual AudioService-issued PlayerProxy; it was dropped afterward, and is not a production permission.

The exact APK also passed API37 actual Apple interface114, production PCM38521, diagnostics463, existing-renderer route56, native Apple settings/actual ZIP save55, four failure cases ×200 retries, and82 actual Android foreground/focus/background checks over66.087seconds. Pure bounded activity/gain policy tests:2022.

No NoActive-specific code, whitelist changes, silent AudioTrack or native sample-pipeline rewrite is included. External audio registration is truthful and withdraws when idle/paused/released/stalled. It is not a promise to overrule a root freezer that ignores active playback, nor a claim of physical DAC or real LSPosed/user-ROM validation.

Receipt: [external-platform-playback.json](../verification/external-platform-playback.json). Implementation: [EXTERNAL_PLAYBACK_ACTIVITY.md](EXTERNAL_PLAYBACK_ACTIVITY.md).

The earlier sections below are historical, not the current build.

---

# Current runtime-identity repair

Current signed cloud APK: `7a31667a07d71823180b7093b2ec8b34a5124aa170b1301baf9c07ec99bfa9f3`.

Build identity: `016207f58a06ecba561f463c3d650d8ece06b727b7a04939c87aced5e9ba5345`; actual compiled source commit `8f19e0aace7a8beaf4c395005124cc7984bba4d0`, Actions run `40469039088`. Version stays0.1.0/4008. The source commit is not inferred from the version name.

Exact signed-APK runtime checks: live config notification/router56, foreground-before-PCM and background/screen-off80 (66.032seconds), actual Apple native settings/stale-build/ZIP55, four-version ABI114, native PCM38521, diagnostics463 plus reopen1. Previous fault protection scenarios were rerun against this APK. The exported diagnostic ZIP was independently checked to contain this exact installed APK hash and matching executing build ID.

See [runtime-identity-fix.json](../verification/runtime-identity-fix.json). Tests use synthetic host service/USB endpoints; they do not claim the user's actual LSPosed/ROM/DAC has been measured. The new uploaded log demonstrated the older injection code path, but cannot by itself distinguish an old installation from a stale framework module cache. Raw user logs are not included.

The receipts below are historical, not the current build.

---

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
