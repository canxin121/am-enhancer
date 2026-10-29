# AM Enhancer 0.1.0 — user-selected red music icon (latest)

**APK:** `AM-Enhancer-0.1.0-cea2300a.apk` · SHA-256 `27c61f0dcb31921cd6ce6f542bd03fb1fcebdcdaf262ec6b63d0328c029eb2aa` · GitHub Actions run `40651818678`. Compiled source commit `3fdb086a2471fdcfdf15893ac0e19abe58543345`, build ID `cea2300a50c2d0cda710b0414441b1d08668fc33f1b79c6e8ea73fd404cad540`, fixed version `0.1.0 / 4008` and original signing certificate.

**Exact signed APK tested on Android 14 and Android 17:** 29 runtime icon checks each, bound to this APK SHA-256: real `PackageManager` launcher/USB chooser loaded the red-white user artwork, Android 8+ adaptive icon and Android 13+ themed icon, all six round/legacy density variants, no black AM monogram remaining. Build also passed 1246 pure renderer handoff checks, 300 consecutive track changes and all native PCM tests, with no native audio source changes. User physical DAC/ROM/LSPosed injection not tested in this icon-only change.

The README icon and prepared social-preview PNG have been committed in both private and public repositories. **GitHub's actual social preview setting requires a separate manual upload in repository Settings**, since GitHub has no public API for this artwork; committing the PNG alone does not change OpenGraph. Details: [BRANDING.md](BRANDING.md).

Machine-checkable receipt: [AM_ENHANCER_SELECTED_ICON_0.1.0.json](../verification/AM_ENHANCER_SELECTED_ICON_0.1.0.json).

Previous verification history follows.

---

# AM Enhancer 0.1.0 — renamed project, signed updater and author links

**Current package:** `cn.cxits.amenhancer`, label and LSPosed identity **AM Enhancer**, version **0.1.0 / 4008** locked. Signed APK SHA-256: `5d03216bcc713c59cf0ca284cccc6b79430dc2fa53eaeae5574118eb13eb6752`.

Compiled source commit `c8394276553933b54366dd94bf379cf51dc46f86`, cloud Actions run `40643276297`, build ID `1e74185c10ec2c659c0538a4a96ed1f15c57e8062ddc6def40b7a5872cfda7bd`. Original developer signing certificate SHA-256 `e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5` retained. Cloud ZIP payload compared to final locally signed APK, and private/public GitHub repositories renamed to `canxin121/am-enhancer` and `canxin121/am-enhancer-releases` respectively. Corresponding private source only, public binaries in existing draft.

Apple Music's native settings contain **11 visible top-level rows**: USB switch, output device, audio information, output specs, logs, check updates, install update, private project GitHub, public APK GitHub, author GitHub, blog `blog.cxits.cn`. Android installer needs explicit user consent; the public RSA-SHA256 signed feed is verified and currently `available=false` (distribution pending). This must not be displayed as an available automatic download. The changed Android package ID means the old `org.research.amhifi` app is separate and must be disabled/uninstalled in LSPosed to avoid two modules controlling the DAC.

**Exactly the same signed APK** passed Android 17 tests: signed feed, tamper and package-signature checks 28; native Apple 11-row settings and real exported ZIP 83; USB attach policy 27; automatic DAC and manual output 174; USB disable 16; renderer handoff 250; production PCM 38521; bounded diagnostics 463; live route 56; Apple Music compatibility across 4.9.7/5.1.1/6.5.2/6.5.3 114; foreground/background/screen-off duration **80,794ms**. Android 14 verified signed update 28, native settings 83, USB policy 27, automatic DAC 174, USB disable 16, renderer handoff 250. Pure Java renderer policy 1246 assertions and original native CTest 2 passed during cloud compilation.

**Scope limitation:** Tests used real Android PackageManager and Apple's 6.5.3 resource/class structure in a synthetic host and simulated USB endpoints. No physical user DAC, OEM ROM's default USB dialog, actual Apple account or real LSPosed injection on the user's phone was tested. No end-to-end successful real APK replacement was executed; only the update verifier and intent/installer handoff were exercised.

Machine-readable receipt: [am-enhancer-updates.json](../verification/am-enhancer-updates.json). The previous verification entries below document older builds, not the current signed release.

---

# Current Android system-owned USB default-app correction

Version **0.1.0 / 4008** with the original signing certificate. Exact signed APK SHA-256: `45020654ef5a5a7637ad63c3a94bfe9fd9b74ea27096b1b1b66269df5660be62`.

