//! Android: what a phone needs around the same UI. Backgrounds paint edge-to-edge behind
//! transparent system bars while safe-area insets keep interactive controls clear of bars,
//! cutouts, and the soft keyboard. Back closes what's open before leaving the app (playing
//! on), the soft keyboard comes up for a text box and types into it, and narrow screens
//! switch to a mobile shell.

#[cfg(target_os = "android")]
use super::App;

/// Narrower than this, the app uses its phone layout (bottom nav bar, mobile top bar,
/// responsive grids, and mobile Now Playing).
#[allow(dead_code)]
pub const PHONE_W: f32 = 600.0;

/// Height of the mobile bottom navigation bar (points, excluding system bottom inset).
pub const NAV_BAR_H: f32 = 58.0;

/// Height of the mobile mini-player bar while browsing (points).
pub const MINI_BAR_H: f32 = 64.0;

/// Height of the mobile transport/scrubber bar inside Now Playing (points, excluding bottom inset).
pub const NP_BAR_H: f32 = 116.0;

/// Safe-area insets in egui points (`f32` avoids the `i8` 127-dp cap for the soft keyboard).
#[derive(Clone, Copy, Default, Debug, PartialEq)]
pub struct Insets {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
    pub ime: f32,
}

/// Convert raw pixel insets `(left, top, right, bottom, ime, density)` into egui points
/// at `zoom_factor`.
#[cfg_attr(not(target_os = "android"), allow(dead_code))]
pub fn insets_from_raw(raw: (f32, f32, f32, f32, f32, f32), zoom_factor: f32) -> Insets {
    let (l, t, r, b, ime, density) = raw;
    let scale = (density * zoom_factor).max(0.5);
    Insets {
        left: l / scale,
        top: t / scale,
        right: r / scale,
        bottom: b / scale,
        ime: ime / scale,
    }
}

/// Safe-area insets for the current context (zero on desktop).
pub fn insets(ctx: &egui::Context) -> Insets {
    #[cfg(target_os = "android")]
    {
        return insets_from_raw(crate::android::raw_insets(), ctx.zoom_factor());
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = ctx;
        Insets::default()
    }
}

/// A tablet: the desktop's layout (the sidebar, the full player bar), sized for touch.
pub fn is_tablet(ctx: &egui::Context) -> bool {
    cfg!(target_os = "android") && !is_phone(ctx) && !is_tv()
}

/// Touch devices on Android (phones and tablets — no pointer hover).
#[allow(dead_code)]
pub fn is_touch(ctx: &egui::Context) -> bool {
    is_phone(ctx) || is_tablet(ctx)
}

/// A TV: read from across the room and driven by a remote's D-pad.
pub fn is_tv() -> bool {
    #[cfg(target_os = "android")]
    return crate::android::form() == crate::android::Form::Tv;
    #[cfg(not(target_os = "android"))]
    false
}

/// A phone-sized screen (Android only; the desktop's narrow windows keep their layout).
pub fn is_phone(ctx: &egui::Context) -> bool {
    cfg!(target_os = "android") && ctx.content_rect().width() < PHONE_W && !is_tv()
}

#[cfg(target_os = "android")]
pub fn input_hook(app: &mut App, ctx: &egui::Context, raw: &mut egui::RawInput) {
    // Keep `raw.screen_rect` edge-to-edge so backgrounds fill behind transparent system
    // bars; UI chrome applies `insets(ctx)` as safe padding.
    raw.events.extend(crate::android::take_typed());
    // A TV's remote: with nothing focused, the first D-pad press focuses the screen's first
    // control (Tab) rather than seeking; from there the arrows move between controls and
    // the centre button presses.
    if crate::android::form() == crate::android::Form::Tv && ctx.memory(|m| m.focused().is_none()) {
        for e in raw.events.iter_mut() {
            if let egui::Event::Key { key: k @ (egui::Key::ArrowUp | egui::Key::ArrowDown | egui::Key::ArrowLeft | egui::Key::ArrowRight), .. } = e {
                *k = egui::Key::Tab;
            }
        }
    }
    // Back arrives as the key winit calls BrowserBack (NativeActivity takes the keys
    // before Java's onBackPressed would see it).
    let mut backs = crate::android::take_back();
    raw.events.retain(|e| match e {
        egui::Event::Key { key: egui::Key::BrowserBack, pressed, .. } => {
            backs += u32::from(*pressed);
            false
        }
        _ => true,
    });
    for _ in 0..backs {
        back(app, ctx, raw);
    }
}

