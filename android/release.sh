#!/usr/bin/env bash
# Publishes a new Android version: android/release.sh 1.0.2 "What's new"
# Sets the version, builds the APK and makes the GitHub release android-<version>;
# installed apps see it within half a day (or on their next start) and offer it.
# Updates install over the app only when signed with the same key
# (~/.android/debug.keystore unless KEYSTORE is set): keep a copy of it.
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION=${1:?usage: android/release.sh <version> [notes]}
NOTES=${2:-"Enormeer ytm-rs $VERSION for Android."}
CODE=$(grep -o 'versionCode="[0-9]*"' android/AndroidManifest.xml | grep -o '[0-9]*')
sed -i "s/versionCode=\"$CODE\"/versionCode=\"$((CODE + 1))\"/; s/versionName=\"[^\"]*\"/versionName=\"$VERSION\"/" android/AndroidManifest.xml
android/build.sh
cp android/out/enormeer-ytm-rs.apk "android/out/enormeer-ytm-rs-$VERSION.apk"
git commit -qam "Android $VERSION" || true
git push -q enormeer HEAD:main
gh release create "android-$VERSION" "android/out/enormeer-ytm-rs-$VERSION.apk" --repo Zyd93/enormeer-ytm-rs \
    --target main --title "Enormeer ytm-rs for Android $VERSION" --notes "$NOTES" --latest