Cloud build ID `5c65c61e61ec4c0e0d5dae7ac96dc52313ec380adc4cef9a5d63d23ab7d75a40`; compiled source `b921b5ed4d77c56fbdca26b0d5b3685ef198c24e`; successful GitHub Actions run `40636834450`.

The redundant local Apple auto-launch toggle was removed. The user's **Android SystemUI** USB permission dialog checkbox, not a module SharedPreferences boolean, owns the per-device default-app preference. The module's USB Audio Streaming handler is always enabled and discoverable by the actual PackageManager, including after the user switches USB exclusive off; the old component-disabled PackageManager override is repaired on package replacement. User's existing automatic-USB **audio** preference still survives DAC detach, independent of the OS default-app choice. No Android permissions, PCM/DSP/native USB code, version or install number changed.

The **same final cloud-signed APK** passed on API37/API34: native provider/PackageManager/system USB default eligibility27 assertions each, native Apple settings60, auto DAC/output174, ordinary Android AudioTrack USB exit16. API37 also passed PCM38521, renderer ownership250, live route56, diagnostics463, Apple Music interface compatibility114 across 4.9.7/5.1.1/6.5.2/6.5.3 and76,608ms background/screen-off. All receipts are bound to the final APK hash.

Limit: the emulator uses synthetic Apple resources and simulated USB devices. A real DAC, the device's OEM SystemUI permission checkbox and actual user's Apple account/LSPosed are **not physically tested**. AOSP's `UsbPermissionActivity` checkbox requires `canBeDefault`; audio capture/record permission warnings may hide it. Our app does not select the checkbox programmatically or claim to know whether the system default is currently checked.

Receipt: [android-system-default.json](../verification/android-system-default.json). Explanation: [ANDROID_SYSTEM_USB_DEFAULT.md](ANDROID_SYSTEM_USB_DEFAULT.md).

Historical verification below is for older builds.

---

# Current persistent USB auto policy and OS attach-to-launch

Version **0.1.0 / 4008** and the original signing certificate are fixed. Exact cloud-signed APK SHA-256: `50c3b5e6eaaf083deac9c2c14cf4de404bfadbb2c519b772db3a8f21337ec184`.

Build ID `7d9fc7dec5f840f67252de5be5b42ce835378b51061c78aec4584f73050bea3c`; source `a15c4f1fd3dd5c8cc36c4079505cf9db96f23187`; successful GitHub Actions run `40625182488`. Original local signing retained the cloud payload. No Android permission changes or native PCM/USB source changes; USB intent filter matches Audio Streaming only and attach activity defaults disabled.

The two native Apple Sound Check-style toggles are independent: `usbAutoEnabled` persists after DAC removal/fault and remains true while waiting for next insertion; `launchAppleOnDacAttach` is separately user-opted and default false. An enabled activity registered for Android's USB_DEVICE_ATTACHED selection can wake the module even after the provider process exits. Apple Music is launched only after a real enumerated USB Audio Streaming DAC with system-granted permission, never for arbitrary intents and never auto-plays music. Rapid re-enumeration invalidates old instance-ID/permission nonce and clears transient lease without clearing the persistent switch.

Exact signed APK instrumentation: API37 and API34 each passed USB attach/persistent mode/PackageManager33, native preferences/UI79, automatic output/manual formats174, native Apple settings63, original AudioTrack USB disable16; API37 additionally passed source PCM38521, four Apple version interfaces114, diagnostics463, renderer handoff250, live-route56, and76,593ms Android foreground/lock-screen/background95. All receipts match the exact signed APK hash. Pure USB track/hotplug policy passed1246 assertions and300 sequential track transitions.

**Verification limit:** Android emulator does not have a physical USB DAC or the user's OEM-ROM USB chooser; the real USB device default-app chooser, actual Apple Music launch after DAC attach and analog output were not physically exercised. This is a verified implementation/real PackageManager fixture, not proof of behavior on every handset.

Receipt: [usb-auto-attach.json](../verification/usb-auto-attach.json). Detailed behavior/consent boundaries: [USB_AUTO_ATTACH_AND_POLICY.md](USB_AUTO_ATTACH_AND_POLICY.md).

Earlier verification below is historical.

---

# Current native-settings and immediate output-format release

Version **0.1.0 / 4008**, original signing certificate. Exact signed APK SHA-256: `bacbd87aef06f6c69c219b14877e5adebc05bd90fae16084446f4d79b8814879`.

Source `2ff0a05eb4dc7d58cdf25ecf65f1dc25b5fbfd55`; GitHub Actions run `40551506911`; build ID `42abbe2ffddba11fb49a25e5e760326ce6530bdcb8fa0bb2e2fe0f2841650951`. The three native USB libraries were byte-for-byte compared with prior release and are identical. Manifest, permissions and version policy unchanged.

