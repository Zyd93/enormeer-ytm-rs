//! Cloudflare Turnstile for the Better Lyrics API on Android: the API's own challenge
//! page in a WebView (Bridge.turnstile), hidden unless Cloudflare wants an interaction,
//! as the desktop's window is. Nothing here solves or forges the challenge.

use std::path::PathBuf;

use crate::android::{Answer, ask, start_request};

const CHALLENGE: &str = "https://lyrics.api.dacubeking.com/challenge";

/// The challenge page posts to `window.parent`; at top level that's the page itself,
/// so pass those messages to Java's `ytmIpc`. Java ends the check at an error, but after
/// some of them Turnstile tries again by itself (the desktop's `retryable_error`): those
/// are held back for 20 seconds, for the token or the interaction that may still come.
const BRIDGE: &str = r#"
var ytmRetry = 0, ytmError = null;
function ytmSay(message) {
  ytmIpc.postMessage(JSON.stringify(message));
}
function ytmRetryable(error) {
  var code = Number(error);
  return code === 110600 || code === 110620 || code === 200500 || (code >= 300000 && code <= 300999) || (code >= 600000 && code <= 600999);
}
window.addEventListener('message', function (e) {
  if (!e.data || typeof e.data.type !== 'string' || e.data.type.indexOf('turnstile-') !== 0) return;
  if (e.data.type === 'turnstile-error' && ytmRetryable(e.data.error)) {
    ytmError = e.data;
    if (!ytmRetry) ytmRetry = setTimeout(function () { ytmSay(ytmError); }, 20000);
    return;
  }
  ytmSay(e.data);
});
window.ytmTurnstileInteractive = function () {
  clearTimeout(ytmRetry);
  ytmRetry = 0;
  ytmSay({ type: 'turnstile-interactive' });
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
