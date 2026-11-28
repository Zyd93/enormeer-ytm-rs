# Enormeer ytm-rs on Android

<p align="center">
  <img src="../docs/readme/android/hero.jpg" alt="Enormeer ytm-rs on Android: Explore, Now playing, and synced lyrics" width="100%">
</p>

The same app as the desktop ([ytm-rs](https://github.com/grapedjuice/ytm-rs) by grapedjuice, which this is based on): the same Rust code, interface, themes, lyrics, player and
settings, built as a library that Android's `NativeActivity` loads. A thin Java layer
(`android/java`) adds what only Android's own APIs can do. Rust reaches it through
`src/android/`.

<p align="center">
  <img src="../docs/readme/android/showcase.jpg" alt="Android UI showcase: Light mode, instant search above keyboard, Up next queue, and inline touch menus" width="100%">
</p>

## Build

Requirements:

- rustup with `aarch64-linux-android` (phones) and `x86_64-linux-android` (the emulator)
- `cargo-ndk`
- JDK 17
- Android SDK with `platforms;android-35`, `build-tools;35.0.0` and `ndk;27.2.12479018`

`~/.android-env.sh` sets `JAVA_HOME`, `ANDROID_HOME` and `ANDROID_NDK_HOME`. The scripts
source it if it exists.

```bash
android/build.sh                              # android/out/enormeer-ytm-rs.apk, phones and emulator
ABIS=arm64-v8a android/build.sh               # phones only (smaller, faster)
PROFILE=dev ABIS=x86_64 android/run-emulator.sh   # debug build into a running emulator, plus a screenshot
```

The APK is signed with the debug key (`~/.android/debug.keystore`, created on first
build). To sign with your own key, set `KEYSTORE`, `KS_PASS` and `KS_ALIAS`.

The desktop builds as before (`cargo build`). The app now lives in `src/lib.rs`; `src/main.rs` only starts it.

## Install on a phone

1. Copy `android/out/enormeer-ytm-rs.apk` to the phone, or run `adb install -r android/out/enormeer-ytm-rs.apk`.
2. Open it, and allow installing from that source when Android asks.
3. On first start, allow notifications. That's where the player controls show while
   the app is in the background.

## Updates

From 1.0.1 on, the app checks this repo's latest GitHub release when it opens and
twice a day in the background. A newer version gets a notification with **Download**
(fetches the APK and opens the installer) and **Not now** (that version isn't offered
again; the next one is).

To publish a version:

```bash
android/release.sh 1.0.2 "What's new"
```

It sets the version, builds the APK, pushes to `main` and makes the release
`android-<version>`. Sign every release with the same key
(`~/.android/debug.keystore`, or `KEYSTORE`) so updates install over the app; keep a copy
of it outside this repo. An APK signed with another key can't: the app then backs its
data up to `Download/enormeer-ytm-rs-backup.zip`, asks you to remove it, and the new one
offers to restore it on first start.

## What Android does differently, and why

| Desktop | Android |
|---|---|
| Sign-in window (WebView2 / WebKitGTK, child process) | Google's or Spotify's page in Android's WebView (`WebLoginActivity`) |
| Window, custom title bar | Full edge-to-edge drawing behind transparent system bars with live status, nav, and IME inset handling; light or dark bar icons follow the page |
| Sidebar | Top utility bar (expanding Search, Recognize, Settings, Account) + 4-tab bottom navigation bar (`Home`, `Explore`, `Library`, `Together`) that collapses while Now playing is open |
| Player bar | Swipe-left/right mini-player above the bottom nav while browsing; expands into a full touch transport with scrub bar, timestamps, and persistent `Song / Up next / Lyrics` tabs in Now playing |
| Tray, close to tray | The playback notification (previous, play/pause, next, Recognize song, Quit). Back leaves the music playing |
| MPRIS / SMTC / Now Playing | Android media session: lock screen, notification, headset, Bluetooth, car, watch |
| Keep awake | Foreground playback service with wake and Wi-Fi locks, audio focus (calls pause it), pause when headphones are unplugged |
| Battery | Asks to be left out of battery optimization on first start (Settings › General can ask again). The playback service stays in the foreground while paused, so battery saver, Doze and phone makers' battery managers leave the app alone |
| Only YouTube Music and its own downloads | Also Library › On this phone: every song already on the phone (MP3, M4A/AAC, FLAC, Ogg Vorbis, WAV), played offline from its file |
| Links | YouTube and YouTube Music links (and "Share to Enormeer") open in the app; song menus Share through Android's share sheet |
| Shortcuts | Long-press the icon: Search, Liked songs, Recognize song, On this phone. A Quick Settings tile recognizes the song playing around you |
| Mobile data | Normal quality on mobile data unless allowed; downloads (Liked songs kept downloaded too) wait for Wi-Fi |
| Headphones | Music paused by unplugging headphones or leaving the car resumes when they come back (within half an hour) |
| Widget, floating lyrics | A home-screen player widget; the line being sung in a bubble over other apps |
| Car, TV, tablet | Android Auto (Up next, Downloads, On this phone); Android TV launcher, 10-foot scale and D-pad; tablets get the desktop layout |
| Mix radio | Pick two or more songs: one station from their radios, in turns (desktop too) |
| Mini player | Picture-in-picture. Home while a music video plays opens it too |
| Global hotkeys | Media keys through the media session. App shortcuts still work with a hardware keyboard |
| File dialogs (rfd) | Android's document and folder pickers |
| Downloads in ~/Music/ytm-rs | Shared `Music/ytm-rs`, visible to other music apps (WebM audio is saved as `.weba`) |
| Recognize song: what the computer plays | What the phone hears, through the microphone (asks for permission) |
| Open folder / file / link | Android intents. A theme's `.conf` opens in a text editor app |
| System fonts, light/dark, language, time zone | Android's |
| Jam links (`ytm-rs://jam/…`, https share link) | The same links open the app |
| OpenGL or wgpu | OpenGL ES 3 |
| Self-updater | A notification when a new version is on GitHub, with Download or Not now (see Updates above) |
| Discord status, app icon switcher | Not on Android (Discord has no local connection there; launcher icons are fixed) |
| yt-dlp + Node fallback | Not on Android (it can't run downloaded programs). Songs play through the same in-app QuickJS path as the desktop. Only the rare fallback for age-restricted songs on non-Premium accounts is missing |
| Screen readers (AccessKit) | Not yet: eframe supports it only with GameActivity, which needs androidx |

## Layout of the Android parts

- `src/android/mod.rs`: `android_main`, JNI bridge, insets, soft keyboard, Back, requests answered from Java
- `src/android/{login,turnstile,tray,node,pick}.rs`: Android versions of the desktop modules with the same API
- `src/ui/phone.rs`: phone layout glue (insets, Back, keyboard, rail, picture-in-picture)
- `vendor/souvlaki/src/platform/android`: media session backend
- `vendor/eframe`, `vendor/winit`: keep the app's logic running while Android has taken the window away (background), and keep drawing while paused but visible (picture-in-picture)
- `vendor/rquickjs-sys`: QuickJS bindings for the Android targets
- `android/java`: `MainActivity` (NativeActivity), `Bridge`, `PlaybackService`, `WebLoginActivity`, `Turnstile`, `Pickers`, `KeyboardView`, `FilesProvider`, `MediaButtonReceiver`
