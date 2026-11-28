//! Node.js for yt-dlp: nodejs.org has no Android build, and Android doesn't let an app
//! run programs it downloaded. Songs use QuickJS in the app (jsc.rs), as on the desktop
//! until Node arrives.

use std::path::{Path, PathBuf};

pub fn installed(_http: &reqwest::Client, _data_dir: &Path) -> Option<PathBuf> {
    None
}

pub fn fetch_later(_http: &reqwest::Client, _data_dir: &Path) {}
