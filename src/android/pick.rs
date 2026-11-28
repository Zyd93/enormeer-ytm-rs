//! The system's file pickers, in place of rfd's dialogs: the same calls the desktop
//! makes (`FileDialog::new().add_filter(..).pick_files()`), blocking on the thread
//! that asks. Picked documents are copied into the cache (Android hands out
//! `content://` links, not paths); a picked folder is a path on shared storage.

use std::path::PathBuf;

use super::{Answer, ask, start_request};

#[derive(Default)]
pub struct FileDialog {
    exts: Vec<String>,
}

impl FileDialog {
    pub fn new() -> Self {
        Self::default()
    }

    /// Android's pickers have no title.
    pub fn set_title(self, _title: impl Into<String>) -> Self {
        self
    }

    pub fn set_directory(self, _dir: impl AsRef<std::path::Path>) -> Self {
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
}
