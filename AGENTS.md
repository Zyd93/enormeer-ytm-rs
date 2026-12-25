# Working on Enormeer ytm-rs: who does what

Two AI agents work on this repo: **Claude** (code and plumbing) and **Antigravity**
(UI). This file keeps them out of each other's way. Read it before changing anything.

## Ownership

| Area | Owner |
|---|---|
| `src/ui/**` look and layout: what's drawn, where, spacing, colours, animation | Antigravity |
| Everything else in `src/` (playback, backend, data, `src/android/`, `src/local.rs`, `src/update.rs`, …) | Claude |
| `android/java/**`, `android/AndroidManifest.xml`, `android/res/**`, build scripts | Claude |
| `README.md`, `android/README.md`, screenshots | Antigravity (Claude adds facts) |

UI in `src/ui/` that Claude adds for a new feature is a plain working version. It calls
the feature through its API (named in the feature's brief) and is Antigravity's to
redesign. Antigravity doesn't change what those calls do, and Claude doesn't restyle
Antigravity's UI.

## Tasks

`docs/tasks/ui-*.md`: one brief per feature, written by Claude. What exists, the API to
call, what the screen should do. Antigravity does them, then deletes or ticks each one.

## Branches, commits, releases

- Feature work goes on a branch (`android-features`, `ui-…`), never straight on `main`.
- Commit locally as you go. **Push and publish only when the user says so**
  (`android/release.sh <version> "<notes>"` builds, pushes `main` and makes the release).
- Before handing back: `cargo ndk -t arm64-v8a -P 26 build --lib` (Android) and
  `cargo test --lib` (desktop) must pass.

## Upstream (Aeri, formerly ytm-rs)

`origin` is grapedjuice/ytm-rs, now named Aeri. This repo shares no git history with it, so
updates are merged three-way by hand. Last synced commit: `e906fcf0` (Aeri 0.5.0). Use it as
the base of the next merge, and change it here afterwards.

## Rules both keep

- Keep the "Based on ytm-rs by grapedjuice" credit (README, About page): GPL-3.0.
- Android: test on the emulator with `android/run-emulator.sh` (debug build, screenshot in
  `android/out/screen.png`).
- Don't change the app ID (`io.github.zyd93.enormeer`) or the signing key: installed apps
  update only over the same ID and key.
