//! Battery on Android: what the phone needs to know to sleep as much as it can while the
//! music plays. On other systems these are no-ops (the app is always "on screen").

use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};

static ON_SCREEN: AtomicBool = AtomicBool::new(true);

/// Whether the app is in sight (Android: its activity started). Background work that
/// only keeps what's shown fresh can slow down when it isn't.
pub fn on_screen() -> bool {
    ON_SCREEN.load(Ordering::Relaxed)
}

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
            #[cfg(target_os = "android")]
            crate::android::fetching(true);
        }
        Fetching(())
    }
}

impl Drop for Fetching {
    fn drop(&mut self) {
        if FETCHING.fetch_sub(1, Ordering::AcqRel) == 1 {
            #[cfg(target_os = "android")]
            crate::android::fetching(false);
        }
    }
}
