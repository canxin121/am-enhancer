# Apple Music version-independent compatibility policy

## What changes

The four historical interface-checked releases (`4.9.7`, `5.1.1`, `6.5.2`,
`6.5.3`) retain their release metadata labels. The other builds in the matrix
with an accepted renderer are recognized by the measured version name and
build code. Every release is eligible for the same bounded runtime probe,
which must validate the actual renderer and sink before routing audio.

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

Native Apple settings probe the actual AndroidX preference members and the
root settings fragment's resume, pause and stop callbacks. The switch uses the
host's Sound Check widget type and layout whenever the host supplies that row.
The persistence flag is resolved together with the two widget resource fields.
Changing the module switch's confirmed state leaves the host's preference
persistence intact. Apple Music 7.0 uses its Compose settings models.

The pronunciation fix selects the word binder by exact build and checks the
Flexbox alignment fields and lyric resource IDs. It applies only to the host's
annotated rows. Apple Music 5.0.0 builds 1490 and 1494 have different binders
and settings fragments.

Legacy content in 6.5.2 and 6.5.3 also requires a matching catalog and native
inventory profile. The tested 6.5.2 APK has a different ABI from the earlier
audited sample. When its profile fails discovery, the module reports
`UNSUPPORTED_HOST_ABI` and retains Apple's normal names and requests.

## Verified APK interfaces on Android 15

Each row uses an Apple-signed `com.apple.android.music` APK. The harness reads
the real DEX and resources through a read-only classloader. It builds and
removes the module's category using the archived AndroidX widgets and settings
XML, or builds the Compose model on 7.0. It also checks player lifecycle
members and exercises the concrete audio bridge against every accepted sink
interface. Playback and signed-in surface checks on a phone are separate.

| Apple Music | Native settings | USB renderer and bridge | Pronunciation layout | Metadata and lyric source boundaries |
|---|---|---|---|---|
| 4.0.0 / 1239 | AndroidX | Rejected. Required Sound Check state is absent | Earlier lyric layout | Earlier TTML parser |
| 4.8.1 / 1397 | AndroidX | Rejected. Required Sound Check state is absent | Earlier lyric layout | Native translation interface is absent |
| 4.9.7 / 1464 | AndroidX | Accepted | Earlier lyric layout | Native translation interface is absent |
| 5.0.0 / 1490 | AndroidX | Accepted | Word binder `x.g0` | Native parser resolves. The legacy fragment projection is unavailable |
| 5.0.0 / 1494 | AndroidX | Accepted | Word binder `z.g0` | Native parser resolves. The legacy fragment projection is unavailable |
| 5.1.1 / 1514 | AndroidX | Accepted | Word binder `x.g0` | Native parser resolves. The legacy fragment projection is unavailable |
| 5.2.0 / 1541 | AndroidX | Accepted | Word binder `C.g0` | Native parser resolves. The legacy fragment projection is unavailable |
| 5.2.1 / 1545 | AndroidX | Accepted | Word binder `z.g0` | Native parser resolves. The legacy fragment projection is unavailable |
| 6.5.0 / 1580 | AndroidX | Accepted | Word binder `z.g0` | Native lyric methods resolve. Catalog and inventory profile unavailable |
| 6.5.1 / 1583 | AndroidX | Accepted | Word binder `A.g0` | Native lyric methods resolve. Catalog and inventory profile unavailable |
| 6.5.2 / 1586 | AndroidX | Accepted | Word binder `z.g0` | Native lyric methods resolve. Catalog and inventory profile unavailable on this APK |
| 6.5.3 / 1599 | AndroidX | Accepted | Word binder `A.g0` | Native lyric methods and audited catalog and inventory profile resolve |
| 7.0.0 / 1614 | Compose | Accepted | Word binder `x.c0` | Native lyric fragment and authorized catalog client resolve |
| 7.0.1 / 1622 | Compose | Accepted | Word binder `A.c0` | Native lyric fragment and authorized catalog client resolve |

The 6.5.2 base APK in this matrix has SHA-256
`1e7151d02cac39a9f70d017bcc26e3b0fd4c2afb3aa30c363206d8616a4fec59`.
Its `s8.F` methods differ from the previously audited
`a05a36a5678015fd49d8c73aed2087e7a2f8f3232376733a2cf2f82623895736` sample.
The settings and audio probes are independent of this catalog profile.

The ARM64 emulator run passed 876 assertions and reported 16 expected
unavailable sections across the 14 APKs. The real Android AudioTrack
prebuffer test and the USB exit transaction test passed 16 and 24
assertions respectively. The 7.0.0 and 7.0.1 display adapters each resolved
eight rendering surfaces using the actual host classes and a test hook
registry.

On the Android 11 RMX3125 with Apple Music 7.0.1 / 1622, the module updated
in place with the existing development signer. The pulled APK matched SHA-256
`1ba64edf9dd84ef131950e39a6ee043f4f701425d02a064b3e65b68228f6ed21`.
Apple Music logged the injected BuildStamp
`be8128203b23997dbd0b8158f9d37a288f3091a277f97b59d282fc59c5fde2a0`,
accepted its renderer, and displayed the USB and language settings rows.
The phone check covered injection and native settings. Physical DAC playback
and live historical application sessions remain outstanding.

## Limitations and how to test a new release

A new Apple version may change from ExoPlayer 2 to another sink ABI, obfuscate
required Sound Check or vocal-state fields, or move to an entirely new renderer.
Those changes need a separately validated adapter, not a guessed version entry.
The fallback preserves normal Apple Music output while USB is off and refuses
unsafe USB takeover. Audio, volume, source sampling rate and actual DAC output
remain unverified until exercised on a real device.

Build the module with `bash build.sh`. Build instrumentation with
`AMHIFI_UNSIGNED_ONLY=1 bash tests/android/build-test.sh` and sign the test APK
with the module's development signer before installing it on an isolated
emulator. Verify each archived Apple APK's package, version and signature, then
stage it at `/data/local/tmp/amhifi-apple-<sample>.apk`. The second 5.0.0
sample uses `5.0.0-1494`.

```sh
adb -s <test-emulator> shell am instrument -w -r \
  -e versions 4.0.0,4.8.1,4.9.7,5.0.0,5.0.0-1494,5.1.1,5.2.0,5.2.1,6.5.0,6.5.1,6.5.2,6.5.3,7.0.0,7.0.1 \
  cn.cxits.amenhancer.tests/.AndroidChecks
```

Each sample reports its version code and independent outcomes. `UNAVAILABLE`
identifies an expected ABI gap. A `FAIL` on an expected contract makes the
instrumentation fail. The summary identifies the tested module by APK SHA-256
and BuildStamp. `UsbDisableChecks` and `UsbExitTransactionChecks` cover normal
output restoration and exit ordering. Exported host diagnostics associate
`AUDIO_COMPAT_ACCEPTED`, `AUDIO_COMPAT_REJECTED`, and
`AUDIO_COMPAT_PROBE_READY` with the injected build. Physical DAC playback,
format, and volume behavior require device and hardware verification.

`versionName=0.1.0` / `versionCode=4008` belong to **AM Enhancer**, not the
Apple Music host, and remain pinned. Distinguish same-version builds by source
commit and signed APK SHA-256.
