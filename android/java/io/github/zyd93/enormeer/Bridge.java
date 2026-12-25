package io.github.zyd93.enormeer;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.LocaleList;
import android.view.WindowManager;
import android.webkit.CookieManager;

import java.io.File;
import java.util.TimeZone;

/**
 * What the Rust side (src/android/mod.rs) calls, and the native functions it answers
 * through. Rust calls from its own threads: anything touching views goes to the UI thread.
 */
public final class Bridge {
    private Bridge() {}

    /** The main thread: Rust calls from threads of its own, which have no Looper. */
    static final android.os.Handler UI = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Picture-in-picture when Home is pressed (a video showing). */
    static volatile boolean autoPip;

    // ---- answers to Rust
    static native void nativeAnswer(int id, int kind, String value);
    static native void nativeOpenUri(String uri);
    static native void nativeInsets(int left, int top, int right, int bottom, int ime, float density);
    static native void nativeText(String text);
    static native void nativeKey(int key);
    static native void nativeBack();
    static native void nativeConfigChanged();
    static native void nativeTray(int what);
    static native void nativeMediaEvent(int kind, long arg);
    static native void nativeNetwork(boolean metered);
    static native void nativeInstallFailed(String why);
    static native void nativeAutoPlay(String mediaId);
    /** A new screen took over the running app: settings made for the last one go again. */
    static native void nativeNewScreen();

    /**
     * Whether the app's native side is loaded in this process. Android can start the
     * process for a media button, the widget or Android Auto alone, without the app: the
     * native methods aren't there then (UnsatisfiedLinkError).
     */
    static volatile boolean ready;
    /** Songs picked in Android Auto before the app was running: handed over when it is. */
    static final java.util.List<String> pendingAutoPlay = new java.util.ArrayList<>();
    /** When the first of those came: picks older than a minute aren't played any more. */
    static long pendingSince;

    /** A media control (see nativeMediaEvent); with the app not running, play opens it. */
    static void media(int kind, long arg) {
        PlaybackService.touched();
        if (ready) nativeMediaEvent(kind, arg);
        else if (kind == 0 || kind == 2) openApp();
    }

    static void tray(int what) {
        PlaybackService.touched();
        if (ready) nativeTray(what);
        else if (what == 1) openApp();
    }

    /** The app's context, with or without its screen (the app plays on without one). */
    static Context appContext() {
        if (PlaybackService.app != null) return PlaybackService.app;
        Activity a = MainActivity.current;
        return a == null ? null : a.getApplicationContext();
    }

    static void autoPlay(String mediaId) {
        if (ready) {
            nativeAutoPlay(mediaId);
            return;
        }
        synchronized (pendingAutoPlay) {
            if (pendingAutoPlay.isEmpty()) pendingSince = android.os.SystemClock.elapsedRealtime();
            pendingAutoPlay.add(mediaId);
        }
        openApp();
    }

    /** The library just loaded: what came in before. */
    static void loaded() {
        ready = true;
        synchronized (pendingAutoPlay) {
            // A song picked in the car a minute ago or more doesn't start now.
            if (android.os.SystemClock.elapsedRealtime() - pendingSince < 60_000) {
                for (String id : pendingAutoPlay) nativeAutoPlay(id);
            }
            pendingAutoPlay.clear();
        }
    }

    /** Starts the app (Android may not allow it from the background; nothing happens then). */
    static void openApp() {
        Context c = PlaybackService.app;
        if (c == null) return;
        try {
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (RuntimeException ignored) {
        }
    }

    public static void fetching(Object passed, String on) {
        PlaybackService.setFetching("1".equals(on));
    }

    static native void nativeVisible(boolean visible);

    /** The app in sight or not: background work slows down when it isn't. */
    static void visible(boolean on) {
        PlaybackService.setVisible(on);
        if (ready) nativeVisible(on);
    }

    static void ok(int id, String value) { nativeAnswer(id, 0, value); }
    static void cancelled(int id) { nativeAnswer(id, 1, null); }
    static void failed(int id, String why) { nativeAnswer(id, 2, why); }

    private static MainActivity main(Activity a) {
        return a instanceof MainActivity ? (MainActivity) a : MainActivity.current;
    }

    // ---- simple queries
    public static String takeLaunchUri(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        MainActivity m = main(a);
        if (m == null) return null;
        String uri = m.launchUri;
        m.launchUri = null;
        return uri;
    }

    public static String languages(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        LocaleList list = a.getResources().getConfiguration().getLocales();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(list.get(i).toLanguageTag());
        }
        return sb.toString();
    }

