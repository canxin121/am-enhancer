# Third-party notices and modifications

The combined APK and this corresponding-source distribution are GPL-3.0-only. New integration code is also offered under GPL-3.0-only. The copyright and license notices in third-party files continue to apply. This is an independent project, not affiliated with Apple.

## QQ Music QRC compatibility codec

The optional QQ Music encrypted-lyrics reader includes a Java implementation
of a nonstandard QRC data decoder, derived in part from
`qrc-decoder` version 1.0.2 by apoint123 (2025).
Upstream npm package: https://www.npmjs.com/package/qrc-decoder
License: MIT; the corresponding full notice is retained in
`third_party/QQMusicQrc/LICENSE`. QQ Music does not endorse this module.
The code is for lyric-data interoperability only, not security encryption;
its implementation is not used to decrypt playback media.

The NetEase Cloud Music and QQ Music lyric search endpoints used by this
module are unofficial, anonymous community-observed interfaces. Their
technical accessibility is not a grant of lyrics rights or a service
availability guarantee. Apple Music is not involved in either external
request, and Apple account credentials are never supplied to them.

## NeriPlayer

Upstream: https://github.com/cwuom/NeriPlayer
Revision: `4b2ad7bf4b724aa43e78895deba99b8e9a9a7d3c`
Vendored: `third_party/NeriPlayer/modules/native/src/main/cpp/`, selected upstream build/test tools, upstream README and LICENSE.
License: GNU GPL version 3; see `third_party/NeriPlayer/LICENSE` and file headers.

Changes made October 26, 2026:

1. Rename the USB JNI binding prefix to `cn.cxits.amenhancer.NativeUsb`.
2. Permit the exact-integer repacking path for little-endian integer PCM as well as big-endian PCM; add sample-by-sample tests for widening/container changes.
3. Do not invoke upstream automatic Feature Unit unmute/unity-gain initialization. Preserve the user's existing hardware volume and mute.
4. Reject input/output sample-rate or channel mismatches, float input and precision reduction in native player preparation.
5. Add independent strict-format and sample-rate verification JNI guards in `native/strict_bridge.cpp`.
6. Build only the USB component and libusb into `libamhifi_usb.so`; do not include NeriPlayer's UI, account integrations or DSP component in the APK.

## libusb

Source is included under `third_party/NeriPlayer/modules/native/src/main/cpp/third_party/libusb/` with existing copyright notices. libusb is LGPL-2.1-or-later; a full license text is included as `COPYING` in that directory. It is statically linked into this GPL-distributed module; corresponding source and complete build configuration are supplied. No license is replaced by the module's notice.

## Xposed API 82

Compile-time dependency only, not packaged in the APK. Obtain the API from https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar and validate against `deps/SHA256SUMS`. API implementation is provided by the user's installed LSPosed/Vector framework. This source package does not redistribute the API JAR.

## Toolchains

Android SDK/NDK, Java and Python retain their own licenses and are not included in this source archive. No Apple binaries or decompiled code are redistributed here.

## Version 0.3 interface bridge and UI

The responsive UI, vector glyphs, permission-result receiver, and concrete in-memory AudioSink bridge are new GPL-3.0-only code. `bridge/stubs` contains compile-only API-shape declarations, not Apple implementation code. The stub classes are not included in either runtime DEX. `assets/legacy-sink.dex` contains only our concrete bridge class, built from corresponding source. No runtime executable code is downloaded.

Three Apple Music packages (4.9.7/1464, 5.1.1/1514, 6.5.2/1586) were used privately for signature, DEX-shape and ART interoperability tests. They and their decompiled code are not redistributed in the module or source archive.

## Version 0.3.1 host admission policy

Removed fixed host signing-certificate pinning from UI setup, Xposed admission and the USB broker. Exact Android package/UID identity, explicit USB authorization and complete live audio interface validation remain. VersionName is preferred for known release labels so distribution-specific versionCode values do not create a false mismatch. These are compatibility rules, not proof of publisher authenticity.

## 0.3.2 output-failure circuit and 6.5.3 compatibility

Added a first-fault latch, owning-looper player/session pause requests, no-consumption/non-EOS fault responses, and persistent local first-error diagnostics. Version 6.5.3/1599 was checked using a signed base APK; its class declarations and encoding constants are inspected privately, never redistributed. Tests use the real interface with synthetic PCM/control objects and injected output errors, without playing subscription media. Fixed host certificate pinning remains disabled.

## 0.3.3 playback/gain clock repair

Corrected host AudioSink volume semantics: positive attenuation no longer becomes a focus/pause gate; zero gain consumes PCM while outputting silence. The native PCM pipeline adds a bounded 64-bit fixed-point gain path, with a byte-exact bypass at unity. USB stream start state is reset after native flush; outstanding PCM without completed frames triggers a watchdog regardless of gain/queue emptiness. Hardware mute and gain are queried read-only, never raised automatically. Native output counters and gain mode are presented separately from hardware/analog verification. The separate PCM JNI test library is not included in the module APK.

## 0.3.4 Sound Check and local diagnostics

