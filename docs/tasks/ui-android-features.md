# UI tasks: Android feature batch (branch `android-features`)

Claude built these and gave each a plain, working UI. Restyle them to match the app's
mobile design; keep the calls they make (listed under **API**). Check each on the
emulator with `android/run-emulator.sh`. Tick a box when it's done.

## 1. Update dialog and Updates page (in-app updates)
- [ ] Settings › About › Updates, and the "Update available / ready" dialog (`src/ui/notes.rs`).
- Flow: **Download** → progress bar → **Install** → Android's "Update this app?" (first
  time only on Android 12+) → the app restarts on the new version.
- **API:** `app.updater` (`crate::update::Updater`): `state()` → `State::Available {version}`,
  `Downloading {percent}`, `Ready`, `Failed(msg)`; `download()`; `install(false)`; `check()`.
  Strings: `settings-update-install`, `settings-update-ready-android`, `window-package-android`.
- Wanted: a proper status card with a clear progress bar (percent, size) and the release
  notes; the dialog's Install should look primary. Plain `egui::ProgressBar` now (`pages.rs`,
  `settings_updates`).

## 2. Library › On this phone
- [ ] `src/ui/pages.rs`, `LibTab::Phone` branch. Lists the phone's own music (`app.phone`,
  read by `app.read_phone()`); covers come from `localcover:<id>` image URLs.
- Wanted: the same look as Downloads/Songs; maybe group by album or artist; a nicer empty
  state and the "Allow access" state (`nav-phone-allow`, `nav-phone-allow-button`).

## 3. Settings rows added (Android only)
- [ ] Settings › Playback: **Resume when headphones connect** (`crate::android::auto_resume()` / `set_auto_resume`).
- [ ] Settings › Sound: **High quality on mobile data** (`app.hq_on_mobile`), **Download on Wi-Fi only** (`app.wifi_only_downloads`).
- [ ] Settings › Lyrics: **Floating lyrics** (`app.floating_lyrics`, `crate::android::floating_lyrics(on)`).
- [ ] Settings › General: **Keep playing on battery saver** (`crate::android::battery_exempt()` / `request_battery_exempt()`).
- Wanted: they're plain `setting_row`s; group or reword as fits the redesign.

## 4. Mix radio
- [ ] Selection bar (`selection_bar` in `pages.rs`): **Mix radio** shows with 2+ songs picked;
  pushes `Action::MixRadio(tracks)`. Maybe also a "Mix radio" entry on the Home page or
  an artist picker. Strings: `ui-mix-radio*`.

## 5. Share
- [ ] Song menus say **Share** on Android (`widgets::share_label()`), opening the system
  share sheet. Check the icon fits.

## 6. Home-screen widget (Android XML, not egui)
- [ ] `android/res/layout/widget.xml`: cover, title, artist, previous/play/next. Plain
  dark bar now. Make it match the app (rounded corners, accent). Keep the view IDs
  (`widget_root`, `widget_art`, `widget_title`, `widget_artist`, `widget_prev`,
  `widget_play`, `widget_next`): `PlayerWidget.java` fills them. RemoteViews only allow
  basic layouts and views.

## 7. Floating lyrics bubble (Java)
- [ ] `android/java/.../LyricsOverlay.java`: a black translucent TextView now. Style it
  (rounded, blurred-looking, the theme's lyric font size); keep it small and draggable.

## 8. Tablet layout
- [ ] Tablets (`phone::is_tablet(ctx)`, 600dp+ and not a TV) get the desktop layout. Make it
  touch-friendly: larger hit targets, the sidebar as a rail below ~900pt, Now playing
  side by side in landscape.

## 9. TV layout (Android TV / Google TV)
- [ ] `phone::is_tv()`: everything is drawn 1.5× and driven by a remote: arrows move focus
  between controls, the centre button presses (`phone::input_hook` turns the first arrow
  into Tab). Wanted: a clearly visible focus ring on every control, a TV home (big cover
  rows, no hover-only controls), the player bar reachable with the D-pad, no text fields
  needed to get started. Banner: `android/res/drawable/banner.png` (320×180), redraw it.

## 10. Android Auto
- Nothing to style in the app: the car shows Up next, Downloads and On this phone from
  `AutoService.java` with the system's own UI. Optional: icons for the three roots.

## Not UI (done by Claude, for reference)
Shared YouTube / YouTube Music links and "Share to Enormeer" open in the app; launcher
shortcuts (Search, Liked songs, Recognize song, On this phone); a Quick Settings tile
(Recognize song); auto-resume on reconnect; mobile-data rules; the update checker and
installer; Android Auto; TV launcher entry.

## When done
`cargo ndk -t arm64-v8a -P 26 build --lib` and `cargo test --lib` pass; commit on the
branch. Then, when the user says so: merge into `main`, set the version and publish with
`android/release.sh 1.1.0 "<what's new>"` (it pushes and makes the release).