    public static String timeZone(Object passed) {
        return TimeZone.getDefault().getID();
    }

    public static String darkMode(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        int mode = a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES ? "1" : "0";
    }

    /** "tv", "tablet" or "phone". */
    public static String formFactor(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return "phone";
        Configuration cfg = a.getResources().getConfiguration();
        if ((cfg.uiMode & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION) return "tv";
        return cfg.smallestScreenWidthDp >= 600 ? "tablet" : "phone";
    }

    public static String fontScale(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        return Float.toString(a.getResources().getConfiguration().fontScale);
    }

    public static String audioRoute(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        AudioDeviceInfo best = null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            boolean external = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_USB_HEADSET
                || t == AudioDeviceInfo.TYPE_USB_DEVICE || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET);
            if (external) { best = d; break; }
        }
        if (best == null) return "Phone speaker";
        CharSequence name = best.getProductName();
        return name == null ? "Headphones" : name.toString();
    }

    /** The clipboard's text, for a Paste button: egui has no paste menu on a touch screen. */
    public static String clipboardText(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            CharSequence text = clip.getItemAt(0).coerceToText(a);
            return text == null ? null : text.toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- actions
    public static void openUrl(Object passed, String url) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        UI.post(() -> {
            Uri uri = Uri.parse(url);
            // Links this app opens itself (see the manifest) would come straight back here:
            // those go to the browser.
            if ("music.youtube.com".equalsIgnoreCase(uri.getHost()) || "aerimusic.app".equalsIgnoreCase(uri.getHost())) {
                try {
                    a.startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
                        .setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                } catch (ActivityNotFoundException ignored) {
                    // No browser that says it is one: as any other link.
                }
            }
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException ignored) {
            }
        });
    }

    public static void openPath(Object passed, String path) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        UI.post(() -> {
            File f = new File(path);
            Uri uri = FilesProvider.uriFor(f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            if (f.isDirectory()) {
                // No standard "show folder": the Files app's own view of it, where there is one.
                i.setDataAndType(Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"
                    + Uri.encode(relativeToStorage(f))), "vnd.android.document/directory");
            } else {
                String type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f.getName()));
                i.setDataAndType(uri, type == null ? "audio/*" : type);
            }
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                a.startActivity(i);
            } catch (ActivityNotFoundException e) {
                try {
                    a.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException ignored) {
                }
            }
        });
    }

    public static void editPath(Object passed, String path) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        UI.post(() -> {
            Intent i = new Intent(Intent.ACTION_EDIT).setDataAndType(FilesProvider.uriFor(new File(path)), "text/plain")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                a.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException ignored) {
            }
        });
    }

    static String relativeToStorage(File f) {
        String p = f.getAbsolutePath();
        String root = android.os.Environment.getExternalStorageDirectory().getAbsolutePath() + "/";
        return p.startsWith(root) ? p.substring(root.length()) : p;
    }

    static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
    }

    public static void shareText(Object passed, String text) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        UI.post(() -> {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
            a.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        });
    }

    public static void moveToBack(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        UI.post(() -> a.moveTaskToBack(true));
    }

    /** The app is quitting (Quit, or closed from Recents): it ends its process itself
     *  once it has saved (android_main), or this does after a few seconds. */
    static volatile boolean quitting;

    public static void quit(Object passed) {
        UI.post(() -> {
            quitting = true;
            Context c = PlaybackService.app != null ? PlaybackService.app : MainActivity.current;
            if (c != null) PlaybackService.stop(c);
            Activity a = MainActivity.current;
            if (a != null) a.finishAndRemoveTask();
            UI.postDelayed(Bridge::endProcess, 5000);
        });
    }

    /** Opens the app again once this process has ended, for a setting that needs a restart. */
    public static void relaunch(Object passed) {
        Context c = MainActivity.app;
        if (c != null) RestartActivity.start(c);
    }

    /**
     * Swiped away from Recents: the app quits, as with the notification's Quit (Android
     * may keep the process; half a running app would keep playing with dead controls).
     */
    static void closedByUser() {
        if (quitting) return;
        quitting = true;
        if (ready) nativeTray(2);
        UI.postDelayed(Bridge::endProcess, ready ? 5000 : 0);
    }

    static void endProcess() {
        Context c = PlaybackService.app;
        if (c != null) {
            // Ended on purpose: nothing to carry on with, and the service isn't to come back.
            ResumePlayer.setResumable(c, false);
            c.stopService(new Intent(c, PlaybackService.class));
            // The playing notification only (never the paused player of an earlier end).
            ((android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(1);
            if (PlaybackService.session != null) PlaybackService.session.release();
        }
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    public static void showKeyboard(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        MainActivity m = main(a);
        if (m != null) UI.post(() -> m.showKeyboard(true));
    }

    public static void hideKeyboard(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        MainActivity m = main(a);
        if (m != null) UI.post(() -> m.showKeyboard(false));
    }

    public static void lightBars(Object passed, String on) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        final boolean light = "1".equals(on);
        UI.post(() -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = a.getWindow().getInsetsController();
                if (c == null) return;
                int both = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(light ? both : 0, both);
            } else {
                android.view.View d = a.getWindow().getDecorView();
                int f = d.getSystemUiVisibility();
                int both = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                d.setSystemUiVisibility(light ? f | both : f & ~both);
            }
        });
    }

    /** Kept for a new screen of the running app (MainActivity.onCreate). */
    static volatile boolean keepOn;

    public static void keepScreenOn(Object passed, String on) {
        keepOn = "1".equals(on);
        final Activity a = MainActivity.current;
        if (a == null) return;
        UI.post(() -> {
            if ("1".equals(on)) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    public static String enterPip(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        MainActivity m = main(a);
        if (m == null) return "0";
        final boolean[] ok = {false, false}; // the answer, and whether it's in
        final Object lock = new Object();
        UI.post(() -> {
            synchronized (lock) {
                ok[0] = m.enterPip();
                ok[1] = true;
                lock.notifyAll();
            }
        });
        long until = System.currentTimeMillis() + 1000;
        synchronized (lock) {
            while (!ok[1]) {
                long left = until - System.currentTimeMillis();
                if (left <= 0) break;
                try { lock.wait(left); } catch (InterruptedException e) { break; }
            }
        }
        return ok[0] ? "1" : "0";
    }

    public static void setAutoPip(Object passed, String on) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        autoPip = "1".equals(on);
        // Android 12 on: the system goes to picture-in-picture by itself on Home (and the
        // gesture), which onUserLeaveHint doesn't always hear.
        if (Build.VERSION.SDK_INT >= 31) {
            final boolean auto = autoPip;
            UI.post(() -> a.setPictureInPictureParams(new android.app.PictureInPictureParams.Builder()
                .setAspectRatio(new android.util.Rational(16, 9)).setAutoEnterEnabled(auto).build()));
        }
    }

    private static android.net.wifi.WifiManager.MulticastLock multicastLock;

    public static void multicast(Object passed, String on) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        synchronized (Bridge.class) {
            if (multicastLock == null) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) a.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                multicastLock = wm.createMulticastLock("ytm-rs:airplay");
                multicastLock.setReferenceCounted(false);
            }
            if ("1".equals(on)) multicastLock.acquire(); else if (multicastLock.isHeld()) multicastLock.release();
        }
    }

    // ---- Library › On this phone

    static String musicPermission() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO" : "android.permission.READ_EXTERNAL_STORAGE";
    }

    /**
     * Every song in Android's media library, as a JSON array of
     * {id, title, artist, album, duration, track, path}; null until reading music is
     * allowed (it's asked for then). The app's own downloads are left out: Library ›
     * Downloads has them.
     */
    public static String localSongs(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        if (a.checkSelfPermission(musicPermission()) != PackageManager.PERMISSION_GRANTED) {
            UI.post(() -> a.requestPermissions(new String[] {musicPermission()}, 8));
            return null;
        }
        org.json.JSONArray out = new org.json.JSONArray();
        String[] cols = {
            android.provider.MediaStore.Audio.Media._ID,
            android.provider.MediaStore.Audio.Media.TITLE,
            android.provider.MediaStore.Audio.Media.ARTIST,
            android.provider.MediaStore.Audio.Media.ALBUM,
            android.provider.MediaStore.Audio.Media.DURATION,
            android.provider.MediaStore.Audio.Media.TRACK,
            android.provider.MediaStore.Audio.Media.DATA,
        };
        try (android.database.Cursor c = a.getContentResolver().query(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                cols, android.provider.MediaStore.Audio.Media.IS_MUSIC + " != 0", null, null)) {
            if (c == null) return out.toString();
            while (c.moveToNext()) {
                String path = c.getString(6);
                if (path == null || path.contains("/Music/ytm-rs/")) continue;
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("id", c.getLong(0));
                o.put("title", c.getString(1));
                o.put("artist", c.getString(2));
                o.put("album", c.getString(3));
                o.put("duration", c.getLong(4));
                o.put("track", c.getInt(5));
                o.put("path", path);
                out.put(o);
            }
        } catch (Exception e) {
            android.util.Log.w("enormeer", "music library: " + e);
        }
        return out.toString();
    }

    /** A song's cover from the media library, written to the cache once: its path, or null. */
    public static String localCover(Object passed, String mediaId) {
        // Without a screen too: the notification, lock screen and Android Auto show it.
        final Context a = appContext();
        if (a == null) return null;
        File out = new File(a.getCacheDir(), "covers/" + mediaId + ".jpg");
        if (out.isFile()) return out.length() > 0 ? out.getAbsolutePath() : null;
        out.getParentFile().mkdirs();
        android.graphics.Bitmap bmp = null;
        Uri uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Long.parseLong(mediaId));
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                bmp = a.getContentResolver().loadThumbnail(uri, new android.util.Size(300, 300), null);
            } else {
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                r.setDataSource(a, uri);
                byte[] pic = r.getEmbeddedPicture();
                r.release();
                if (pic != null) bmp = android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.length);
            }
        } catch (Exception ignored) {
        }
        try (java.io.FileOutputStream os = new java.io.FileOutputStream(out)) {
            // No cover: an empty file, so it isn't looked for again.
            if (bmp != null) bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, os);
        } catch (Exception e) {
            return null;
        }
        return bmp != null ? out.getAbsolutePath() : null;
    }

    static boolean isBatteryExempt(Context c) {
        android.os.PowerManager pm = (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    /** Android's own "let this app run in the background" question. */
    static void askBatteryExempt(Activity a) {
        UI.post(() -> {
            try {
                a.startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + a.getPackageName())));
            } catch (ActivityNotFoundException e) {
                openBatterySettings(a);
            }
        });
    }

    /** The app's own page in Android's settings (battery: Unrestricted, and the phone maker's extras). */
    static void openBatterySettings(Activity a) {
        UI.post(() -> {
            try {
                a.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.getPackageName())));
            } catch (ActivityNotFoundException ignored) {
            }
        });
    }

    public static String batteryExempt(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return null;
        return isBatteryExempt(a) ? "1" : "0";
    }

    public static void requestBatteryExempt(Object passed) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        if (isBatteryExempt(a)) openBatterySettings(a); else askBatteryExempt(a);
    }

    public static String autoResume(Object passed) {
        final Activity a = MainActivity.current;
        return a == null ? null : PlaybackService.autoResume(a) ? "1" : "0";
    }

    public static void setAutoResume(Object passed, String on) {
        final Activity a = MainActivity.current;
        if (a != null) a.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putBoolean("auto_resume", "1".equals(on)).apply();
    }

    public static String versionName(Object passed) {
        // Without a screen too: the update check runs in the background.
        Context c = appContext();
        return c == null ? null : Updater.installedVersion(c);
    }

    public static void installApk(Object passed, String path) {
        final Activity a = MainActivity.current;
        if (a == null) return;
        new Thread(() -> Installer.install(a, new File(path)), "install").start();
    }

    public static void floatingLyrics(Object passed, String on) {
        final Activity a = MainActivity.current;
        if (a != null) LyricsOverlay.setEnabled(a, "1".equals(on));
    }

    public static void lyricLine(Object passed, String text) {
        final Activity a = MainActivity.current;
        if (a != null) LyricsOverlay.setLine(a, text);
    }

    public static void autoLists(Object passed, String json) {
        AutoService.update(json);
    }

    public static boolean hasPermission(Object passed, String name) {
        final Activity a = MainActivity.current;
        return a != null && a.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean permission(Object passed, String name) {
        final Activity a = MainActivity.current;
        if (a == null) return false;
        if (a.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) return true;
        UI.post(() -> a.requestPermissions(new String[] {name}, 7));
        return false;
    }

    // ---- requests answered later
    public static void signIn(Object passed, int id, String title, String start, String home, String cookieUrl, String sessionCookie, String only) {
        final Activity a = MainActivity.current;
        if (a == null) { failed(id, "the app isn't showing"); return; }
        UI.post(() -> {
            Intent i = new Intent(a, WebLoginActivity.class)
                .putExtra("id", id).putExtra("title", title).putExtra("start", start).putExtra("home", home)
                .putExtra("cookieUrl", cookieUrl).putExtra("session", sessionCookie).putExtra("only", only);
            a.startActivity(i);
        });
    }

    public static void clearCookies(Object passed, int id) {
        UI.post(() -> {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
        });
    }

    // These need the app on screen. Without it they're answered at once: the Rust side
    // waits for an answer, and one that never comes would hold it (and its locks) forever.
    public static void turnstile(Object passed, int id, String title, String url, String script) {
        final MainActivity m = MainActivity.current;
        if (m == null || m.isFinishing()) { failed(id, "the app isn't showing"); return; }
        UI.post(() -> Turnstile.start(m, id, title, url, script));
    }

    public static void pickFiles(Object passed, int id, String exts, String many) {
        final MainActivity m = MainActivity.current;
        if (m == null || m.isFinishing()) { failed(id, "the app isn't showing"); return; }
        UI.post(() -> Pickers.pickFiles(m, id, exts, "1".equals(many)));
    }

    public static void pickFolder(Object passed, int id) {
        final MainActivity m = MainActivity.current;
        if (m == null || m.isFinishing()) { failed(id, "the app isn't showing"); return; }
        UI.post(() -> Pickers.pickFolder(m, id));
    }

    // ---- the media session (vendor/souvlaki/src/platform/android)
    public static void mediaMetadata(Object passed, String title, String artist, String album, String cover, long durationMs) {
        Context c = appContext();
        if (c == null) return;
        PlaybackService.metadata(c, title, artist, album, cover, durationMs);
    }

    public static void mediaPlayback(Object passed, int state, long positionMs) {
        Context c = appContext();
        if (c == null) return;
        PlaybackService.playback(c, state, positionMs);
    }

    public static void mediaShuffle(Object passed, boolean on) {
        PlaybackService.shuffle(on);
    }

    public static void mediaRepeat(Object passed, int mode) {
        PlaybackService.repeat(mode);
    }

    public static void mediaStop(Object passed) {
        Context c = appContext();
        if (c == null) return;
        PlaybackService.stop(c);
    }
}
