#!/usr/bin/env bash
# Select build-tools independently of the platform and NDK used for compilation.
case "$(uname -s)" in
 Darwin)
  SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
  if [[ -z "${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}" && ! -d "$SDK" && -d /opt/homebrew/share/android-commandlinetools ]]; then
   SDK=/opt/homebrew/share/android-commandlinetools
  fi
  AMHIFI_BUILD_TOOLS_VERSION="${AMHIFI_BUILD_TOOLS_VERSION:-35.0.0}"
  ;;
 Linux)
  SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/home/canxin/Programs/Android}}"
  AMHIFI_BUILD_TOOLS_VERSION="${AMHIFI_BUILD_TOOLS_VERSION:-34.0.0}"
  ;;
 *) printf 'Unsupported build host: %s\n' "$(uname -s)" >&2; return 1 ;;
esac
BT="$SDK/build-tools/$AMHIFI_BUILD_TOOLS_VERSION"
export ANDROID_SDK_ROOT="$SDK" AMHIFI_BUILD_TOOLS_VERSION
