# Project instructions

VersionName is fixed at **0.1.0**. VersionCode is fixed at **4008** for update compatibility. Do not change either value, tags or public version labels without an explicit user request. Changes are identified by Git commit and artifact SHA-256.

All settings belong inside Apple Music’s native settings UI. The module has no launcher/settings Activity. Non-UI USB authorization/export helpers are allowed.

Preserve working USB output, Sound Check normalization and volume-key routing. No fixed host certificate pin. No global system_server hook or overlay/accessibility permission.

Never claim real DAC or bit-perfect validation from emulator or loopback tests. Do not add PCM-to-DSD conversion as a claimed quality upgrade. Apple source format must be distinguished from observed decoded PCM.

Never commit signing keys, tokens, Apple APKs, decompiled Apple implementations, SDK/NDK/emulator images, runtime user logs or font files. Keep third-party licenses and corresponding source. Use the private repository only.

Keep the transparent live AudioSink route installed before USB authorization. Configuration transitions run on renderer/player-owned threads; never force a process restart for an ordinary DAC connection. Do not auto-resume after user pause, stop, focus loss or detach. Host mediaPlayback foreground lifecycle is retained only with actual USB playback intent or bounded buffering; do not add silent AudioTracks, suppress focus callbacks or change system audio policy. Uploaded user logs stay outside Git.

Runtime diagnostics must distinguish the installed APK from actually injected DEX using generated BuildStamp, not the fixed public version string. Do not infer successful live-route/FGS activation from old log labels. Keep unfinished updater work in the other worktree untouched.

Generic background recognition uses Android AudioService's truthful EXTERNAL_PROXY player type. Do not add freezer-package matching, whitelist edits, silent AudioTracks, fabricated AudioTrack IDs, system_server hooks, or endless active claims. Only actual native start/progress drives activity; pause/flush/close/stall must withdraw it. System pause/volume controls must remain effective. The internal audio compatibility helper is per-member only; never turn off global hidden API enforcement.

USB disable must not block original AudioSink prebuffer/configure/clock/readiness while paused. The guard is ownership-scoped, not process-lifetime. Restore all owned media volume routes and clear stale ready/fault callbacks on explicit off. Tests must prime real Apple DefaultAudioSink/Android AudioTrack before play, not bypass readiness by directly forcing play first. Do not auto-play on the speaker after stop or force a Bluetooth route.

UI-only revision: now-playing audio_badge_with_text opens the shared compact panel; settings must use the host Sound Check two-state widget, not a fake clickable label. Checked state follows confirmed broker mode, never writes Apple preferences. Keep source PCM and DAC format distinct and hide stale USB format after off. All UI polling stops on dismissal; logs remain bounded, selectable/searchable and export through the existing system picker. Do not change audio/lease/volume/background internals while working on presentation.

Persistent automatic-USB preference is independent of mode/armed/device presence. Only user disable changes usbAutoEnabled=false; detach/fault must not. Keep physical ownership serialized across renderer prefetch/track transitions with bounded buffers and truthful completed clocks. Failed non-owners must not demote active lifecycle. Manual output rates are preferences, not fake supported-capability lists; exact native clock validation, fallback and explicit resampling reporting remain mandatory. User diagnostics stay outside Git.

Native quality badge hook MUST be conditional on a true auto-policy + USB route + physical owner; otherwise return false before original performClick. Audio popup Settings must dispatch Apple BaseActivity settings menu, never UsbSettingsPanel. Output format changes keep independent outputConfigRevision, notify current Binder owner, reopen only physical USB on its worker, and preserve the renderer's accepted/completed source buffers; never clear the queue or claim applied before new audio telemetry confirms generation. An unsupported hardware rate falls back or faults explicitly, and no false zero-gap guarantee should appear in the UI.

The persistent `usbAutoEnabled` and independent `launchAppleOnDacAttach` preferences MUST never be conflated with ephemeral `mode`, `armed`, `lease` or hardware presence. Only explicit user USB-off writes auto=false. Use Android system USB_DEVICE_ATTACHED Activity + AudioStreaming device filter to wake the module when auto or launch opt-in is enabled. The activity is disabled by default, validates the real enumerated output DAC and Android USB consent, and only launches installed `com.apple.android.music` after explicit launch opt-in. Never bypass the system chooser, request notification/overlay permission, or trust caller-supplied app names. Genuine detach invalidates device instance and old nonce but not persistent preferences.
