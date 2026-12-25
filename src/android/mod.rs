//! Android: the entry point NativeActivity calls, and the bridge to the Java side
//! (android/java), which does what only Android's own APIs can: the sign-in WebView,
//! the playback service with its media session and notification, file pickers, opening
//! links and files, the system's language, time zone and light/dark mode, and the
//! screen's system-bar insets.
//!
//! Rust calls static methods on `io.github.zyd93.enormeer.Bridge`; Java answers
//! through the `Java_io_github_zyd93_enormeer_Bridge_native*` functions below.

pub mod pick;

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU32, AtomicU64, Ordering};
use std::sync::{Mutex, OnceLock};

use crossbeam_channel::{Sender, bounded};
use jni::objects::{GlobalRef, JClass, JObject, JString, JValue};
use jni::sys::jint;
use jni::{JNIEnv, JavaVM};
use android_activity::AndroidApp;

const BRIDGE: &str = "io.github.zyd93.enormeer.Bridge";

static DATA_DIR: OnceLock<PathBuf> = OnceLock::new();
static CACHE_DIR: OnceLock<PathBuf> = OnceLock::new();
static APP: OnceLock<AndroidApp> = OnceLock::new();
static CLASS: OnceLock<GlobalRef> = OnceLock::new();
static CTX: OnceLock<egui::Context> = OnceLock::new();

/// The app's private files folder (`/data/data/<package>/files`).
pub fn data_dir() -> PathBuf {
    DATA_DIR.get().cloned().unwrap_or_else(|| PathBuf::from("/data/local/tmp/ytm-rs"))
}

/// The app's cache folder, which Android may clear when space runs low.
pub fn cache_dir() -> PathBuf {
    CACHE_DIR.get().cloned().unwrap_or_else(|| data_dir().join("cache"))
}

pub fn app() -> Option<&'static AndroidApp> {
    APP.get()
}

fn wake() {
    wake_now();
}

/// An event for the app (a media button, a link, the screen coming back): handled now,
/// not at the next background tick.
pub fn wake_now() {
    eframe::ytm_android::URGENT.store(true, std::sync::atomic::Ordering::Relaxed);
    if let Some(c) = CTX.get() {
        c.request_repaint();
    }
}

