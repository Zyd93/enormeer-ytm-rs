<div align="center">
  <img src="docs/readme/android/logo.svg" alt="Enormeer logo" width="124">
  <h1>Enormeer</h1>
  <p>A fast, native YouTube Music player built for Android phones, tablets, smart TVs, and car screens.</p>
  <p>
    <a href="https://github.com/Zyd93/enormeer-ytm-rs/releases/latest">
      <img src="docs/readme/android/download-btn.svg" alt="Download Enormeer APK" width="330">
    </a>
  </p>
  <p>
    <a href="https://zyd93.github.io/enormeer-ytm-rs/">Website</a>
    &nbsp;·&nbsp;
    <a href="https://github.com/Zyd93/enormeer-ytm-rs/releases">Releases</a>
    &nbsp;·&nbsp;
    <a href="LICENSE">GPL-3.0 License</a>
  </p>
</div>

<p align="center">
  <img src="docs/readme/android/hero.jpg" alt="Enormeer on Android: Home, Now Playing, and synced lyrics" width="100%">
</p>

## Table of Contents

- [Features](#features)
- [Screenshots](#screenshots)
- [Every Screen](#every-screen)
- [Installation](#installation)
- [In-App Updates](#in-app-updates)
- [Built with AI](#built-with-ai)
- [Acknowledgements](#acknowledgements)
- [License](#license)

---

## Features

- **Native Rust Performance:** Built directly in Rust and OpenGL ES 3 for instant launches, smooth 120 Hz scrolling, low battery draw, and fast image caching — no heavy browser shell.
- **Built for Every Android Screen:**
  - **Phones:** Edge-to-edge layout under translucent system bars, swipeable mini-player, touch-first transport controls, and Picture-in-Picture for music videos.
  - **Tablets & Foldables:** Responsive collapsible sidebar rail and side-by-side artwork paired with lyrics or the Up next queue in landscape.
  - **Android TV & Google TV:** 10-foot interface with high-contrast D-pad focus rings, overscan-safe margins, smooth card scrolling, and a native Leanback launcher banner.
  - **Car Screens & Android Auto:** Browse **Up next**, **Downloads**, and **On this phone** directly from Android Auto, plus an ultra-wide layout for Android head units.
- **Word-by-Word Synced Lyrics & Floating Bubble:** Karaoke-style synced lyrics powered by Better Lyrics, Apple Music-style syllables, and LRCLIB, with automatic romanization and translations plus a draggable floating lyrics bubble that stays visible over other apps.
- **High-Fidelity Audio & DSP:** Up to 256 kbps Premium streaming, a 10-band equalizer with built-in presets, loudness normalization, gapless playback, crossfade, silence skipping, playback speed control, sleep timer, and smart mobile-data quality & Wi-Fi-only download controls.
- **Offline Downloads & Local Music (`Library › On this phone`):** Download playlists, albums, and liked songs directly into shared `Music/ytm-rs`, and scan or browse local **MP3, M4A/AAC, FLAC, Ogg Vorbis, and WAV** tracks already stored on your device grouped by **Songs**, **Albums**, or **Artists**.
- **Mix Radio, Listen Together & Discovery:**
  - **Mix Radio:** Select two or more tracks anywhere in Home or playlists to blend their radios into one mixed station.
  - **Listen Together:** Host or join synchronized Jam rooms with friends using `ytm-rs://jam/…` or share links.
  - **Recognize Song:** Identify music playing around you through your microphone from the top bar, app shortcut, notification action, or Quick Settings tile.
  - **Spotify Transfer:** Import Spotify playlists straight into your YouTube Music library.
- **30 Built-In Themes & Animated Backdrops:** Switch between light mode, dark mode, Material-inspired palettes, glowing lyric themes, and real-time Kawarp album-art shaders.
- **System Integration:** Lock-screen & Bluetooth/watch media controls, home-screen player widget, launcher shortcuts, Android Share sheet & YouTube Music link opening, and automatic headphone/car disconnect resume.

---

## Screenshots

<p align="center">
  <img src="docs/readme/android/phone-showcase.jpg" alt="Enormeer phone showcase: Light mode Explore, instant search, Up next queue, and Sleep timer" width="100%">
</p>

---

## Every Screen

<p align="center">
  <img src="docs/readme/android/devices-showcase.jpg" alt="Enormeer across Android tablets, Android TV, and car displays" width="100%">
</p>

- **Tablets & Foldables:** Automatically switches to the side rail when wide enough and pairs large album art with synced lyrics or your Up next queue in landscape.
- **Android TV & Google TV:** Re-scaled typography and spacing for couch distance, D-pad auto-scroll & bright focus rings on every card, button, and queue row, and a 320×180 Leanback banner on the TV home screen.
- **Car Screens & Android Auto:** Full Android Auto media browsing alongside landscape navigation and controls tuned for ultra-wide dashboard head units.

---

## Installation

Enormeer runs on **Android 8.0 (Oreo) or newer**.

### Phones & Tablets

1. Tap the **Download Enormeer APK** button at the top of this page (or grab the latest `.apk` from [Releases](https://github.com/Zyd93/enormeer-ytm-rs/releases/latest)).
2. Open the downloaded file on your device and allow installs from your browser or file manager if Android prompts you.
3. On first launch, allow notifications so playback controls stay active on your lock screen and in the shade, and exclude Enormeer from battery optimization if prompted.

### Android TV / Google TV

1. Download the same universal APK onto your TV using a browser/downloader app, send it over ADB (`adb install -r enormeer-ytm-rs.apk`), or transfer via USB.
2. Enormeer registers its launcher banner under TV Apps and is ready for D-pad navigation right away.

### Android Auto & Car Screens

1. **Android Auto:** Once Enormeer is installed on your phone, enable **Unknown sources** in Android Auto developer settings if needed; Enormeer then appears in your car's media switcher with **Up next**, **Downloads**, and **On this phone**.
2. **Android Car Head Units:** Install the APK directly on your head unit just like a tablet to run Enormeer fullscreen on wide automotive displays.

---

## In-App Updates

Enormeer checks [Releases](https://github.com/Zyd93/enormeer-ytm-rs/releases/latest) automatically in the background and also lets you check manually under **Settings › Updates**. When an update is ready, you can watch download progress inline and install it with one tap — and if you ever move between builds signed with different keys, Enormeer automatically backs up your settings and history to `Download/enormeer-ytm-rs-backup.zip` and offers to restore them.

---

## Built with AI

Enormeer was built with the help of AI coding assistants:

- **Antigravity (Google DeepMind)** — Android UI redesign, phone/tablet/TV/car layouts, branding & logo design, emulator screenshots, README, and website.
- **Claude (Anthropic)** — Android platform port, native playback & background service plumbing, in-app updater, local library, widget/overlay integrations, and device fixes.

---

## Acknowledgements

- **[ytm-rs](https://github.com/grapedjuice/ytm-rs)** by **grapedjuice** — the original open-source Rust YouTube Music client, streaming engine, theme system, and Jam backend that Enormeer is based on.
- **[egui](https://github.com/emilk/egui) / eframe** — immediate-mode GPU UI rendering via OpenGL ES 3.
- **[rodio](https://github.com/RustAudio/rodio) & [Symphonia](https://github.com/pdeljanov/Symphonia)** — pure-Rust audio decoding, EQ, crossfade, normalization, and gapless playback.
- **[rquickjs](https://github.com/DelSkayn/rquickjs)** — embedded QuickJS runtime powering stream deciphering in pure native code.
- **[Better Lyrics](https://better-lyrics.boidu.dev/) & [LRCLIB](https://lrclib.net/)** — word-by-word synced lyrics, translations, and romanization sources.
- **[SongRec](https://github.com/marin-m/SongRec)** — open Shazam-compatible audio fingerprinting behind **Recognize song**.
- **[Lucide](https://lucide.dev/), Inter & Noto Sans** — clean vector iconography and multi-script typography.

---

## License

Enormeer is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE) for full details. Based on [ytm-rs](https://github.com/grapedjuice/ytm-rs) by grapedjuice.
