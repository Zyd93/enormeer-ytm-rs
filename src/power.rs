//! Battery on Android: what the phone needs to know to sleep as much as it can while the
//! music plays. On other systems these are no-ops (the app is always "on screen").

use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};

static ON_SCREEN: AtomicBool = AtomicBool::new(true);

/// Whether the app is in sight (Android: its activity started). Background work that
/// only keeps what's shown fresh can slow down when it isn't.
pub fn on_screen() -> bool {
    ON_SCREEN.load(Ordering::Relaxed)
}

#[cfg_attr(not(target_os = "android"), allow(dead_code))]
pub fn set_on_screen(on: bool) {
    ON_SCREEN.store(on, Ordering::Relaxed);
}

static FETCHING: AtomicUsize = AtomicUsize::new(0);

/// A song's audio being downloaded, for as long as this lives: Android holds Wi-Fi at
/// full speed only then (songs come down in a few seconds, then the radio can rest).
pub struct Fetching(());

impl Fetching {
    pub fn start() -> Self {
        if FETCHING.fetch_add(1, Ordering::AcqRel) == 0 {
            tell();
        }
        Fetching(())
    }
}

impl Drop for Fetching {
    fn drop(&mut self) {
        if FETCHING.fetch_sub(1, Ordering::AcqRel) == 1 {
            tell();
        }
    }
}

/// Android hears whether anything downloads now, under one lock: a start and an end on two
/// threads can't arrive in the wrong order (and leave the lock off mid-download).
fn tell() {
    static SENT: std::sync::Mutex<bool> = std::sync::Mutex::new(false);
    let mut sent = SENT.lock().unwrap();
    let now = FETCHING.load(Ordering::Acquire) > 0;
    if *sent != now {
        *sent = now;
        #[cfg(target_os = "android")]
        crate::android::fetching(now);
    }
}