#[unsafe(no_mangle)]
fn android_main(app: AndroidApp) {
    android_logger::init_once(
        android_logger::Config::default()
            .with_max_level(if cfg!(debug_assertions) { log::LevelFilter::Debug } else { log::LevelFilter::Info })
            .with_tag("ytm-rs")
            .with_filter(android_logger::FilterBuilder::new().parse("warn,ytm_rs=info").build()),
    );
    let files = app.internal_data_path().unwrap_or_else(|| PathBuf::from("/data/local/tmp/ytm-rs"));
    // Panics go to the log and to crash/rust-panics.txt, which the next start offers to
    // send (CrashReport.java). Kept short: the newest ones, 64 KB at most.
    let panics = files.join("crash").join("rust-panics.txt");
    let default = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        let thread = std::thread::current().name().unwrap_or("<unnamed>").to_owned();
        log::error!("thread '{thread}' {info}");
        let when = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs());
        let entry = format!(
            "== Rust panic, {} {}, unix time {when}\nthread '{thread}' {info}\n{}\n\n",
            crate::APP_NAME,
            env!("CARGO_PKG_VERSION"),
            std::backtrace::Backtrace::force_capture()
        );
        let old = std::fs::read_to_string(&panics).unwrap_or_default();
        let mut text = old + &entry;
        if text.len() > 64 * 1024 {
            let cut = text.len() - 64 * 1024;
            let cut = (cut..text.len()).find(|&i| text.is_char_boundary(i)).unwrap_or(0);
            text = text[cut..].to_owned();
        }
        if let Some(dir) = panics.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        let _ = std::fs::write(&panics, text);
        default(info);
    }));

    let cache = files.parent().map(|p| p.join("cache")).unwrap_or_else(|| files.join("cache"));
    let _ = std::fs::create_dir_all(&files);
    let _ = std::fs::create_dir_all(&cache);
    // SAFETY: nothing else runs yet. temp_dir() is /data/local/tmp otherwise, which an
    // app can't write; some crates look for a home folder.
    unsafe {
        std::env::set_var("TMPDIR", &cache);
        std::env::set_var("HOME", &files);
    }
    // Frame timing in the log (see eframe's ytm_android::perf), for tuning slow phones.
    if files.join("perf").exists() {
        eframe::ytm_android::perf::PERF.store(true, Ordering::Relaxed);
    }
    let _ = DATA_DIR.set(files.clone());
    let _ = CACHE_DIR.set(cache);
    let _ = APP.set(app.clone());
    log::info!("ytm-rs {} starting on Android, data in {}", env!("CARGO_PKG_VERSION"), files.display());

    crate::stream::init_dev_hooks();
    crate::proxy::init(&files);
    // The user's own audio sources, what a run that ended badly left of a download from
    // one of them, and the installed themes: as in `desktop_main`.
    std::thread::spawn(|| drop(crate::sources::load(&data_dir())));
    std::thread::spawn(|| crate::backend::sweep_own_parts(&data_dir()));
    crate::preset::load_installed(&crate::preset::themes_dir(&files));
    // A link the app was opened with.
    if let Some(uri) = take_launch_uri() {
        open_uri(uri);
    }

    let options = eframe::NativeOptions {
        android_app: Some(app),
        renderer: eframe::Renderer::Glow,
        persist_window: false,
        persistence_path: Some(files.join("app.ron")),
        multisampling: 0,
        depth_buffer: 0,
        stencil_buffer: 0,
        ..Default::default()
    };
    let run = eframe::run_native(
        "ytm-rs",
        options,
        Box::new(|cc| {
            let _ = CTX.set(cc.egui_ctx.clone());
            // Phones: bigger targets. egui's points are already density-independent
            // pixels here, so this only matches Android's own text size setting.
            // A TV is read from across the room: everything half again as big.
            let scale = font_scale() * if form() == Form::Tv { 1.5 } else { 1.0 };
            log::info!("form factor: {:?}", form());
            if (scale - 1.0).abs() > 0.01 {
                cc.egui_ctx.set_zoom_factor(scale);
            }
            crate::create_app(cc)
        }),
    );
    if let Err(e) = run {
        log::error!("eframe stopped: {e}");
    }
    // The activity is gone; so is the app. The playback service ends with the process.
    std::process::exit(0);
}

// ---------------------------------------------------------------------------
// Calling into Java

fn vm() -> Option<JavaVM> {
    let ctx = ndk_context::android_context();
    // SAFETY: the pointer is the process's JavaVM, valid for its life.
    unsafe { JavaVM::from_raw(ctx.vm().cast()) }.ok()
}

fn activity<'a>() -> JObject<'a> {
    // SAFETY: a global reference to the activity android-activity keeps for the app's life.
    unsafe { JObject::from_raw(ndk_context::android_context().context().cast()) }
}

/// The Bridge class, looked up through the app's class loader: a thread started from
/// Rust only sees the system's classes with FindClass.
fn bridge(env: &mut JNIEnv) -> jni::errors::Result<&'static GlobalRef> {
    if let Some(c) = CLASS.get() {
        return Ok(c);
    }
    let act = activity();
    let loader = env.call_method(&act, "getClassLoader", "()Ljava/lang/ClassLoader;", &[])?.l()?;
    let name = env.new_string(BRIDGE)?;
    let class = env.call_method(&loader, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;", &[JValue::Object(&name)])?.l()?;
    let global = env.new_global_ref(class)?;
    Ok(CLASS.get_or_init(|| global))
}

/// Runs `f` with a JNI environment on this thread and the Bridge class. Any Java
/// exception is logged and cleared; the result is then `None`.
pub fn with_bridge<T>(what: &str, f: impl FnOnce(&mut JNIEnv, &JClass) -> jni::errors::Result<T>) -> Option<T> {
    let vm = vm()?;
    let mut env = vm.attach_current_thread().ok()?;
    // In a local frame: android_main never returns to Java, so the strings and objects a
    // call makes would otherwise pile up for the app's whole life.
    let result = bridge(&mut env).and_then(|class| {
        let class: &JClass = class.as_obj().into();
        env.with_local_frame(16, |env| f(env, class))
    });
    match result {
        Ok(v) => Some(v),
        Err(e) => {
            if env.exception_check().unwrap_or(false) {
                let _ = env.exception_describe();
                let _ = env.exception_clear();
            }
            log::warn!("android: {what} failed: {e}");
            None
        }
    }
}

