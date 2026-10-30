# Physical-device continuation: header binding and Epoxy refresh

2026-10-29. Main workspace: Mac. RMX3125 / Android 11 API 30 / arm64-v8a; Apple Music 6.5.3 / 1599. Media speaker volume was explicitly set and read back as 0; playback remained paused. No songs were played or switched.

## Observed baseline

Installed/injected source was 536a4aa, BuildStamp 962201b1a60fb75491c837808a16dd9bb201def3991fb1602fcf42588b7fcc11, not the current branch HEAD. The public artist search row still displayed Li Ronghao. The no-root contentDiagnostics Provider returned bounded redacted records successfully. Three live render_controller_refresh failures identified Epoxy a0.a rejecting a direct RecyclerView notification. Private diagnostics remain in ignored build/device-live directories.

## Production changes

Commit 4c92b5e adds resource-scoped artist and album header bindings. Twenty-four field descriptors and ten hooks were verified against the installed APK SHA; header fixtures pass 53 synthetic assertions. No global TextView hook, model hash mutation, or stale setData replay is used.

The follow-up fix uses the audited controller notifyModelChanged(int) for valid, unique currently visible positions only. The host API owns its observer guard. Pending host model work, adapter changes, hidden views and invalid positions are checked; one pass is limited to 64 rows and pending retries to three. LOAD_MORE is not replayed.

The strict fixture rejects direct adapter notifications, reproducing the real failure. Old production code failed; the fix passed 62 assertions plus 27 release-gate checks. This is regression evidence, not real UI acceptance.

## Pending live acceptance

Signing and installation, injected BuildStamp, search/artist/album/library/download views, cold-start offline metadata and lyrics, and R01-R18 require separate evidence. Biography/editorial text is not covered by the three-name cache and remains a distinct gap. HTTP success alone never proves target-language text.

## Final state for source fe0b789

All three isolated build exits (production, Android test APK and protected-payload capsule) were 0. Artifact BuildStamp: `5186d36ac0ae5a122f5deda70158a2aabc94dfc29d020443dc4f849a8603fe02`. This is the built artifact, NOT a verified injected DEX.

The combined remote transfer/signing tool invocation was blocked by the safety check before execution. It was not retried through an alternative route. The temporary TLS listener was stopped and its ephemeral credentials removed. The original APK signer remains on the server; Mac has no configured original signer. No new signing key was generated. No signed fe0b789 APK exists, and the phone was not updated or force-stopped. Its old injected build remains separately recorded in the evidence JSON.

The no-root Provider capture and the final snapshot worked. The long capture was intentionally stopped; no future delivery is promised. Speaker media volume was confirmed as 0 and the session remained paused. There was no playback, track selection, app-data clearing, download removal or DRM modification command.

Every R01-R18 new-build acceptance item is explicitly NOT_RUN_SIGNING_BLOCKED in `evidence/content-language-device-validation-fe0b789.json`. The old search and library observations are baselines, not new-build passes. Biography/editorial localization, independent field availability, complete library display and cold-start offline behavior are still unverified/uncompleted.

### Rootless diagnostic commands

```sh
# Use the currently authorized physical-device serial.
python3 tools/capture_content_language.py --source provider --serial "$SERIAL" \
  --seconds 300 --interval 2 --output "build/device-live/manual-$(date +%Y%m%d-%H%M%S)"

adb -s "$SERIAL" logcat -v threadtime -s 'AMEnhancer:I' '*:S'
```

The capture manifest sourceCommit describes the collector checkout; actual injected identity must be taken from each event's `build` and `commit` fields. Do not conflate them.

## 2026-10-29 follow-on: signed album, performance and regional-feed build

The earlier signing block above is historical. The current authorized original signing facility successfully produced and returned the new module. No APK signing key was exported and no replacement APK certificate was created.

Production commit: `e162466f73b74c06b0a7a6b757cbe492de2eb566`. The later `925d399e45f84af08d8e850cd78db97b60f1b1fb` changes only the Python ADB collector and its tests; it does not change Android production payload. The branch remains private and both commits were pushed to the original branch.

All three isolated build exits were 0. The signed Mac artifact is:

```text
/Volumes/Rc20/Projects/am_enhance_project/build/device-live/signed-e162466-20261029/am-enhancer-0.1.0.apk
SHA-256: 90c3787be3182e7aa20cb469dc5e0166349cdfbe3807b3b149efe340a5510421
BuildStamp: 4734637feeae49e5f3d27a75745903cec69c25d06a84687f1acae9ae6e86754e
```

Independent Mac checks confirmed `cn.cxits.amenhancer`, fixed `0.1.0` / `4008`, original certificate `e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5`, v3 verification and 16 KiB alignment. All 32 unsigned/signed entry payloads were identical; all 30 protected base entries were unchanged. The 17 icon checks passed on the signed APK. The one-shot transfer listener and its temporary credentials were cleaned up.

