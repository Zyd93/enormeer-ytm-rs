//! The tray on Android: the playback notification. It's there while something plays
//! or is paused, with previous, play/pause and next (the media session's), and
//! Recognize song and Quit as its own actions; tapping it brings the app back. "Close
//! to tray" there means Back leaves the app playing, as Home does.

use std::sync::Mutex;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Cmd {
    /// A left click on the icon: brings the window back, or plays/pauses if the setting says
    /// so. A double-click is two of these (on Windows, its own event between them is ignored).
    Click,
    /// The menu's "Show"/"Hide" item: whichever it says.
    Toggle,
    PlayPause,
    Next,
    Prev,
    Recognize,
    Quit,
}

static PENDING: Mutex<Vec<Cmd>> = Mutex::new(Vec::new());

pub fn double_click_time() -> std::time::Duration {
    std::time::Duration::from_millis(400)
}

#[derive(Debug)]
#[allow(dead_code)]
pub struct Unsupported(pub String);

impl std::fmt::Display for Unsupported {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for Unsupported {}

pub struct Tray {
    shown: bool,
    now: Option<(Option<String>, bool)>,
}

impl Tray {
    pub fn new(_icon: &crate::appicon::Variant, _wait: bool, wake: impl Fn() + Send + Sync + Clone + 'static) -> anyhow::Result<Self> {
        let _ = WAKE.set(Box::new(wake));
        Ok(Self { shown: true, now: None })
    }

    /// Always a way back: the notification, the launcher and Recents.
    pub fn visible(&self) -> bool {
        true
    }

    pub fn set_shown(&mut self, shown: bool) {
        self.shown = shown;
    }

    /// The notification's song comes from the media session (media.rs); this only
    /// keeps its Pause/Play label in step when nothing has played yet.
    pub fn set_now(&mut self, song: Option<(&str, &str)>, playing: bool) {
        let song = song.map(|(title, artist)| if artist.is_empty() { title.to_owned() } else { format!("{title} — {artist}") });
        self.now = Some((song, playing));
    }
}

static WAKE: std::sync::OnceLock<Box<dyn Fn() + Send + Sync>> = std::sync::OnceLock::new();

/// The notification's own actions (Java: Bridge.nativeTray): 0 open, 1 recognize, 2 quit.
#[unsafe(no_mangle)]
extern "system" fn Java_io_github_zyd93_enormeer_Bridge_nativeTray(_: jni::JNIEnv, _: jni::objects::JClass, what: jni::sys::jint) {
    let cmd = match what {
        1 => Cmd::Recognize,
        2 => Cmd::Quit,
        _ => return,
    };
    PENDING.lock().unwrap().push(cmd);
    if let Some(w) = WAKE.get() {
        w();
    }
}

/// Actions since the last call.
pub fn take() -> Vec<Cmd> {
    std::mem::take(&mut *PENDING.lock().unwrap())
}

/// The notification has no window that could take the app's focus.
pub fn interacting() -> bool {
    false
}

pub fn finish_interaction() {}