Four requested changes: (1) audio popup Settings dispatches Apple Music's own BaseActivity settings menu rather than a nested module dialog; (2) saving during current USB playback increments an independent output-format generation, notifies the owner and reopens only the physical DAC while preserving all not-yet-completed source frames; (3) working Auto/16/24/32bit priority selection and no redundant output notes; (4) quality badge click is unmodified when the automatic USB switch, live USB route or actual physical owner is absent.

The **same signed APK** passed Android 17: auto/manual/provider174, native UI/real bit selection74, host settings60, real AudioTrack USB exit16, media-session exit23, live route56, production PCM38521, diagnostics463, four Apple version interface checks114, renderer handoff250 and78,698ms background/lockscreen95 assertions. Android14: auto/manual/provider174, UI74, renderer handoff250, normal AudioTrack exit16. Pure arbitration tested1246 assertions over300 track transitions. Both platforms used synthetic USB endpoints/Apple6.5.3 host resources; no physical DAC, personal ROM, real LSPosed injection or zero-noise hardware transition is asserted.

Verified receipt: [live-output.json](../verification/live-output.json); behavior notes: [LIVE_OUTPUT_AND_NATIVE_QUALITY.md](LIVE_OUTPUT_AND_NATIVE_QUALITY.md).

Older verification sections below are historical.

---

# Current five-part automatic DAC / handoff release

Fixed version **0.1.0 / 4008**; original certificate. Final signed APK SHA-256: `f8d6031b95ff3d93704d38f157257edf9e1f32ebdaa72c821305193e7c4f03a4`.

Build ID: `a8b354f42aa2be044b591efc15f78e3924be2af5c9e731821a270246d9da445e`; actual cloud source `4abaa0fa2f4c2cb17e2f360fd0cc6a1299701307`; successful Actions run `40533518363`. Local original-key signing preserved the cloud APK payload.

All five requested behaviors are implemented: persistent automatic USB policy/attach/pause-and-restore detach; Settings before Close; compact54.1dp HUD with original vector speaker; explicit rate/precision/buffer targets with native readback and true resampling; serialized physical ownership and bounded renderer prefetch instead of fatal competing leases.

Exact-APK evidence: API34/API37 renderer handoff250 each, including real production SinkEngine/native PCM and41 tracks with40 compatible reconfigurations and one physical-output object; automatic-policy/manual-output168 each, including production resampler pitch/duration/amplitude and actual normal AudioTrack route. API37 UI68, actual host settings60, normal-output recovery16, exit transaction23, live-route56, PCM38521, four-version interface114, diagnostic463. Four genuine-fault scenarios each retain200 no-next-track retries. The old synchronous-open test was updated to admit bounded queued priming but still checks real failure, no hardware-clock advancement, pause and refusal of subsequent nonempty buffers.

Sustained actual Android foreground/focus/registry/desktop/screen-off test: **318315ms**,323 assertions. The persistent automatic preference remains enabled; genuine competing focus still pauses and never auto-resumes. USB endpoint/completion and host service are test fixtures; this is not physical DAC or user-ROM/LSPosed validation.

Pure policy tests:1235 assertions,300 successive track transitions; native precision/gain passed AddressSanitizer/UndefinedBehaviorSanitizer. Manual sample-rate conversion is explicit opt-in, not a claim of better source fidelity or bit-perfect output. All three ABI ELF/APK alignments remain16KB-compatible.

Uploaded ZIP integrity and9 manifest hashes were checked; its latest actual fault was competing DAC ownership during a16/24bit renderer transition, not proof of unplug. Raw user diagnostic and device identifiers are not committed or released.

Receipt: [automatic-dac-and-playback.json](../verification/automatic-dac-and-playback.json). Design, behavior, limitations and source references: [AUTOMATIC_USB_AND_OUTPUT.md](AUTOMATIC_USB_AND_OUTPUT.md).

Previous sections below are historical.

---

# Current compact audio-information popup

Fixed version **0.1.0 / 4008**, original signing identity. Exact signed APK SHA-256: `45edf243541bde26aadc82c7d341cacb444bcf3fef17c60021a385a23bfb467f`.

Build ID: `93415ece79f67fd297cb7663f024715a7ce85ab234e569c07f922eb6e48270fb`; source `d06830ff19f7e2c80ad3191fd5563a4a260eef33`; successful GitHub Actions run `40513097922`.

Only AudioInfoPanel, AudioInfoModel and a separate compact HostPanel constructor changed in production. Existing log-panel implementation, native switch, volume controls and all audio/backend files are unchanged. The three compiled native USB libraries were compared byte-for-byte with the previous signed release and are identical.

