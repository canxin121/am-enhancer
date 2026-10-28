# Apple Music version-independent compatibility policy

## What changes

The four historical interface-checked releases (`4.9.7`, `5.1.1`, `6.5.2`,
`6.5.3`) retain their release metadata labels. Those labels **do not bypass**
reflection and audio-interface validation. Other Apple Music versions, including
new build codes and unknown version names, are **automatically eligible for a
bounded runtime probe**. They are never described as validated releases merely
because the version check no longer blocks them.

The installed app must still have the exact `com.apple.android.music` package
name and run under its actual Android UID for module IPC. No signing-certificate
pin, global Xposed hook, external whitelist, or Apple private data collection is
introduced.

For every discovered Apple renderer class, the module requires:

1. A complete legacy ExoPlayer-2 `AudioSink` interface matching the concrete
   bridge's implemented signatures. Additional **default** interface methods
   are allowed; added abstract methods or changed/missing signatures are not.
2. One unambiguous, correctly typed `AudioSink` instance field (named
   `audioSink` or uniquely found by type, including inherited fields).
3. The verified Sound Check, input-format and vocal-state guard fields. The
   strict USB adapter must still evaluate source content, vocal attenuation,
   channel count, PCM format and runtime errors as before.
4. An actual `DefaultAudioSink` instance on a constructed renderer; the module
   never substitutes a sink for an arbitrary object or a different playback ABI.

Only after every check passes is the transparent router installed. Rejected
candidates leave ordinary playback untouched while USB is off; if USB was
selected, the module faults/pauses rather than silently starting Java media
`AudioTrack` on the device speaker. User off remains an immediate restoration
path. No automatic retry-loop, bypass of platform USB permission, or force
restart is added.

Native Apple settings try a small, Apple-only list of fragment names and
structurally distinguish multiple observed AndroidX preference ABI profiles:
the 4.9.x/5.1.x `L/K/H` title/summary/enabled method layout, the 6.5.x
`K/J/G` layout, different field maps within older releases, and standard
AndroidX method names when present. Profile selection reads actual class
members, **not** a hard-coded Apple version range. Missing or ambiguous
preference fields fail closed **only for our settings rows**.
The former `尝试未验证版本` switch is replaced by informational compatibility
status and a diagnostic-summary action; safe automatic probing is not opt-in.

## Limitations and how to test a new release

A new Apple version may change from ExoPlayer 2 to another sink ABI, obfuscate
required Sound Check or vocal-state fields, or move to an entirely new renderer.
Those changes need a separately validated adapter, not a guessed version entry.
The fallback preserves normal Apple Music output while USB is off and refuses
unsafe USB takeover. Audio, volume, source sampling rate and actual DAC output
remain unverified until exercised on a real device.

Build with `bash build.sh` and the pure-Java structure tests included in that
script; compile Android instrumentation with `bash tests/android/build-test.sh`.
On an isolated emulator (never commit test Apple APKs), run `AndroidChecks`
with `versions=4.9.7,5.1.1,6.5.2,6.5.3`, plus `PolicyChecks` for the unknown
`9.9.9` fixture and `UsbExitTransactionChecks`. In this implementation,
Android 14 passed **154** actual-classloader audio and settings ABI checks
across those four APKs. Synthetic package policy tests passed **8** (absent),
**14** (known), and **15** (unknown) assertions. A separately instrumented
UI test needs an appropriately signed host fixture; do not bypass Android's
instrumentation-signature requirement. These checks compare the real
classloader ABI and bounded renderer discovery, not playable media. Confirm
`AUDIO_COMPAT_ACCEPTED` or `AUDIO_COMPAT_REJECTED`, `AUDIO_COMPAT_PROBE_READY`
status and `compatibilityPolicy` in exported diagnostics; absence of errors in
static tests must **never** be called proof of actual USB output.

`versionName=0.1.0` / `versionCode=4008` belong to **AM Enhancer**, not the
Apple Music host, and remain pinned. Distinguish same-version builds by source
commit and signed APK SHA-256.
