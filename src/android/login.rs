//! "Sign in with Google" and "Sign in to Spotify" on Android: the service's normal
//! sign-in page in Android's WebView (android/java/.../WebLoginActivity.java), which,
//! once the flow lands on the app's site, reads the session cookies (HttpOnly ones
//! included) from its CookieManager and hands them back. Same calls as the desktop's
//! login.rs, which opens a webview window in a child process.

use std::path::PathBuf;

use crate::android::{Answer, ask, start_request};

#[derive(Clone, Copy)]
pub enum Site {
    Google,
    Spotify,
}

impl Site {
    fn title(self) -> &'static str {
        match self {
            Site::Google => crate::tr!("login-youtube"),
            Site::Spotify => crate::tr!("transfer-sign-in-spotify"),
        }
    }

    fn start(self) -> &'static str {
        match self {
            Site::Google => "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F",
            Site::Spotify => "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F",
        }
    }

    fn home(self) -> &'static str {
        match self {
            Site::Google => "https://music.youtube.com/",
            Site::Spotify => "https://open.spotify.com/",
        }
    }

    fn session_cookie(self) -> &'static str {
        match self {
            Site::Google => "SAPISID",
            Site::Spotify => "sp_dc",
        }
    }
}

pub enum Outcome {
    /// Google: the `Cookie` header value for youtube.com. Spotify: the `sp_dc` cookie's value.
    Cookie(String),
    Cancelled,
    Failed(String),
}

/// Show the sign-in page; `done` is called exactly once, from another thread.
pub fn spawn(site: Site, _profile_dir: PathBuf, done: impl FnOnce(Outcome) + Send + 'static) {
    std::thread::Builder::new()
        .name("login".into())
        .spawn(move || {
            // Google: every youtube.com cookie as a header; Spotify: just sp_dc.
            let cookie_url = match site {
                Site::Google => "https://www.youtube.com/",
                Site::Spotify => "https://open.spotify.com/",
            };
            let only = match site {
                Site::Google => "",
                Site::Spotify => "sp_dc",
            };
            let answer = ask(|id| start_request("signIn", id, &[site.title(), site.start(), site.home(), cookie_url, site.session_cookie(), only]));
            done(match answer {
                Answer::Ok(c) if !c.is_empty() => Outcome::Cookie(c),
                Answer::Ok(_) | Answer::Cancelled => Outcome::Cancelled,
                Answer::Failed(e) => Outcome::Failed(e),
            });
        })
        .expect("spawn login thread");
}

/// Sign-out: Android keeps one WebView profile per app, so its cookies are cleared for
/// the next sign-in to start fresh.
pub fn forget(_profile_dir: &std::path::Path) {
    crate::android::start_request("clearCookies", 0, &[]);
}
