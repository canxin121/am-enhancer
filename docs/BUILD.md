# Build and version lock

Requirements: JDK17/21, Python3, CMake, Ninja, Android SDK platform34/build-tools34.0.0, Android NDKr30. Host native tests also require a C++17 compiler.

```bash
export ANDROID_SDK_ROOT=/your/android-sdk
export ANDROID_NDK_HOME=/your/android-ndk-r30
bash tools/bootstrap-api.sh
python3 tools/check_version.py
bash build.sh
```

The output is `dist/am-enhancer-0.1.0.apk`. `build.sh` runs the version lock check before compilation. VersionName0.1.0 and versionCode4008 are fixed until an explicit user request; no date-based, commit-based or patch auto-increment is allowed. Git SHA and SHA-256 distinguish builds.

`signing/` stays local. Signed module builds use the existing AM Enhancer Local 2026 certificate with SHA-256 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`. The default inputs are `signing/local-20261030/module-signing.p12`, alias `am-enhancer-local-20261030` and `signing/local-20261030/keystore-password.txt`. Use `AMHIFI_KEYSTORE`, `AMHIFI_KEY_ALIAS` and `AMHIFI_SIGNING_PASSWORD_FILE` to select a local copy of the same identity.

Run `AMHIFI_UNSIGNED_ONLY=1 bash build.sh` to compile without accessing a signing key. Android requires the same signer for an in-place update. The module verifies candidate APKs against its installed signer and authenticates the signed update feed with the bundled feed certificate.

`deps/xposed-api-82.jar` is compile-only and fetched with a checksum; not bundled in the release DEX. `bridge/stubs` is compile-only API shape, not host implementation. The generated `legacy-sink.dex` contains only our bridge and is regenerated at build.

The MIT-licensed USB backend is built from `native/`. It opens the broker's authorized device descriptor and uses the Android NDK USB filesystem interface for UAC1/UAC2 clock controls and isochronous packets. Host tests exercise PCM and USB protocol handling. Physical DAC validation requires an Android device with USB host support and a DAC.

Test APKs and native probes stay underbuild and are not part of the module. Host settings tests load separately acquired real Apple APK resources/classes in a clearly marked synthetic activity; they do not run a music account, bypass DRM or prove physical DAC playback. Private test samples remain outside Git.

Set `git config core.hooksPath .githooks` to enforce the pinned version and staged-file scan locally. Android emulator profiles/toolchains are optional test infrastructure and are intentionally absent from source archives.