fn jstring_opt(env: &mut JNIEnv, value: JObject) -> Option<String> {
    if value.is_null() {
        return None;
    }
    env.get_string(&JString::from(value)).ok().map(Into::into)
}

/// Calls a static `String name(Activity)` on the Bridge.
fn call_string(name: &str) -> Option<String> {
    with_bridge(name, |env, class| {
        let act = activity();
        let v = env.call_static_method(class, name, "(Ljava/lang/Object;)Ljava/lang/String;", &[JValue::Object(&act)])?.l()?;
        Ok(jstring_opt(env, v))
    })
    .flatten()
}

/// Calls a static `void name(Activity, String...)` on the Bridge.
fn call_void(name: &str, strings: &[&str]) {
    with_bridge(name, |env, class| {
        let act = activity();
        let js: Vec<JObject> = strings.iter().map(|s| env.new_string(s).map(JObject::from)).collect::<Result<_, _>>()?;
        let mut sig = String::from("(Ljava/lang/Object;");
        let mut args = vec![JValue::Object(&act)];
        for j in &js {
            sig.push_str("Ljava/lang/String;");
            args.push(JValue::Object(j));
        }
        sig.push_str(")V");
        env.call_static_method(class, name, &sig, &args)?;
        Ok(())
    });
}

static NEW_SCREEN: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// Whether a new screen took over the running app since the last call.
pub fn take_new_screen() -> bool {
    NEW_SCREEN.swap(false, Ordering::Relaxed)
}

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeNewScreen(_: JNIEnv, _: JClass) {
    NEW_SCREEN.store(true, Ordering::Relaxed);
    wake_now();
}

/// The link the activity was opened with, taken so it's handled once.
pub fn take_launch_uri() -> Option<String> {
    call_string("takeLaunchUri")
}

/// The system's language tags, most preferred first (`en-US,de-DE`).
pub fn languages() -> Vec<String> {
    call_string("languages").map(|s| s.split(',').filter(|l| !l.is_empty()).map(str::to_owned).collect()).unwrap_or_default()
}

/// The device's IANA time zone (`America/Los_Angeles`).
pub fn time_zone() -> Option<String> {
    call_string("timeZone")
}

/// Whether the system is in dark mode.
pub fn dark_mode() -> Option<bool> {
    call_string("darkMode").map(|s| s == "1")
}

/// What the app runs on: a phone, a tablet, or a TV (10-foot, remote control).
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Form {
    Phone,
    Tablet,
    Tv,
}

static FORM: OnceLock<Form> = OnceLock::new();

pub fn form() -> Form {
    *FORM.get_or_init(|| match call_string("formFactor").as_deref() {
        Some("tv") => Form::Tv,
        Some("tablet") => Form::Tablet,
        _ => Form::Phone,
    })
}

/// Android's text size setting (1.0 = default).
pub fn font_scale() -> f32 {
    call_string("fontScale").and_then(|s| s.parse().ok()).filter(|s: &f32| (0.5..=3.0).contains(s)).unwrap_or(1.0)
}

/// The status bar, navigation bar, display cutout, and IME bottom in raw pixels, plus density:
/// `(left, top, right, bottom, ime, density)`. Read each frame from what Java last heard (cheap).
pub fn raw_insets() -> (f32, f32, f32, f32, f32, f32) {
    let v = INSETS.load(Ordering::Relaxed);
    let at = |shift: u32| ((v >> shift) & 0xffff) as f32;
    let ime = IME.load(Ordering::Relaxed) as f32;
    let density = f32::from_bits(DENSITY.load(Ordering::Relaxed)).max(0.5);
    (at(0), at(16), at(32), at(48), ime, density)
}

static INSETS: AtomicU64 = AtomicU64::new(0);
static IME: AtomicU32 = AtomicU32::new(0);
static DENSITY: AtomicU32 = AtomicU32::new(0x3f80_0000); // 1.0

/// Opens a web link in the browser (or the app that handles it).
pub fn open_url(url: &str) {
    call_void("openUrl", &[url]);
}

/// Opens a file (a download) in the app that plays it, or a folder in a file manager.
pub fn open_path(path: &std::path::Path) {
    call_void("openPath", &[&path.to_string_lossy()]);
}

