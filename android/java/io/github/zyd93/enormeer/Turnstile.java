package io.github.zyd93.enormeer;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

/**
 * The Better Lyrics API's Cloudflare check: its own challenge page in a WebView that
 * stays out of sight unless Cloudflare asks for an interaction, when it shows in a
 * dialog. The page's widget reports the token; nothing here solves the challenge.
 */
final class Turnstile {
    private static final long SHOW_AFTER = 15_000, GIVE_UP_AFTER = 120_000;

    static void start(MainActivity a, int id, String title, String url, String script) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final WebView web = new WebView(a);
        final boolean[] done = {false};
        final AlertDialog[] dialog = {null};
        final FrameLayout holder = a.overlay;
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        holder.addView(web, new FrameLayout.LayoutParams(1, 1));

        final Runnable finish = () -> {
            if (dialog[0] != null) dialog[0].dismiss();
            if (web.getParent() != null) ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
        };
        final Runnable show = () -> {
            if (done[0] || dialog[0] != null) return;
            // The screen went away meanwhile (the app plays on without one): no dialog.
            if (a.isFinishing() || a.isDestroyed()) {
                done[0] = true;
                Bridge.failed(id, "the app isn't showing");
                finish.run();
                return;
            }
            holder.removeView(web);
            dialog[0] = new AlertDialog.Builder(a).setTitle(title).setView(web)
                .setOnCancelListener(d -> {
                    if (!done[0]) { done[0] = true; Bridge.failed(id, "closed before verification finished"); finish.run(); }
                }).create();
            dialog[0].show();
        };
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void postMessage(String json) {
                ui.post(() -> {
                    if (done[0]) return;
                    try {
                        JSONObject o = new JSONObject(json);
                        switch (o.optString("type")) {
                            case "turnstile-token":
                                done[0] = true;
                                Bridge.ok(id, o.optString("token"));
                                finish.run();
                                break;
                            case "turnstile-error":
                                done[0] = true;
                                Bridge.failed(id, o.optString("error", "Turnstile error"));
                                finish.run();
                                break;
                            case "turnstile-interactive":
                                show.run();
                                break;
                            default:
                                break;
                        }
                    } catch (Exception ignored) {
                    }
                });
            }
        }, "ytmIpc");
        web.setWebViewClient(new WebViewClient() {
            boolean injected;

            @Override
            public void onPageStarted(WebView view, String u, android.graphics.Bitmap favicon) {
                injected = false;
                view.evaluateJavascript(script, null);
                injected = true;
            }

            @Override
            public void onReceivedError(WebView view, android.webkit.WebResourceRequest req, android.webkit.WebResourceError err) {
                // The challenge page itself didn't load (offline, timed out): over now, and
                // the lyrics come from the other sources.
                if (req.isForMainFrame() && !done[0]) {
                    done[0] = true;
                    Bridge.failed(id, "couldn't load the check: " + err.getDescription());
                    finish.run();
                }
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                if (done[0]) return;
                if (!injected) view.evaluateJavascript(script, null);
                ui.postDelayed(show, SHOW_AFTER);
            }
        });
        ui.postDelayed(() -> {
            if (!done[0]) { done[0] = true; Bridge.failed(id, "timed out"); finish.run(); }
        }, GIVE_UP_AFTER);
        web.loadUrl(url);
    }
}
