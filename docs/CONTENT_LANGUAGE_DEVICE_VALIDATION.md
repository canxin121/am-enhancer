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