The existing host normalization gain is accepted rather than rejecting the Sound Check flag. Gain remains capped at unity for safety, with normalized/capped state explicitly reported. Added new GPL-3.0-only bounded asynchronous diagnostics, private rotating JSONL files, redaction, first-error correlation and user-selected SAF ZIP export. No global logcat capture, raw PCM, subscription data or account tokens are collected. Four 256 KiB segments and a bounded 256-entry writer queue limit retention; optional detailed counters expire after fifteen minutes.

## 0.3.5 minimal interface

Replaced decorative multi-page UI with a monochrome single page. USB selection, connection/stop, concise status and user-initiated ZIP export are visible; diagnostics controls, appearance and compatibility options are in the menu. Playback, PCM, USB protocol, permission, error protection and diagnostic storage implementations are unchanged from 0.3.4.

## 0.4.0 USB media-session volume control

Added independent 0–100 USB output level, authenticated cross-process observer/command IPC, active local MediaSession VolumeProvider routing, foreground Activity/Dialog volume keys and a transient host-window volume HUD. Native output combines the existing host normalization/focus gain with a bounded user gain. No system_server hook, accessibility service, global overlay, microphone or network permission is added. Per-device levels use existing local descriptor identity; new/reconfirmed connections start at a limited value. Other remote/Cast sessions are not overwritten.

## User-pinned version 0.1.0, host-integrated settings

At the user's explicit request, versionName is 0.1.0 and frozen; Android versionCode remains 4008 for signed overwrite compatibility and is frozen too. Historical change headings above are provenance, not new version increments. Added native Apple preference bindings, a same-UID/installed-host-authorized settings broker and a non-exported one-shot system USB/SAF helper. No Apple implementation/resource is redistributed: the host's own preference classes and resources are used at runtime. Native-rate output now prefers the highest available supported integer precision for digital attenuation, falling back without source-bit truncation. No DSD source or PCM-to-DSD quality claims are made.

## Fixed-version live route and background lifecycle repair

Added transparent AudioSink routing installed before DAC authorization, render-thread route transitions and explicit-configuration fault recovery. Added real host mediaPlayback foreground-service retention while actual USB output is playing, and pause/focus/service lifecycle provenance; no AudioTrack keepalive, focus-loss bypass or system policy disabling is used in production. Foreground-service tests use a synthetic host service and actual API37 focus/lifecycle rules. The uploaded user diagnostic is analyzed locally only and is not included in source or releases. Public version remains 0.1.0 / versionCode4008.

## Fixed-version framework external-audio activity

Added truthful registration with Android AudioService as PLAYER_TYPE_EXTERNAL_PROXY (not an AudioTrack type), tied to actual USB start, completed-frame progress, pause, flush and release. No dummy audio stream, freezer package hooks, whitelist edits, kernel/cgroup changes, or system_server scope is introduced. Framework volume/duck and pause controls are respected; unsupported commands fail conservatively. Activity metadata does not transport music PCM.

AndroidHiddenApiBypass 6.1, LSPosed, Apache-2.0: https://github.com/LSPosed/AndroidHiddenApiBypass . The exact Maven artifact and extracted classes are SHA-256 pinned in third_party/AndroidHiddenApiBypass/ORIGIN.json, and matching source plus license is retained. Only individually requested audio-interface members are accessed. Production code does not call setHiddenApiExemptions or change global hidden-api settings. Runtime ABI failure leaves existing USB/FGS behavior intact with explicit diagnostics.

## Same-version immediate USB exit repair

Allow the original Apple AudioSink to prebuffer and report readiness while paused after USB disable; the previous global hold caused a circular wait for play-before-ready. Explicit stop now revokes live USB resources and localizes media-session volume, ignores older route snapshots and late USB controls, and restores the original sink on its render Looper. The normal AudioTrack guard is scoped to active/faulted USB ownership, not a process-lifetime latch. No Bluetooth routing is forced, no system volume index changed, and no native PCM processing rewritten. Native Apple settings provides a single stop action; user playback remains paused to avoid surprise speaker output.

## Fixed-version automatic USB and manual output revision

The application now separates the user's persistent automatic-USB preference from transient device presence and a renderer lease. A serial, bounded PCM arbitration layer prevents overlapping host renderers from acquiring the same physical DAC concurrently; compatible source transitions can reuse the verified physical handle. No source mixing, fabricated completed frames or freezer-specific policy is introduced.

The vendored NeriPlayer native PCM guard now has an explicit per-handle opt-in for the existing Kaiser-windowed sinc resampler when the user selects a fixed output rate. Native-rate integer PCM remains the default; channel downmix and source-bit truncation remain rejected. Requested device rates are accepted only after existing clock/readback verification; failed targets fall back to native-source negotiation. Existing resampler source/license stays in the private corresponding source archive. Native signatures/API declarations and tests are updated; no Apple implementation, raw diagnostic upload or signing secret is included.

The volume HUD speaker silhouette and curved wave paths are original vector geometry, not a bundled Apple font/SF Symbol asset.
