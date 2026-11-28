//! What the network allows (Android): on mobile data (a metered network) downloads wait
//! for Wi-Fi and songs stream at normal quality, unless Settings › Sound says otherwise.
//! Elsewhere the network is never metered, so nothing changes.

use std::sync::atomic::{AtomicBool, Ordering};

static METERED: AtomicBool = AtomicBool::new(false);
static WIFI_ONLY_DOWNLOADS: AtomicBool = AtomicBool::new(true);
static HQ_ON_MOBILE: AtomicBool = AtomicBool::new(false);

/// On mobile data (or a hotspot, or any network Android calls metered).
pub fn metered() -> bool {
    METERED.load(Ordering::Relaxed)
}

#[cfg_attr(not(target_os = "android"), allow(dead_code))]
pub fn set_metered(on: bool) {
    if METERED.swap(on, Ordering::Relaxed) != on {
        log::info!("network: {}", if on { "mobile data (metered)" } else { "Wi-Fi (unmetered)" });
    }
}

pub fn set_wifi_only_downloads(on: bool) {
    WIFI_ONLY_DOWNLOADS.store(on, Ordering::Relaxed);
}

pub fn set_hq_on_mobile(on: bool) {
    HQ_ON_MOBILE.store(on, Ordering::Relaxed);
}

/// Downloads hold off now (they go on once the phone is on Wi-Fi).
pub fn downloads_wait() -> bool {
    metered() && WIFI_ONLY_DOWNLOADS.load(Ordering::Relaxed)
}

/// High quality audio is allowed on this network.
pub fn high_quality_allowed() -> bool {
    !metered() || HQ_ON_MOBILE.load(Ordering::Relaxed)
}