The actual phone was reverified as RMX3125, Android 11 / API 30 / arm64-v8a, Apple Music 6.5.3 (1599), with the audited base APK SHA unchanged. At the preinstall check its media state was PLAYING (3), active speaker volume 0, host PID 32372. No playing-host termination was performed. This signed e162466 build is **not installed or verified injected** yet; it awaits the user's nonplaying-host condition.

The installed module hash still matches the previously installed 399a528 build. Its prior successful live capture contains 13,065 events with the exact `d66a644e97fda057700b4f3e6ae2ea8629f670b0e8ef31ad50c4ff644fa282ce` BuildStamp and 13,064 with the 399a528 source commit. That build displayed the public artist name 李荣浩, official Chinese biography, and Chinese Top Songs names/credits on multiple views, with significant queue delay. These observations are not e162466 acceptance.

The latest old-host Provider attempt returned `Could not find provider: cn.cxits.amenhancer.config` despite an installed/enabled package and a registered/published provider. Tag-filtered logcat remained readable and contained CONFIG_REFRESH_FAILED events. No framework or app configuration was reset to work around it; cause and normal reconnect behavior remain to be checked after the paused update.

Production changes and synthetic tests are described in `CONTENT_LANGUAGE_ALBUM_PERFORMANCE_AND_REGIONS.zh-CN.md` and the linked sanitized audits. The signed delivery receipt, observed host state, diagnostic failure and all 18 new-build statuses are in `evidence/content-language-device-validation-e162466.json`. Every R01-R18 new-build device item is currently **NOT_RUN_HOST_PLAYING**. New Hook installation/hits, actual page text, latency improvement, complete rebuild, independent lyric output, and existing-download cold/offline reads have not been claimed.

## 2026-10-30 — High-concurrency/cache build 2d80012

Production commit `2d800120da74716f58bb577f864d4505b0c052c5` has been pushed to the original private branch. It increases independent visible resources to 16 and shares a 32-lease foreground transport budget across primary and supplementary reads. Source/target documents overlap; validated field documents become shareable immediately; proved new source aliases reuse complete persistent language results without another metadata fetch. Details and safety boundaries are in `CONTENT_LANGUAGE_HIGH_CONCURRENCY_CACHE.zh-CN.md`.

The full isolated module build, Android test-APK build, and protected capsule all exited 0. The canonical **unsigned** APK has SHA-256 `2339c2167df06eaab2566f8dcf8624e295752a40e81b8617e4c65f27ca0a9d01`, BuildStamp `3a2e83b7775bd0f814c9e77973fc4fbb400df7301a96dba3b9e6b04d43ae5e6d`, fixed version 0.1.0 / 4008, 16 KiB alignment, 17 icon checks, and 30 unchanged protected entries. Runtime/disk and failure-isolation gates passed, together with 26 repeated concurrency/cache runs. These use synthetic network/host responses and do not establish device latency.

Device inspection verified RMX3125 / Android 11 / Apple Music 6.5.3 (1599), paused speaker output at media volume 0, and actual old host injection `24b2d2c` / `707f2040b34fed1f331384d45d7a61630fb17500c11f5599954b6618850ca67f`. The installed module signer is `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`, which differs from the explicitly required original signer. This stage generated no key, exported no key, uninstalled nothing, and did not sign/install/restart the host. New-build R01–R18 are individually **NOT_RUN**, not inherited passes. Exact artifact and device boundaries are in `evidence/content-language-device-validation-2d80012.json`.

## 2026-10-30 — Signing authorization updated (supersedes old signer requirement)

The user subsequently authorized signing AM Enhancer development APKs with a normally available development certificate, **without retaining the historical original certificate**. Earlier references to the old certificate and prior refusal/blocked-signing evidence remain historically accurate, but are no longer a current project constraint. The previously built `2d80012` module remains an unsigned artifact until a later receipt proves otherwise.

Android's package-signature rules are independent of this user preference: replacing an installed APK in place ordinarily requires a compatible installed signer. First verify the live module signer and any legitimately accessible development signing identity. Prefer a matching signer to preserve module preferences and LSPosed scope. A different signer is permitted for a new installation; do not represent an incompatible APK as a successful update, bypass signature checks, or silently uninstall the old module. If removing the module would be necessary, explain its app-data and LSPosed-scope consequences and obtain specific consent before doing so. Never uninstall or clear Apple Music, delete downloads/DRM/TTML, or export private keys.

After signing, independently verify APK package, fixed version `0.1.0 / 4008`, signer fingerprint, v2/v3 signatures, ZIP 16 KiB alignment, BuildStamp/source commit, red-note icon, and unchanged protected native/bridge payload. Installation success, actual host injection, real UI text/latency, and offline cold start each require separate evidence. Keep media volume 0 and do not play, skip, or resume tracks. See `AM_ENHANCER_IDENTITY_AND_UPDATES.md`, `CONTENT_LANGUAGE_HIGH_CONCURRENCY_CACHE.zh-CN.md`, and `AM_ENHANCER_NEXT_AI_HANDOFF_2026-10-30.zh-CN.md`.
