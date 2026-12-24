#!/usr/bin/env bash
set -euo pipefail

# RECODEX build & run helper
#
# Usage:
#   ./run.sh                  # start the Linux desktop app (APK reverse engineering studio)
#   ./run.sh app.apk          # start the Linux desktop app and open app.apk
#   ./run.sh desktop          # same as ./run.sh (start the Linux desktop app)
#   ./run.sh package          # build the standalone Linux desktop app folder
#   ./run.sh apk              # build the Android debug APK
#   ./run.sh test             # run unit tests
#   ./run.sh release          # build + sign the Android release APK

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-$HOME/tools/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/tools/android-sdk}"
export PATH="$JAVA_HOME/bin:$PATH"
if [[ -d "$ANDROID_HOME" ]]; then
  export PATH="$PATH:$ANDROID_HOME/build-tools/35.0.0:$ANDROID_HOME/platform-tools"
fi

if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
  echo "JDK 17 not found at $JAVA_HOME. Set JAVA_HOME to a JDK 17 installation." >&2
  exit 1
fi

usage() {
  sed -n '4,13p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

run_desktop() {
  local apk_arg="${1:-}"
  if [[ -z "${DISPLAY:-}" && -z "${WAYLAND_DISPLAY:-}" ]]; then
    echo "No graphical display found (DISPLAY and WAYLAND_DISPLAY are empty)." >&2
    echo "Run ./run.sh from a Linux desktop session, or over X forwarding / VNC." >&2
    exit 1
  fi
  if [[ -n "$apk_arg" ]]; then
    if [[ ! -f "$apk_arg" ]]; then
      echo "APK file not found: $apk_arg" >&2
      exit 1
    fi
    local abs
    abs="$(cd "$(dirname "$apk_arg")" && pwd)/$(basename "$apk_arg")"
    echo "Starting RECODEX with $abs"
    ./gradlew --console=plain :desktop:run --args="$abs"
  else
    echo "Starting RECODEX desktop app..."
    ./gradlew --console=plain :desktop:run
  fi
}

MODE="${1:-}"

case "$MODE" in
  ""|desktop|run|linux|gui)
    run_desktop ""
    ;;
  *.apk)
    run_desktop "$MODE"
    ;;
  package|dist)
    ./gradlew --console=plain :desktop:createDistributable
    echo "Desktop app built at desktop/build/compose/binaries/main/app/RECODEX"
    echo "Run it with: desktop/build/compose/binaries/main/app/RECODEX/bin/RECODEX"
    ;;
  apk|android|debug)
    if [[ ! -d "$ANDROID_HOME" ]]; then
      echo "Android SDK not found at $ANDROID_HOME" >&2
      exit 1
    fi
    ./gradlew --console=plain assembleDebug
    APK="app/build/outputs/apk/debug/app-debug.apk"
    if command -v adb >/dev/null 2>&1 && adb devices | grep -q "device$"; then
      adb install -r "$APK"
      adb shell am start -n com.recodex.studio.debug/com.recodex.studio.MainActivity || true
    else
      echo "Debug APK built: $APK"
      echo "No adb device connected; install manually with: adb install -r $APK"
    fi
    ;;
  test)
    ./gradlew --console=plain testDebugUnitTest
    ;;
  release)
    if [[ ! -d "$ANDROID_HOME" ]]; then
      echo "Android SDK not found at $ANDROID_HOME" >&2
      exit 1
    fi
    ./gradlew --console=plain assembleRelease
    if [[ -f "$HOME/tools/keystore/keystore.properties" ]]; then
      set -a
      # shellcheck disable=SC1091
      . "$HOME/tools/keystore/keystore.properties"
      set +a
      mkdir -p dist
      apksigner sign --ks "$KS" --ks-key-alias "$ALIAS" \
        --ks-pass "pass:$STORE_PASS" --key-pass "pass:$KEY_PASS" \
        --out "dist/recodex-1.0.0-release.apk" \
        app/build/outputs/apk/release/app-release-unsigned.apk
      apksigner verify --verbose "dist/recodex-1.0.0-release.apk"
    else
      echo "No keystore.properties found; release APK is unsigned at app/build/outputs/apk/release/app-release-unsigned.apk"
    fi
    ;;
  -h|--help|help)
    usage
    ;;
  *)
    echo "Unknown mode: $MODE" >&2
    usage >&2
    exit 1
    ;;
esac
