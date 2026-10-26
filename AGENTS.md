# Project instructions

VersionName is fixed at **0.1.0**. VersionCode is fixed at **4008** for update compatibility. Do not change either value, tags or public version labels without an explicit user request. Changes are identified by Git commit and artifact SHA-256.

All settings belong inside Apple Music’s native settings UI. The module has no launcher/settings Activity. Non-UI USB authorization/export helpers are allowed.

Preserve working USB output, Sound Check normalization and volume-key routing. No fixed host certificate pin. No global system_server hook or overlay/accessibility permission.

Never claim real DAC or bit-perfect validation from emulator or loopback tests. Do not add PCM-to-DSD conversion as a claimed quality upgrade. Apple source format must be distinguished from observed decoded PCM.

Never commit signing keys, tokens, Apple APKs, decompiled Apple implementations, SDK/NDK/emulator images, runtime user logs or font files. Keep third-party licenses and corresponding source. Use the private repository only.