The exact final APK passed 54 actual-host UI checks, including measured187.05dp normal popup height (limit210dp), no volume percentage/button/processing section, hidden unknown rows and shrinking normal-output state, unchanged quality text when volume/Sound Check changes, dark mode and1.4× text. Native switch and log ZIP export remain covered. Retained settings57, normal AudioTrack USB exit16, stop/local-volume23, PCM38521 and four-version interfaces114 all matched the final APK hash.

Screenshots are actual production UI rendered in a synthetic Apple-resource test Activity with sample audio data, not a user's phone/DAC measurement. No real physical LSPosed injection claim is made.

Receipt: [compact-audio-info.json](../verification/compact-audio-info.json). Layout notes: [COMPACT_AUDIO_INFO.md](COMPACT_AUDIO_INFO.md).

Earlier sections below describe historical builds.

---

# Current UI-only redesign

Version **0.1.0 / 4008** and the original signing identity remain fixed. Exact signed APK SHA-256: `f217b9e44144c5fcbac6f34b660a1e4e8b55337ee0387f05edf3a0ff6905e2fe`.

Build: `bb6370ec4eb0c8f02fe80888bc53a23b8678a9106b7caacc0a2feae08466857a`; compiled source `c1ae2cc91181f6b2c66ed016064ffea28045a88d`; GitHub Actions run `40509772622`. Original local signing preserved all cloud-compiled ZIP payload entries.

The exact final APK passed 44 presentation checks using actual Apple Music6.5.3/1599 preference classes, Sound Check switch XML/widget, matching signed density resources and the original now-playing quality badge container/attributes. This includes confirmed on/off, no false success without a DAC, exactly one stop operation, separate source/DAC format, no stale USB format after exit, light/dark and1.4× text, real log search/severity filtering/detail, and actual log-viewer export through Android’s picker with every ZIP-entry checksum verified.

Retained host settings/authorization/export checks57, actual original-Apple/Android AudioTrack USB exit16, stop/local-volume transaction23, native PCM38521, and four-version interfaces114 all matched this same signed APK hash.

Seventeen existing audio/backend source files are byte-identical to base611cc21. Native, bridge, dependencies, permissions, manifest and version policy are unchanged. Only visual components/settings presentation and two UI hook lines were added. No Apple code/resource files, font files, private keys or raw personal logs are included in deliverables.

Rendered pictures are labeled synthetic-host test screenshots with sample audio data. They are not screenshots of a user's actual Apple account/DAC or proof of real LSPosed injection on a physical phone.

Receipt: [native-ui-redesign.json](../verification/native-ui-redesign.json). UI behavior and boundaries: [NATIVE_UI_REDESIGN.md](NATIVE_UI_REDESIGN.md).

Older sections below are historical, not the current build.

---

# Current USB-disable recovery build

Version **0.1.0 / 4008** remains unchanged. Current signed cloud APK SHA-256: `067403d65cb059ac67ba6f8194a49f0525a0e8e00287170ba41c10af226a7652`.

Build ID: `b297141471a89857572cacbe8a34e9bc796abd9180a2b8746522ea4232ead532`; compiled source `71da516b53cbc9af3e410c399f55cf247a9ef29d`; successful GitHub Actions run `40490488482`. Signing used the existing local key and preserved every ZIP payload entry from the cloud build.

The delivered older APK reproduced the actual Apple DefaultAudioSink readiness deadlock. The fixed APK passes on API34 and API37:16 real original-sink/AudioTrack checks and23 provider/MediaSession exit-transaction checks each. It primes a paused normal track before play, restores actual frame consumption after a single play, retains system-selected routing, allows later AudioTrack recreation, restores system volume from USB mute, and rejects late armed/ready/fault/permission results.

The same exact APK passes native Apple settings59 (including single-click stop after DAC detach), live-route56, four-version interfaces114, native PCM38521, diagnostics463, generic external audio45, background/screen-off82, and four retained-fault scenarios ×200 retries. All final receipts are bound to this exact SHA-256, not an intermediate local build.

Stopping does not auto-play through the speaker; the user can resume ordinary output with the existing play control. Tests do not include a physical Bluetooth headset, USB DAC, or the user's actual LSPosed/ROM. They verify original framework output recovery, not a wireless or analog endpoint measurement.

Receipt: [usb-disable-recovery.json](../verification/usb-disable-recovery.json). Design and reproduced cause: [USB_DISABLE_RECOVERY.md](USB_DISABLE_RECOVERY.md).

Older verification sections below are historical.

---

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
