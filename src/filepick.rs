//! The system's file and folder pickers: rfd's dialogs on the desktop, Android's own
//! pickers there (android/pick.rs). Same calls on both.

#[cfg(target_os = "android")]
pub use crate::android::pick::FileDialog;
#[cfg(not(target_os = "android"))]
pub use rfd::FileDialog;
