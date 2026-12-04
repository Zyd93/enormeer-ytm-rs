//! Music already on this phone: every song in Android's media library (MP3, AAC/M4A,
//! FLAC, Ogg Vorbis, WAV), listed in Library › On this phone and played from its file,
//! offline, through the same player, queue, lyrics and media controls as the rest.
//!
//! Songs get ids of their own (`local:<media id>`), so nothing asks YouTube about them;
//! `downloads::open` and `downloads::path` find their files here.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, LazyLock, RwLock};

#[cfg(target_os = "android")]
use crate::model::{Link, Thumb};
use crate::model::Track;
use crate::stream::Shared;

/// The id prefix of a song on this phone.
pub const PREFIX: &str = "local:";
/// The picture "URL" of a song's cover, read from Android's media library.
pub const COVER: &str = "localcover:";

struct Entry {
    path: PathBuf,
    duration_ms: u64,
}

static INDEX: LazyLock<RwLock<HashMap<String, Entry>>> = LazyLock::new(Default::default);

/// Whether this is a song on this phone, not one of YouTube Music's.
pub fn is_local(id: &str) -> bool {
    id.starts_with(PREFIX)
}

/// Whether this app can list the phone's music here.
pub fn supported() -> bool {
    cfg!(target_os = "android")
}

/// What reading the phone's music gave.
pub enum Listing {
    Songs(Vec<Track>),
    /// The permission to read the phone's music isn't granted (it's been asked for).
    #[cfg_attr(not(target_os = "android"), allow(dead_code))]
    NoPermission,
}

/// Every song on the phone, by title. Asks for the permission first if needed.
pub fn songs() -> Listing {
    #[cfg(target_os = "android")]
    {
        let Some(json) = crate::android::local_songs() else { return Listing::NoPermission };
        let rows: Vec<serde_json::Value> = serde_json::from_str(&json).unwrap_or_default();
        let mut index = INDEX.write().unwrap();
        index.clear();
        let mut tracks: Vec<Track> = rows
            .iter()
            .filter_map(|r| {
                let media = r["id"].as_i64()?;
                let path = PathBuf::from(r["path"].as_str()?);
                let duration_ms = r["duration"].as_u64().unwrap_or(0);
                let id = format!("{PREFIX}{media}");
                index.insert(id.clone(), Entry { path: path.clone(), duration_ms });
                let text = |k: &str| r[k].as_str().map(str::trim).filter(|s| !s.is_empty() && *s != "<unknown>").map(str::to_owned);
                let title = text("title").unwrap_or_else(|| path.file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default());
                let artists = text("artist").map(|a| vec![Link { name: a, id: None }]).unwrap_or_default();
                Some(Track {
                    id,
                    title,
                    artists,
                    album: text("album").map(|a| Link { name: a, id: None }),
                    duration: (duration_ms > 0).then_some((duration_ms / 1000) as u32),
                    thumbs: vec![Thumb { url: format!("{COVER}{media}"), width: 300, height: 300 }],
                    track_nr: r["track"].as_u64().map(|n| (n % 1000) as u16).filter(|n| *n > 0),
                    plays: None,
                    music_video: false,
                    video: false,
                    explicit: false,
                    stands_for: None,
                })
            })
            .collect();
        drop(index);
        tracks.sort_by_key(|t| t.title.to_lowercase());
        Listing::Songs(tracks)
    }
    #[cfg(not(target_os = "android"))]
    Listing::Songs(Vec::new())
}

/// The index of the phone's songs, read when a song needs it before Library › On this
/// phone was opened (a queue put back after a restart): only with the permission already
/// given, never asking for it from here.
fn ensure_index() {
    #[cfg(target_os = "android")]
    {
        if !INDEX.read().unwrap().is_empty() {
            return;
        }
        let permission = if crate::android::sdk() >= 33 { "android.permission.READ_MEDIA_AUDIO" } else { "android.permission.READ_EXTERNAL_STORAGE" };
        if crate::android::has_permission(permission) {
            let _ = songs();
        }
    }
}

/// The song's file.
pub fn path(id: &str) -> Option<PathBuf> {
    ensure_index();
    INDEX.read().unwrap().get(id).map(|e| e.path.clone()).filter(|p| p.is_file())
}

/// The song's audio, read whole, for the player. Its format is found from the file.
pub fn open(id: &str) -> Option<Arc<Shared>> {
    ensure_index();
    let (path, duration_ms) = INDEX.read().unwrap().get(id).map(|e| (e.path.clone(), e.duration_ms))?;
    let data = std::fs::read(&path).inspect_err(|e| log::warn!("{id}: can't read {}: {e}", path.display())).ok()?;
    log::info!("{id}: playing {}", path.display());
    Some(Shared::from_file(data, duration_ms))
}

/// A song's cover (JPEG), from Android's media library.
pub fn cover(uri: &str) -> Option<Vec<u8>> {
    let media = uri.strip_prefix(COVER)?;
    #[cfg(target_os = "android")]
    return crate::android::local_cover(media).and_then(|p| std::fs::read(p).ok());
    #[cfg(not(target_os = "android"))]
    {
        let _ = media;
        None
    }
}
