package io.github.zyd93.enormeer;

import android.app.NativeActivity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.util.Rational;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

/**
 * The app's one screen: NativeActivity loads libytm_rs.so, whose android_main runs the
 * same egui app as the desktop. This adds what NativeActivity lacks: the link it was
 * opened with, results from pickers, Back, the system bars' insets, a text field the
 * soft keyboard types into, and picture-in-picture.
 */
public class MainActivity extends NativeActivity {
    static MainActivity current;
    /** Kept once the screen is gone. */
    static android.content.Context app;
    String launchUri;
    KeyboardView keyboard;
    FrameLayout overlay;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // NativeActivity opens the library itself (dlopen), which Java's native method
        // lookup doesn't see: load it through Java too (the same library, opened once).
        System.loadLibrary("ytm_rs");
        // The app may be running already (its last screen went, the music played on): this
        // screen then takes it over, and what was set for the old one is sent again.
        final boolean running = Bridge.ready;
        Bridge.loaded();
        ResumePlayer.hide(this);
        PlayerWidget.update(this);
        current = this;
        app = getApplicationContext();
        launchUri = uriOf(getIntent());
        // Opened again from Recents (or recreated): the link it first came with is old.
        if (savedInstanceState != null || (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) launchUri = null;
        super.onCreate(savedInstanceState);
        if (running) {
            // The running app reads the launch link only when it starts: hand it over.
            if (launchUri != null) {
                Bridge.nativeOpenUri(launchUri);
                launchUri = null;
            }
            Bridge.nativeNewScreen();
            // Window settings that belonged to the old screen.
            if (Bridge.keepOn) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (Bridge.autoPip && Build.VERSION.SDK_INT >= 31) {
                setPictureInPictureParams(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).setAutoEnterEnabled(true).build());
            }
        }

        // NativeActivity sets its own mode over the manifest's, without "hidden at the start".
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        // Drawn edge to edge; the app keeps its controls out of the bars (insets below).
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }

        overlay = new FrameLayout(this);
        keyboard = new KeyboardView(this);
        overlay.addView(keyboard, new FrameLayout.LayoutParams(1, 1));
        addContentView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View decor = getWindow().getDecorView();
        decor.setOnApplyWindowInsetsListener((v, insets) -> {
            sendInsets(insets);
            return v.onApplyWindowInsets(insets);
        });

        watchNetwork();
        Backup.offer(this);
        CrashReport.offer(this);
        updates();
        if (Build.VERSION.SDK_INT <= 29) {
            Bridge.permission(this, "android.permission.WRITE_EXTERNAL_STORAGE");
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // The battery question comes once this one is answered.
            Bridge.permission(this, "android.permission.POST_NOTIFICATIONS");
        } else {
            askBatteryOnce();
        }
    }

    static android.net.ConnectivityManager.NetworkCallback network;

    /**
     * Mobile data or Wi-Fi, now and as it changes: downloads and quality follow
     * (src/network.rs). Once for the process: the app outlives its activities.
     */
    void watchNetwork() {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getApplicationContext().getSystemService(CONNECTIVITY_SERVICE);
        Bridge.nativeNetwork(cm.isActiveNetworkMetered());
        if (network != null) return;
        network = new android.net.ConnectivityManager.NetworkCallback() {
            @Override
            public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities caps) {
                Bridge.nativeNetwork(!caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
            }
        };
        cm.registerDefaultNetworkCallback(network);
    }

    /** Background update checks: none any more (the app checks itself when open). */
    void updates() {
        // New versions show in the app (its update banner), never as a notification: the
        // background check older versions scheduled is dropped.
        Updater.unschedule(this);
    }

    /** First start: ask to be left out of battery optimization (Settings has it after). */
    void askBatteryOnce() {
        android.content.SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
        if (prefs.getBoolean("asked_battery", false) || Bridge.isBatteryExempt(this)) return;
        prefs.edit().putBoolean("asked_battery", true).apply();
        Bridge.askBatteryExempt(this);
    }

    static String uriOf(Intent intent) {
        if (intent == null) return null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) return intent.getStringExtra(Intent.EXTRA_TEXT);
        if (!Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) return null;
        return intent.getData().toString();
    }

    void sendInsets(WindowInsets insets) {
        float density = getResources().getDisplayMetrics().density;
        int l, t, r, b, imeBottom = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            l = i.left; t = i.top; r = i.right; b = i.bottom;
            imeBottom = ime.bottom;
        } else {
            l = insets.getSystemWindowInsetLeft();
            t = insets.getSystemWindowInsetTop();
            r = insets.getSystemWindowInsetRight();
            // Before Android 11 the soft keyboard is part of the bottom inset: the stable one
            // is the navigation bar alone, and anything over it is the keyboard (counted from
            // the window's bottom, as Type.ime() is).
            int bottom = insets.getSystemWindowInsetBottom();
            b = Math.min(bottom, insets.getStableInsetBottom());
            if (bottom > b) imeBottom = bottom;
        }
        try {
            Bridge.nativeInsets(l, t, r, b, imeBottom, density);
        } catch (UnsatisfiedLinkError e) {
            // The library isn't loaded yet; the next change resends.
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String uri = uriOf(intent);
        if (uri != null) Bridge.nativeOpenUri(uri);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == Backup.PICK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Backup.restore(this, data.getData());
            return;
        }
        Pickers.onResult(this, requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        for (String p : permissions) {
            if ("android.permission.POST_NOTIFICATIONS".equals(p)) askBatteryOnce();
        }
    }

    @Override
    public void onBackPressed() {
        // The app closes what's open first, and leaves (playing on) when nothing is.
        Bridge.nativeBack();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) Bridge.nativeBack();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Bridge.nativeConfigChanged();
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        // Home while a video plays: keep watching in a small window.
        if (Bridge.autoPip && Build.VERSION.SDK_INT >= 26 && Build.VERSION.SDK_INT < 31) enterPip();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, Configuration newConfig) {
        super.onPictureInPictureModeChanged(inPip, newConfig);
        // The floating window has no system bars to keep clear of.
        if (inPip) {
            Bridge.nativeInsets(0, 0, 0, 0, 0, getResources().getDisplayMetrics().density);
        } else {
            getWindow().getDecorView().requestApplyInsets();
        }
        Bridge.nativeConfigChanged();
    }

    boolean enterPip() {
        if (Build.VERSION.SDK_INT < 26) return false;
        try {
            return enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
        } catch (IllegalStateException e) {
            return false;
        }
    }

    void showKeyboard(boolean show) {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (show) {
            keyboard.reset();
            keyboard.setFocusable(true);
            keyboard.setFocusableInTouchMode(true);
            keyboard.requestFocus();
            imm.showSoftInput(keyboard, 0);
        } else {
            imm.hideSoftInputFromWindow(keyboard.getWindowToken(), 0);
            keyboard.clearFocus();
            keyboard.setFocusable(false);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        LyricsOverlay.setAppVisible(this, true);
        Bridge.visible(true);
    }

    @Override
    protected void onStop() {
        LyricsOverlay.setAppVisible(this, false);
        Bridge.visible(false);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        // Swiped from Recents: the app plays on from the notification (its ✕ quits), but
        // with nothing playing or paused there's nothing to keep: it quits.
        if (isFinishing() && !isChangingConfigurations() && PlaybackService.state == 0) Bridge.closedByUser();
        if (current == this) current = null;
        super.onDestroy();
    }
}