/// Back: the innermost open thing first, as Escape does on the desktop, then the page
/// history; with nothing left, the app goes to the background and the music plays on.
#[cfg(target_os = "android")]
fn back(app: &mut App, ctx: &egui::Context, raw: &mut egui::RawInput) {
    let escape = |raw: &mut egui::RawInput| {
        for pressed in [true, false] {
            raw.events.push(egui::Event::Key { key: egui::Key::Escape, physical_key: None, pressed, repeat: false, modifiers: egui::Modifiers::NONE });
        }
    };
    let overlay = ctx.text_edit_focused()
        || egui::Popup::is_any_open(ctx)
        || ctx.memory(|m| m.top_modal_layer()).is_some()
        || app.palette.is_open()
        || app.dialog.is_some();
    if overlay {
        if ctx.text_edit_focused() {
            ctx.memory_mut(|m| m.stop_text_input());
        }
        escape(raw);
    } else if app.queue_open {
        app.queue_open = false;
    } else if app.settings_open && app.settings_page {
        app.settings_page = false;
    } else if app.fullscreen || app.np_open || app.settings_open || app.account_open {
        escape(raw);
    } else if app.phone_search_open {
        app.phone_search_open = false;
        app.search_focused = false;
    } else if !app.back.is_empty() {
        app.nav_back(ctx);
    } else if !super::shell::is_rail(app) && is_phone(ctx) {
        rail(app);
    } else {
        crate::android::move_to_back();
    }
    ctx.request_repaint();
}

/// The sidebar as its rail (themes that start as a rail have the setting the other way).
#[cfg(target_os = "android")]
fn rail(app: &mut App) {
    app.sidebar_collapsed = !app.look().app.nav_item.rail;
}

/// Each frame: on a phone the sidebar starts as its rail and goes back to it after
/// each page it opens; the soft keyboard follows the focused text box.
#[cfg(target_os = "android")]
pub fn logic(app: &mut App, ctx: &egui::Context) {
    // Floating lyrics: on since last time (once), then the line being sung, when it changes.
    let told = egui::Id::new("android-floating-told");
    if ctx.data(|d| d.get_temp::<bool>(told)).is_none() {
        ctx.data_mut(|d| d.insert_temp(told, true));
        if app.floating_lyrics {
            crate::android::floating_lyrics(true);
        }
    }
    if app.floating_lyrics {
        let line = current_lyric_line(app).unwrap_or_default();
        let id = egui::Id::new("android-lyric-line");
        if ctx.data(|d| d.get_temp::<String>(id)).as_deref() != Some(line.as_str()) {
            crate::android::lyric_line(&line);
            ctx.data_mut(|d| d.insert_temp(id, line));
        }
    }
    // Android Auto: its lists when they change, and what was picked there.
    auto(app, ctx);
    // In the background the logic runs every half second (events come at once), or
    // four times a second for the floating lyrics' line.
    let tick = if app.floating_lyrics { 250 } else { 500 };
    eframe::ytm_android::TICK_MS.store(tick, std::sync::atomic::Ordering::Relaxed);
    // An update that didn't install: Settings › About › Updates says why.
    if let Some(why) = crate::android::take_install_failure()
        && let Some(u) = &app.updater
    {
        u.install_failed(why);
    }
    // Shared links (YouTube, YouTube Music) and the app's shortcuts and tile.
    for uri in crate::android::take_links() {
        open_uri(app, ctx, &uri);
    }
    // A new screen took over the running app: what was set for the old one goes again.
    if crate::android::take_new_screen() {
        ctx.data_mut(|d| {
            d.remove::<bool>(egui::Id::new("android-light-bars"));
            d.remove::<bool>(egui::Id::new("android-auto-pip"));
            d.remove::<bool>(egui::Id::new("android-keyboard"));
        });
    }
    // Dark status and navigation bar icons over light pages, light ones over dark.
    let light = crate::theme::light() && !app.np_open;
    let bars = egui::Id::new("android-light-bars");
    if ctx.data(|d| d.get_temp::<bool>(bars)) != Some(light) {
        crate::android::light_bars(light);
        ctx.data_mut(|d| d.insert_temp(bars, light));
    }
    // Home while a video plays goes to picture-in-picture, as video apps do.
    let pip = app.shown_video().is_some() && app.playing();
    let pip_id = egui::Id::new("android-auto-pip");
    if ctx.data(|d| d.get_temp::<bool>(pip_id)) != Some(pip) {
        crate::android::auto_pip(pip);
        ctx.data_mut(|d| d.insert_temp(pip_id, pip));
    }
    let pages = egui::Id::new("android-pages");
    let depth = app.back.len();
    let seen = ctx.data(|d| d.get_temp::<usize>(pages));
    if is_phone(ctx) && seen != Some(depth) {
        rail(app);
    }
    ctx.data_mut(|d| d.insert_temp(pages, depth));

    // Tablets below ~900 pt start in rail mode so the page has breathing room.
    let w = ctx.content_rect().width();
    let tab_rail_id = egui::Id::new("android-tablet-narrow");
    let now_narrow = is_tablet(ctx) && w < 900.0;
    if ctx.data(|d| d.get_temp::<bool>(tab_rail_id)) != Some(now_narrow) {
        ctx.data_mut(|d| d.insert_temp(tab_rail_id, now_narrow));
        if now_narrow {
            rail(app);
        }
    }

    let id = egui::Id::new("android-keyboard");
    let want = ctx.text_edit_focused();
    let shown = ctx.data(|d| d.get_temp::<bool>(id)).unwrap_or(false);
    if want != shown {
        crate::android::soft_keyboard(want);
        ctx.data_mut(|d| d.insert_temp(id, want));
    }
}