/// Opens a text file (a theme's .conf) in an editor app, which may write it back.
pub fn edit_path(path: &std::path::Path) {
    call_void("editPath", &[&path.to_string_lossy()]);
}

/// Shares a link through the system's share sheet.
pub fn share_text(text: &str) {
    call_void("shareText", &[text]);
}

/// Puts the app in the background, as Home would: the music goes on.
pub fn move_to_back() {
    call_void("moveToBack", &[]);
}

/// Opens the app again once this process has ended (it's about to).
pub fn relaunch() {
    call_void("relaunch", &[]);
}

/// Ends the app: the playback service, its notification, and the activity.
pub fn quit() {
    call_void("quit", &[]);
}

/// Shows or hides the soft keyboard.
pub fn soft_keyboard(show: bool) {
    call_void(if show { "showKeyboard" } else { "hideKeyboard" }, &[]);
}

/// The clipboard's text, if it holds any.
pub fn clipboard_text() -> Option<String> {
    call_string("clipboardText")
}

/// The phone's own audio output route for the device list ("Phone speaker", "Pixel Buds").
pub fn audio_route() -> Option<String> {
    call_string("audioRoute")
}

/// Keeps the screen on (the lyrics or a video showing while playing).
pub fn keep_screen_on(on: bool) {
    call_void("keepScreenOn", &[if on { "1" } else { "0" }]);
}

/// Picture-in-picture: the mini player as Android has it.
pub fn picture_in_picture() -> bool {
    call_string("enterPip").is_some_and(|s| s == "1")
}

/// Lets the app hear the network's multicast (finding AirPlay speakers), or stops.
pub fn multicast(on: bool) {
    call_void("multicast", &[if on { "1" } else { "0" }]);
}

/// A song downloading (or not any more): the Wi-Fi lock is held only then.
pub fn fetching(on: bool) {
    call_void("fetching", &[if on { "1" } else { "0" }]);
}

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeVisible(_: JNIEnv, _: JClass, visible: jni::sys::jboolean) {
    crate::power::set_on_screen(visible != 0);
    wake_now();
}

/// Dark icons in the status and navigation bars (over light pages), or light ones.
pub fn light_bars(light: bool) {
    call_void("lightBars", &[if light { "1" } else { "0" }]);
}

/// Android's API level (33 is Android 13).
pub fn sdk() -> i32 {
    AndroidApp::sdk_version()
}

/// Every song in Android's media library, as JSON rows; `None` until reading the
/// phone's music is allowed (asked for here).
pub fn local_songs() -> Option<String> {
    call_string("localSongs")
}

/// A song's cover from the media library, written to a file: its path.
pub fn local_cover(media_id: &str) -> Option<String> {
    with_bridge("localCover", |env, class| {
        let act = activity();
        let id = env.new_string(media_id)?;
        let v = env.call_static_method(class, "localCover", "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;", &[JValue::Object(&act), JValue::Object(&id)])?.l()?;
        Ok(jstring_opt(env, v))
    })
    .flatten()
}

/// Whether music resumes when headphones or the car come back (Settings › Playback).
pub fn auto_resume() -> bool {
    call_string("autoResume").is_none_or(|s| s == "1")
}

pub fn set_auto_resume(on: bool) {
    call_void("setAutoResume", &[if on { "1" } else { "0" }]);
}

/// The installed APK's version name (`1.0.2`).
pub fn version_name() -> Option<String> {
    call_string("versionName")
}

/// Hands a downloaded APK to Android's installer (Bridge.installApk).
pub fn install_apk(path: &std::path::Path) {
    call_void("installApk", &[&path.to_string_lossy()]);
}

static INSTALL_FAILED: Mutex<Option<String>> = Mutex::new(None);

/// Why the last install didn't replace the app, once.
pub fn take_install_failure() -> Option<String> {
    INSTALL_FAILED.lock().unwrap().take()
}

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeInstallFailed(mut env: JNIEnv, _: JClass, why: JString) {
    let why: String = env.get_string(&why).map(Into::into).unwrap_or_default();
    *INSTALL_FAILED.lock().unwrap() = Some(why);
    wake();
}

