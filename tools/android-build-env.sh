#!/usr/bin/env bash
# Source from the project root. Defaults are explicit and do not install SDKs.
# Linux preserves the existing SDK 34 / NDK r30 setup. macOS uses the installed
# SDK 35 / NDK r29 setup. All selected paths/versions can be overridden.
source tools/android-sdk-env.sh || return 1
case "$(uname -s)" in
 Darwin)
  NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$SDK/ndk/29.0.14206865}}"
  AMHIFI_COMPILE_API="${AMHIFI_COMPILE_API:-35}"
  AMHIFI_NDK_HOST_TAG="${AMHIFI_NDK_HOST_TAG:-darwin-x86_64}"
  ;;
 Linux)
  NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-/home/canxin/Git/android_research/tools/android-ndk-r30}}"
  AMHIFI_COMPILE_API="${AMHIFI_COMPILE_API:-34}"
  AMHIFI_NDK_HOST_TAG="${AMHIFI_NDK_HOST_TAG:-linux-x86_64}"
  ;;
esac
ANDROID="$SDK/platforms/android-$AMHIFI_COMPILE_API/android.jar"
AMHIFI_LLVM_STRIP="$NDK/toolchains/llvm/prebuilt/$AMHIFI_NDK_HOST_TAG/bin/llvm-strip"
if [[ ! -f "$ANDROID" || ! -f "$NDK/build/cmake/android.toolchain.cmake" || ! -x "$AMHIFI_LLVM_STRIP" ]]; then
 printf 'Missing Android toolchain. SDK=%s API=%s NDK=%s host=%s\n' "$SDK" "$AMHIFI_COMPILE_API" "$NDK" "$AMHIFI_NDK_HOST_TAG" >&2
 printf 'Set ANDROID_SDK_ROOT, ANDROID_NDK_HOME, AMHIFI_COMPILE_API and AMHIFI_BUILD_TOOLS_VERSION to installed tools.\n' >&2
 return 1
fi
for AMHIFI_ANDROID_TOOL in aapt aapt2 d8 zipalign apksigner; do
 if [[ ! -x "$BT/$AMHIFI_ANDROID_TOOL" ]]; then
  printf 'Missing Android build tool: %s\n' "$BT/$AMHIFI_ANDROID_TOOL" >&2
  return 1
 fi
done
export ANDROID_NDK_HOME="$NDK" AMHIFI_COMPILE_API
printf 'Android build environment: SDK=%s API=%s build-tools=%s NDK=%s host=%s\n' "$SDK" "$AMHIFI_COMPILE_API" "$AMHIFI_BUILD_TOOLS_VERSION" "$NDK" "$AMHIFI_NDK_HOST_TAG"
