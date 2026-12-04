package io.github.zyd93.enormeer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * "Sign in with Google" / "Sign in to Spotify": the service's own sign-in page. Once
 * the flow lands on the app's site with a signed-in session (its session cookie is
 * there), the cookies go back to the app and this closes. Back cancels.
 */
public class WebLoginActivity extends Activity {
    private int id;
    private boolean answered;
    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        id = getIntent().getIntExtra("id", 0);
        setTitle(getIntent().getStringExtra("title"));
        final String home = getIntent().getStringExtra("home");
        final String cookieUrl = getIntent().getStringExtra("cookieUrl");
        final String session = getIntent().getStringExtra("session");
        final String only = getIntent().getStringExtra("only");

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        web = new WebView(this);
        cookies.setAcceptThirdPartyCookies(web, true);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        // Google refuses sign-in from an embedded WebView ("This browser or app may not be
        // secure") when its user agent says so: drop the "; wv" marker and the WebView's
        // version tag, so it reads as the phone's Chrome.
        String ua = s.getUserAgentString().replace("; wv)", ")").replaceAll("Version/[0-9.]+ ", "");
        s.setUserAgentString(ua);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                check(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                check(url);
            }

            private void check(String url) {
                if (answered || url == null || !url.startsWith(home)) return;
                CookieManager.getInstance().flush();
                String all = CookieManager.getInstance().getCookie(cookieUrl);
                if (all == null || !hasCookie(all, session)) return;
                answered = true;
                Bridge.ok(id, only == null || only.isEmpty() ? all : valueOf(all, only));
                finish();
            }
        });
        setContentView(web);
        web.loadUrl(getIntent().getStringExtra("start"));
    }

    static boolean hasCookie(String header, String name) {
        return valueOf(header, name) != null;
    }

    static String valueOf(String header, String name) {
        for (String part : header.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).equals(name)) return p.substring(eq + 1);
        }
        return null;
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (!answered && !isChangingConfigurations()) {
            answered = true;
            Bridge.cancelled(id);
        }
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
