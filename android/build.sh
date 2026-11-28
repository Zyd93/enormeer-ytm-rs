#!/usr/bin/env bash
# Builds the Android app: android/out/enormeer-ytm-rs.apk, signed with the debug key.
#   android/build.sh                 phones (arm64) and the emulator (x86_64)
#   ABIS="arm64-v8a" android/build.sh   phones only (faster)
#   PROFILE=dev android/build.sh     a debug build of the Rust side
# Needs: rustup with the Android targets, cargo-ndk, JDK 17, and the Android SDK with
# platform 35, build-tools 35.0.0 and NDK r27 (see android/README.md).
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f "$HOME/.android-env.sh" ] && . "$HOME/.android-env.sh"

: "${ANDROID_HOME:?set ANDROID_HOME to the Android SDK}"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to the NDK}"
ABIS=${ABIS:-"arm64-v8a x86_64"}
PROFILE=${PROFILE:-android}
BT=$ANDROID_HOME/build-tools/35.0.0
JAR=$ANDROID_HOME/platforms/android-35/android.jar
OUT=android/out
WORK=$OUT/work
rm -rf "$WORK"
mkdir -p "$WORK/lib" "$WORK/classes" "$WORK/res" "$OUT"

echo "== Rust ($PROFILE: $ABIS)"
targets=()
for abi in $ABIS; do targets+=(-t "$abi"); done
cargo ndk "${targets[@]}" -P 26 -o "$WORK/lib" build --lib --profile "$PROFILE"

# openh264 (music videos) is C++: ship the NDK's C++ runtime when it's linked shared.
for abi in $ABIS; do
    so=$WORK/lib/$abi/libytm_rs.so
    if "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -d "$so" | grep -q 'libc++_shared.so'; then
        case $abi in
            arm64-v8a) triple=aarch64-linux-android ;;
            x86_64) triple=x86_64-linux-android ;;
            armeabi-v7a) triple=arm-linux-androideabi ;;
        esac
        cp "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$triple/libc++_shared.so" "$WORK/lib/$abi/"
    fi
done

echo "== Resources and manifest"
"$BT/aapt2" compile --dir android/res -o "$WORK/res.zip"
# A dev build is debuggable (adb can read its files with run-as); a release one isn't.
DEBUG_FLAG=()
[ "$PROFILE" = dev ] && DEBUG_FLAG=(--debug-mode)
"$BT/aapt2" link -I "$JAR" --manifest android/AndroidManifest.xml -o "$WORK/base.apk" "$WORK/res.zip" --auto-add-overlay --java "$WORK/gen" "${DEBUG_FLAG[@]}"

echo "== Java"
javac --release 17 -nowarn -classpath "$JAR" -d "$WORK/classes" $(find android/java "$WORK/gen" -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$JAR" --output "$WORK" $(find "$WORK/classes" -name '*.class')

echo "== APK"
python3 - "$WORK" <<'PY'
import os, sys, zipfile
work = sys.argv[1]
with zipfile.ZipFile(os.path.join(work, "base.apk"), "a", zipfile.ZIP_DEFLATED) as z:
    z.write(os.path.join(work, "classes.dex"), "classes.dex")
    for root, _, files in os.walk(os.path.join(work, "lib")):
        for f in files:
            full = os.path.join(root, f)
            z.write(full, os.path.relpath(full, work))
PY
"$BT/zipalign" -f -p 4 "$WORK/base.apk" "$WORK/aligned.apk"
KS=${KEYSTORE:-$HOME/.android/debug.keystore}
if [ ! -f "$KS" ]; then
    mkdir -p "$(dirname "$KS")"
    keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:${KS_PASS:-android} --ks-key-alias ${KS_ALIAS:-androiddebugkey} \
    --out "$OUT/enormeer-ytm-rs.apk" "$WORK/aligned.apk"
ls -lh "$OUT/enormeer-ytm-rs.apk"