/// Picture-in-picture: a window this small is Android's floating one.
#[cfg(target_os = "android")]
pub fn in_pip(ctx: &egui::Context) -> bool {
    let r = ctx.content_rect();
    r.width() < 340.0 && r.height() < 340.0
}

/// The picture-in-picture window: the music video while one plays, else the cover.
/// Android puts its own play/pause, previous and next over it (the media session's).
#[cfg(target_os = "android")]
pub fn pip(app: &mut App, ui: &mut egui::Ui, now: f64) {
    if app.shown_video().is_some() {
        super::mini::video_pip(app, ui, now);
        return;
    }
    let r = ui.ctx().content_rect();
    ui.painter().rect_filled(r, 0.0, egui::Color32::BLACK);
    if let Some(t) = app.current().cloned() {
        let side = r.width().min(r.height());
        let art = egui::Rect::from_center_size(r.center(), egui::Vec2::splat(side));
        super::widgets::paint_song_cover(ui, art, &t, 0.0);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn converts_large_ime_inset_without_i8_clamping() {
        let ins = insets_from_raw((0.0, 120.0, 0.0, 72.0, 960.0, 3.0), 1.2);
        assert!((ins.top - 120.0 / 3.6).abs() < 0.01);
        assert!((ins.bottom - 72.0 / 3.6).abs() < 0.01);
        assert!((ins.ime - 960.0 / 3.6).abs() < 0.01);
        assert!(ins.ime > 200.0);
    }
}

/// `ytm-rs://app/<what>` from the launcher shortcuts and the Quick Settings tile, else a
/// YouTube or YouTube Music link (or text with one in it) shared to the app.
#[cfg(target_os = "android")]
fn open_uri(app: &mut App, ctx: &egui::Context, uri: &str) {
    use super::{Action, LibTab, Page};
    match uri.strip_prefix("ytm-rs://app/").map(|s| s.trim_end_matches('/')) {
        Some("search") => {
            app.actions.push(Action::Go(Page::Home));
            app.search_refocus = true;
        }
        Some("liked") => app.actions.push(Action::Go(Page::Library(LibTab::Songs))),
        Some("phone") => app.actions.push(Action::Go(Page::Library(LibTab::Phone))),
        Some("downloads") => app.actions.push(Action::Go(Page::Library(LibTab::Downloads))),
        Some("recognize") => super::recognize::toggle(app),
        // The paused player left after the app was ended from outside: carry on with the
        // song where it stopped (the session was put back as the app started).
        Some("resume") => {
            if app.queue.index.is_some() && !app.playing() {
                app.toggle();
            }
        }
        // The update notification: Settings › About, where Download and Install are.
        Some("updates") => {
            app.settings_open = true;
            app.settings_page = true;
            app.settings_tab = super::pages::SettingsTab::About;
            if let Some(u) = &app.updater
                && matches!(u.state(), crate::update::State::Idle | crate::update::State::UpToDate | crate::update::State::Failed(_))
            {
                u.check();
            }
        }
        Some(other) => log::info!("unknown shortcut {other}"),
        None => match crate::link::parse(uri) {
            Some(link) => app.actions.push(Action::OpenLink(link, false)),
            None => log::info!("shared text without a link: {uri}"),
        },
    }
    ctx.request_repaint();
}

/// The synced line being sung now, for the floating lyrics.
#[cfg(target_os = "android")]
fn current_lyric_line(app: &App) -> Option<String> {
    let (id, set) = app.lyrics.as_ref()?;
    let lyrics = app.lyric_prefs.choose(id, set).and_then(|p| set.get(p))?;
    if lyrics.sync == crate::lyrics::Sync::None || !app.playing() {
        return None;
    }
    let pos = app.audio.status.position_smooth().as_secs_f64() - app.audio.status.lyric_latency().as_secs_f64();
    let off = app.lyric_prefs.offset(id, lyrics.provider, lyrics.sync == crate::lyrics::Sync::Word);
    let t = ((pos - off) * 1000.0) as i32;
    let line = lyrics.lines.iter().rev().find(|l| l.start <= t)?;
    (!line.instrumental && t <= line.start + line.dur.max(4000)).then(|| line.text.clone())
}

/// Android Auto: Up next, Downloads and On this phone for the car's screen, sent when
/// they change; a song picked there plays from its place in that list.
#[cfg(target_os = "android")]
fn auto(app: &mut App, ctx: &egui::Context) {
    use crate::model::Track;
    if app.downloads.is_none() {
        app.read_downloads();
    }
    let lists: [(&str, Vec<&Track>); 3] = [
        ("queue", app.queue.entries.iter().take(200).map(|e| &e.track).collect()),
        ("downloads", app.downloads.iter().flatten().take(200).collect()),
        ("phone", app.phone.iter().flatten().take(200).collect()),
    ];
    // Every id in order: a reordered queue is a new list (the car picks by position).
    let key = {
        use std::hash::{Hash, Hasher};
        let mut h = std::collections::hash_map::DefaultHasher::new();
        for (name, l) in &lists {
            name.hash(&mut h);
            for t in l {
                t.id.hash(&mut h);
                t.title.hash(&mut h);
            }
        }
        h.finish() as usize
    };
    let id = egui::Id::new("android-auto-lists");
    if ctx.data(|d| d.get_temp::<usize>(id)) != Some(key) {
        ctx.data_mut(|d| d.insert_temp(id, key));
        let json = serde_json::Value::Object(
            lists
                .iter()
                .map(|(name, l)| {
                    let rows = l.iter().map(|t| serde_json::json!({"title": t.title, "artist": t.artist_line(), "art": t.thumbs.first().map(|th| th.url.clone()).unwrap_or_default()}));
                    ((*name).to_owned(), serde_json::Value::Array(rows.collect()))
                })
                .collect(),
        );
        crate::android::auto_lists(&json.to_string());
    }
    for picked in crate::android::take_auto_play() {
        let Some((list, i)) = picked.split_once(':') else { continue };
        let Ok(i) = i.parse::<usize>() else { continue };
        match list {
            "queue" => app.actions.push(super::Action::QueueJump(i)),
            "downloads" => {
                if let Some(d) = app.downloads.clone() {
                    app.actions.push(super::Action::Play(d, i));
                }
            }
            "phone" => {
                if let Some(p) = app.phone.clone() {
                    app.actions.push(super::Action::Play(p, i));
                }
            }
            _ => {}
        }
    }
}
