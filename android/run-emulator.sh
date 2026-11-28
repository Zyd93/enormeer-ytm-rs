#!/usr/bin/env bash
# Build a debug APK for the emulator, install it, start it, and save a screenshot.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f "$HOME/.android-env.sh" ] && . "$HOME/.android-env.sh"
PROFILE=${PROFILE:-dev} ABIS=${ABIS:-x86_64} android/build.sh >/dev/null
adb install -r android/out/enormeer-ytm-rs.apk >/dev/null
adb shell am force-stop io.github.zyd93.enormeer
adb logcat -c
adb shell am start -n io.github.zyd93.enormeer/.MainActivity >/dev/null
sleep "${WAIT:-12}"
adb exec-out screencap -p > "${SHOT:-android/out/screen.png}"
adb logcat -d -s ytm-rs:* AndroidRuntime:E DEBUG:* | tail -n "${LOG_LINES:-25}"
