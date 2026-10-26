# Build and version lock

Requirements: JDK17/21, Python3, CMake, Ninja, Android SDK platform34/build-tools34.0.0, Android NDKr30. Host native tests also require a C++17 compiler.

```bash
export ANDROID_SDK_ROOT=/your/android-sdk
export ANDROID_NDK_HOME=/your/android-ndk-r30
bash tools/bootstrap-api.sh
python3 tools/check_version.py
bash build.sh
```

The output is `dist/applemusic-usb-hifi-0.1.0.apk`. `build.sh` runs the version lock check before compilation. VersionName0.1.0 and versionCode4008 are fixed until an explicit user request; no date-based, commit-based or patch auto-increment is allowed. Git SHA and SHA-256 distinguish builds.

`signing/` is local-only. Rebuilding without the original private development key creates a different signing identity and will not update an installed module signed with the original key. Do not uninstall/clear Apple Music to work around module signatures. Never commit private keys.

`deps/xposed-api-82.jar` is compile-only and fetched with a checksum; not bundled in the release DEX. `bridge/stubs` is compile-only API shape, not host implementation. The generated `legacy-sink.dex` contains only our bridge and is regenerated at build.

Test APKs and native probes stay underbuild and are not part of the module. Host settings tests load separately acquired real Apple APK resources/classes in a clearly marked synthetic activity; they do not run a music account, bypass DRM or prove physical DAC playback. Private test samples remain outside Git.

Set `git config core.hooksPath .githooks` to enforce the pinned version and staged-file scan locally. Android emulator profiles/toolchains are optional test infrastructure and are intentionally absent from source archives.
