//! Cloudflare Turnstile for the Better Lyrics API on Android: the API's own challenge
//! page in a WebView (Bridge.turnstile), hidden unless Cloudflare wants an interaction,
//! as the desktop's window is. Nothing here solves or forges the challenge.

use std::path::PathBuf;

use crate::android::{Answer, ask, start_request};

const CHALLENGE: &str = "https://lyrics.api.dacubeking.com/challenge";

/// The challenge page posts to `window.parent`; at top level that's the page itself,
/// so pass those messages to Java's `ytmIpc`.
const BRIDGE: &str = r#"
window.addEventListener('message', function (e) {
  if (e.data && typeof e.data.type === 'string' && e.data.type.indexOf('turnstile-') === 0) {
    ytmIpc.postMessage(JSON.stringify(e.data));
  }
});
window.ytmTurnstileInteractive = function () {
  ytmIpc.postMessage(JSON.stringify({ type: 'turnstile-interactive' }));
};
document.addEventListener('DOMContentLoaded', function () {
  document.querySelectorAll('.cf-turnstile').forEach(function (el) {
    if (!el.getAttribute('data-before-interactive-callback')) {
      el.setAttribute('data-before-interactive-callback', 'ytmTurnstileInteractive');
    }
  });
});
"#;

/// Runs the challenge; returns the Turnstile token.
pub fn obtain(_profile_dir: PathBuf) -> anyhow::Result<String> {
    match ask(|id| start_request("turnstile", id, &[crate::tr!("login-lyrics"), CHALLENGE, BRIDGE])) {
        Answer::Ok(token) if !token.is_empty() => Ok(token),
        Answer::Ok(_) | Answer::Cancelled => anyhow::bail!("lyrics verification failed: closed before verification finished"),
        Answer::Failed(e) => anyhow::bail!("lyrics verification failed: {e}"),
    }
}
