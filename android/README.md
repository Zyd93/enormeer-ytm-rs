# Enormeer on Android

<p align="center">
  <img src="../docs/readme/android/hero.jpg" alt="Enormeer on Android: Home, Now Playing, and synced lyrics" width="100%">
</p>

Built from the Rust core of [ytm-rs](https://github.com/grapedjuice/ytm-rs) by grapedjuice and tailored as a native Android app (`NativeActivity` + `android/java`) for phones, tablets, Android TV, and car displays.

<p align="center">
  <img src="../docs/readme/android/phone-showcase.jpg" alt="Enormeer phone UI showcase: Light mode, instant search above keyboard, Up next queue, and touch Sleep timer" width="100%">
</p>

<p align="center">
  <img src="../docs/readme/android/devices-showcase.jpg" alt="Enormeer across tablets, Android TV, and car displays" width="100%">
</p>

## Build

Requirements:

- rustup with `aarch64-linux-android` (phones/tablets/TV) and `x86_64-linux-android` (the emulator)
- `cargo-ndk`
- JDK 17
- Android SDK with `platforms;android-35`, `build-tools;35.0.0` and `ndk;27.2.12479018`

`~/.android-env.sh` sets `JAVA_HOME`, `ANDROID_HOME` and `ANDROID_NDK_HOME`. The scripts
source it if it exists.

```bash
android/build.sh                                    # android/out/enormeer-ytm-rs.apk
ABIS=arm64-v8a android/build.sh                     # arm64-v8a only (smaller, faster)
PROFILE=dev ABIS=x86_64 android/run-emulator.sh     # debug build into a running emulator, plus a screenshot
```

The APK is signed with the debug key (`~/.android/debug.keystore`, created on first
build). To sign with your own key, set `KEYSTORE`, `KS_PASS` and `KS_ALIAS`. Never
change the application ID (`io.github.zyd93.enormeer`) or signing key between releases,
or installed apps won't update in place.

## Install on a device

1. Copy `android/out/enormeer-ytm-rs.apk` to your phone, tablet, TV, or head unit, or run `adb install -r android/out/enormeer-ytm-rs.apk`.
2. Open it, and allow installing from that source when Android asks.
3. On first start, allow notifications so the background media controls stay active.

## Updates & Releases

The app checks this repository's latest GitHub release on startup, twice a day in the
background, and on demand under **Settings › Updates**. When a new version is available,
**Download** streams the APK with a live progress bar and **Install** launches Android's
package installer. If an APK signed with a different key is installed manually, Enormeer
backs up user data to `Download/enormeer-ytm-rs-backup.zip` and offers to restore it on
first start.

To publish a release:

```bash
android/release.sh 1.1.0 "What's new"
```

## Android highlights & architecture

- **Edge-to-edge UI (`src/ui/`)**: Adaptive layouts for phones (bottom nav, swipe mini-player, touch controls, PiP), tablets/foldables (collapsible rail + side-by-side Now Playing), Android TV (10-foot scaling, D-pad focus rings, overscan margins, 320×180 banner), and Android Auto / car screens.
- **Native Audio & Lyrics (`src/`)**: Pure-Rust playback with 10-band EQ, gapless, crossfade, mobile-data quality guards, Mix radio, and word-by-word synced lyrics + floating lyrics overlay (`LyricsOverlay.java`).
- **Local Library & Sharing**: `Library › On this phone` (`src/local.rs`, read through `Bridge.java`) for offline MP3/M4A/FLAC/OGG/WAV files grouped by Songs, Albums, or Artists; system Share sheet & deep-link support (`Enormeer` in app chooser); Song recognition via mic or Quick Settings tile; home-screen widget (`res/layout/widget.xml`).
- **JNI & Platform Layer (`src/android/`, `android/java/`)**: `MainActivity`, `Bridge`, `PlaybackService`, `WebLoginActivity`, `Turnstile`, `Pickers`, `KeyboardView`, `FilesProvider`, `MediaButtonReceiver`, `PlayerWidget`, `LyricsOverlay`, `AutoService`, `RecognizeTile`, `Updater`, `Installer`, and `Backup`.
- **Vendored Crates (`vendor/`)**: `souvlaki` Android media session backend, `eframe` / `winit` lifecycle & PiP support, and `rquickjs-sys` Android target bindings.