/// Floating lyrics over other apps, on or off (asks for the permission when turned on).
pub fn floating_lyrics(on: bool) {
    call_void("floatingLyrics", &[if on { "1" } else { "0" }]);
}

/// The line being sung, for the floating lyrics ("" for none).
pub fn lyric_line(text: &str) {
    call_void("lyricLine", &[text]);
}

/// Android Auto's lists (JSON: queue, downloads, phone; each title, artist, art).
pub fn auto_lists(json: &str) {
    call_void("autoLists", &[json]);
}

static AUTO_PLAY: Mutex<Vec<String>> = Mutex::new(Vec::new());

/// Songs picked in Android Auto (`<list>:<index>`) since the last call.
pub fn take_auto_play() -> Vec<String> {
    std::mem::take(&mut *AUTO_PLAY.lock().unwrap())
}

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeAutoPlay(mut env: JNIEnv, _: JClass, id: JString) {
    if let Ok(id) = env.get_string(&id).map(String::from) {
        AUTO_PLAY.lock().unwrap().push(id);
        wake();
    }
}

/// Whether Android leaves the app out of battery optimization (it keeps playing with
/// battery saver on and in Doze).
pub fn battery_exempt() -> bool {
    call_string("batteryExempt").is_some_and(|s| s == "1")
}

/// Asks Android to leave the app out of battery optimization, or, once it is, opens the
/// app's settings page (the phone maker's own battery switches are there too).
pub fn request_battery_exempt() {
    call_void("requestBatteryExempt", &[]);
}

/// Whether Home goes to picture-in-picture (while a music video plays).
pub fn auto_pip(on: bool) {
    call_void("setAutoPip", &[if on { "1" } else { "0" }]);
}

/// Whether a permission is granted, without asking.
pub fn has_permission(name: &str) -> bool {
    with_bridge("hasPermission", |env, class| {
        let act = activity();
        let n = env.new_string(name)?;
        env.call_static_method(class, "hasPermission", "(Ljava/lang/Object;Ljava/lang/String;)Z", &[JValue::Object(&act), JValue::Object(&n)])?.z()
    })
    .unwrap_or(false)
}

/// Asks for a permission (`android.permission.RECORD_AUDIO`); whether it's granted now.
pub fn permission(name: &str) -> bool {
    with_bridge("permission", |env, class| {
        let act = activity();
        let n = env.new_string(name)?;
        env.call_static_method(class, "permission", "(Ljava/lang/Object;Ljava/lang/String;)Z", &[JValue::Object(&act), JValue::Object(&n)])?.z()
    })
    .unwrap_or(false)
}

// ---------------------------------------------------------------------------
// Requests Java answers later (sign-in, file pickers, the lyrics check)

static NEXT_ID: AtomicU32 = AtomicU32::new(1);
static WAITING: Mutex<Option<HashMap<i32, Sender<Answer>>>> = Mutex::new(None);

/// What Java answered a request with.
#[derive(Debug)]
pub enum Answer {
    Ok(String),
    Cancelled,
    Failed(String),
}

/// Starts a request with `start(id)` and blocks until Java answers it. Not on the UI thread.
pub fn ask(start: impl FnOnce(i32) -> bool) -> Answer {
    let id = NEXT_ID.fetch_add(1, Ordering::Relaxed) as i32;
    let (tx, rx) = bounded(1);
    WAITING.lock().unwrap().get_or_insert_with(HashMap::new).insert(id, tx);
    if !start(id) {
        WAITING.lock().unwrap().as_mut().map(|w| w.remove(&id));
        return Answer::Failed("Android couldn't start it".into());
    }
    rx.recv().unwrap_or(Answer::Cancelled)
}

