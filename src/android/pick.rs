//! The system's file pickers, in place of rfd's dialogs: the same calls the desktop
//! makes (`FileDialog::new().add_filter(..).pick_files()`), blocking on the thread
//! that asks. Picked documents are copied into the cache (Android hands out
//! `content://` links, not paths); a picked folder is a path on shared storage, and a
//! file to save goes in the Download folder.

use std::path::{Path, PathBuf};

use super::{Answer, ask, start_request};

/// The phone's shared Download folder: any kind of file may go there, and file managers
/// show it.
const DOWNLOAD: &str = "/storage/emulated/0/Download";

#[derive(Default)]
pub struct FileDialog {
    exts: Vec<String>,
    name: String,
}

impl FileDialog {
    pub fn new() -> Self {
        Self::default()
    }

    /// Android's pickers have no title.
    pub fn set_title(self, _title: impl Into<String>) -> Self {
        self
    }

    pub fn set_directory(self, _dir: impl AsRef<Path>) -> Self {
        self
    }

    /// The name of a file to save.
    pub fn set_file_name(mut self, name: impl Into<String>) -> Self {
        self.name = name.into();
        self
    }

    pub fn add_filter(mut self, _name: impl Into<String>, exts: &[impl ToString]) -> Self {
        self.exts.extend(exts.iter().map(|e| e.to_string().to_ascii_lowercase()));
        self
    }

    fn pick(&self, many: bool) -> Vec<PathBuf> {
        let exts = self.exts.join(",");
        match ask(|id| start_request("pickFiles", id, &[&exts, if many { "1" } else { "0" }])) {
            Answer::Ok(paths) => paths.split('\n').filter(|p| !p.is_empty()).map(PathBuf::from).collect(),
            Answer::Cancelled => Vec::new(),
            Answer::Failed(e) => {
                log::warn!("file picker: {e}");
                Vec::new()
            }
        }
    }

    pub fn pick_file(self) -> Option<PathBuf> {
        self.pick(false).into_iter().next()
    }

    pub fn pick_files(self) -> Option<Vec<PathBuf>> {
        Some(self.pick(true)).filter(|v| !v.is_empty())
    }

    pub fn pick_folder(self) -> Option<PathBuf> {
        match ask(|id| start_request("pickFolder", id, &[])) {
            Answer::Ok(path) if !path.is_empty() => Some(PathBuf::from(path)),
            Answer::Failed(e) => {
                log::warn!("folder picker: {e}");
                None
            }
            _ => None,
        }
    }

    /// Where to save a file: in the Download folder, by a name that's free there. Nothing
    /// is asked, so this one may run on the UI thread: Android's own "save as" would give a
    /// `content://` link, and the callers write to a path.
    pub fn save_file(self) -> Option<PathBuf> {
        let dir = Path::new(DOWNLOAD);
        let _ = std::fs::create_dir_all(dir);
        let path = free_path(dir, &self.name);
        log::info!("saving to {}", path.display());
        Some(path)
    }
}

/// `name` in `dir`, or "name (2).ext" and on if that's taken.
fn free_path(dir: &Path, name: &str) -> PathBuf {
    let (stem, ext) = name.rsplit_once('.').map_or((name, String::new()), |(stem, ext)| (stem, format!(".{ext}")));
    let mut path = dir.join(name);
    let mut n = 2;
    while path.exists() {
        path = dir.join(format!("{stem} ({n}){ext}"));
        n += 1;
    }
    path
}