/// Calls `void name(Activity, int id, String...)`: the start of a request.
pub fn start_request(name: &str, id: i32, strings: &[&str]) -> bool {
    with_bridge(name, |env, class| {
        let act = activity();
        let js: Vec<JObject> = strings.iter().map(|s| env.new_string(s).map(JObject::from)).collect::<Result<_, _>>()?;
        let mut sig = String::from("(Ljava/lang/Object;I");
        let mut args = vec![JValue::Object(&act), JValue::Int(id)];
        for j in &js {
            sig.push_str("Ljava/lang/String;");
            args.push(JValue::Object(j));
        }
        sig.push_str(")V");
        env.call_static_method(class, name, &sig, &args)?;
        Ok(())
    })
    .is_some()
}

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeAnswer(mut env: JNIEnv, _: JClass, id: jint, kind: jint, value: JString) {
    let text: String = if value.is_null() { String::new() } else { env.get_string(&value).map(Into::into).unwrap_or_default() };
    let answer = match kind {
        0 => Answer::Ok(text),
        1 => Answer::Cancelled,
        _ => Answer::Failed(text),
    };
    if let Some(tx) = WAITING.lock().unwrap().as_mut().and_then(|w| w.remove(&id)) {
        let _ = tx.send(answer);
    }
    wake();
}

/// A link the app was opened with or sent (onNewIntent, Share to the app): a song's, a
/// page's, a jam's or a theme's goes where a launch link does on the desktop (`deeplink`),
/// anything else (an app shortcut, text with no link in it) to `take_links`.
#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeOpenUri(mut env: JNIEnv, _: JClass, uri: JString) {
    if let Ok(uri) = env.get_string(&uri).map(String::from) {
        open_uri(uri);
        wake();
    }
}

static LINKS: Mutex<Vec<String>> = Mutex::new(Vec::new());

fn open_uri(uri: String) {
    match crate::link::parse(&uri) {
        Some(link) => crate::deeplink::push(link),
        None => LINKS.lock().unwrap().push(uri),
    }
}

/// App shortcuts, and shared text with no link in it, since the last call.
pub fn take_links() -> Vec<String> {
    std::mem::take(&mut *LINKS.lock().unwrap())
}

/// The system bars, cutout, and IME moved (rotation, the keyboard): pixels, and the density.
#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeInsets(_: JNIEnv, _: JClass, left: jint, top: jint, right: jint, bottom: jint, ime: jint, density: f32) {
    let c = |v: jint| (v.clamp(0, 0xffff) as u64);
    INSETS.store(c(left) | c(top) << 16 | c(right) << 32 | c(bottom) << 48, Ordering::Relaxed);
    IME.store(ime.max(0) as u32, Ordering::Relaxed);
    DENSITY.store(density.to_bits(), Ordering::Relaxed);
    wake();
}

/// Text the soft keyboard typed (the IME's commit), and its delete and enter keys.
static TYPED: Mutex<Vec<egui::Event>> = Mutex::new(Vec::new());

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeText(mut env: JNIEnv, _: JClass, text: JString) {
    if let Ok(t) = env.get_string(&text).map(String::from) {
        TYPED.lock().unwrap().push(egui::Event::Text(t));
        wake();
    }
}

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeKey(_: JNIEnv, _: JClass, key: jint) {
    let key = match key {
        0 => egui::Key::Backspace,
        1 => egui::Key::Enter,
        2 => egui::Key::Delete,
        3 => egui::Key::Escape,
        _ => return,
    };
    let mut typed = TYPED.lock().unwrap();
    for pressed in [true, false] {
        typed.push(egui::Event::Key { key, physical_key: None, pressed, repeat: false, modifiers: egui::Modifiers::NONE });
    }
    drop(typed);
    wake();
}

/// The network changed: whether it's metered (mobile data).
#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeNetwork(_: JNIEnv, _: JClass, metered: jni::sys::jboolean) {
    crate::network::set_metered(metered != 0);
}

/// Back: closes what's open (a dialog, the queue, the page history) before leaving.
static BACK: AtomicU32 = AtomicU32::new(0);

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeBack(_: JNIEnv, _: JClass) {
    BACK.fetch_add(1, Ordering::Relaxed);
    wake();
}

/// Back presses since the last call.
pub fn take_back() -> u32 {
    BACK.swap(0, Ordering::Relaxed)
}

/// The keyboard's typing, for the UI's input hook.
pub fn take_typed() -> Vec<egui::Event> {
    std::mem::take(&mut *TYPED.lock().unwrap())
}

/// The system switched light/dark: the UI follows if the theme does.
static SCHEME_CHANGED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeConfigChanged(_: JNIEnv, _: JClass) {
    SCHEME_CHANGED.store(true, Ordering::Relaxed);
    wake();
}

pub fn take_scheme_changed() -> bool {
    SCHEME_CHANGED.swap(false, Ordering::Relaxed)
}
