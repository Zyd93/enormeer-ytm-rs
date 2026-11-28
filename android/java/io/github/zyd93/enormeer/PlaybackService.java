package io.github.zyd93.enormeer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Keeps the music going with the app in the background or the screen off: a
 * foreground service with the media session (lock screen, notification, headset,
 * Bluetooth, Android Auto, watches), audio focus (a call or another app's sound
 * pauses it), a pause when headphones come out, and wake and Wi-Fi locks while playing.
 * The audio itself plays in the Rust engine; this only keeps Android from stopping it.
 */
public class PlaybackService extends Service {
    private static final String CHANNEL = "playback";
    private static final int NOTIFICATION = 1;
    private static final String ACTION = "io.github.zyd93.enormeer.ACTION";

    static Context app;
    static MediaSession session;
    static PlaybackService running;
    static final Handler ui = new Handler(Looper.getMainLooper());

    static String title = "", artist = "", album = "", cover = "";
    static long duration = -1;
    static Bitmap art;
    static int state; // 0 stopped, 1 paused, 2 playing
    static long position = -1;
    static boolean shuffleOn;
    static int repeatMode;

    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private AudioFocusRequest focus;
    private boolean resumeOnGain;
    private boolean noisyRegistered;

    // ---- from Rust (any thread)

    static void metadata(Context c, String t, String a, String al, String cov, long dur) {
        ui.post(() -> {
            ensureSession(c);
            boolean newCover = !cov.equals(cover);
            title = t; artist = a; album = al; cover = cov; duration = dur;
            ResumePlayer.remember(app, t, a, al);
            if (newCover) {
                art = null;
                loadArt(cov);
            }
            pushMetadata();
            refresh();
        });
    }

    static void playback(Context c, int s, long pos) {
        ui.post(() -> {
            ensureSession(c);
            int was = state;
            state = s;
            ResumePlayer.setResumable(c, s != 0);
            if ((was != 0) != (s != 0)) hideFromRecents(c, s != 0);
            position = pos;
            pushState();
            if (s == 0) {
                stop(c);
                return;
            }
            if (s == 2 && running == null) {
                Intent i = new Intent(c, PlaybackService.class);
                try {
                    if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
                } catch (RuntimeException e) {
                    android.util.Log.w("enormeer", "playback service: " + e);
                }
            } else {
                refresh();
            }
            if (running != null && was != s) running.onPlayingChanged(s == 2);
            if (was != s) idleCheck();
        });
    }

    // ---- closing by itself: an hour paused with the app out of sight and untouched

    static final long IDLE_CLOSE = 60 * 60 * 1000L;
    static boolean visible = true;
    private static final android.app.AlarmManager.OnAlarmListener idleClose = () -> {
        if (state != 2 && !visible) {
            android.util.Log.i("enormeer", "an hour paused, unused: closing");
            Bridge.tray(2);
        }
    };

    static void setVisible(boolean on) {
        ui.post(() -> {
            visible = on;
            idleCheck();
        });
    }

    /** Any control used (the notification, lock screen, headset, widget): the hour starts over. */
    static void touched() {
        ui.post(PlaybackService::idleCheck);
    }

    /** Paused and out of sight: closing in an hour (starting over); otherwise not. An
     *  alarm, not a Handler: a Handler's clock stops while the phone sleeps. */
    static void idleCheck() {
        if (app == null) return;
        android.app.AlarmManager am = (android.app.AlarmManager) app.getSystemService(ALARM_SERVICE);
        am.cancel(idleClose);
        if (state != 2 && !visible) {
            am.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + IDLE_CLOSE,
                "enormeer:idle-close", idleClose, ui);
        }
    }

    /**
     * With a song loaded (playing or paused), the app isn't in Recents: some phones
     * (ColorOS, and others) end the whole app when its card is swiped away or "Close all"
     * is used, music or not. The player in the notifications (and the app's icon) bring
     * it back; its ✕ ends it. With nothing loaded it's in Recents as usual.
     */
    static void hideFromRecents(Context c, boolean hide) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(ACTIVITY_SERVICE);
            for (android.app.ActivityManager.AppTask t : am.getAppTasks()) t.setExcludeFromRecents(hide);
        } catch (RuntimeException e) {
            android.util.Log.w("enormeer", "recents: " + e);
        }
    }

    static void shuffle(boolean on) {
        ui.post(() -> { shuffleOn = on; pushState(); });
    }

    static void repeat(int mode) {
        ui.post(() -> { repeatMode = mode; pushState(); });
    }

    static void stop(Context c) {
        ui.post(() -> {
            state = 0;
            ResumePlayer.setResumable(c, false);
            if (running != null) running.stopSelf();
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            nm.cancel(NOTIFICATION);
            if (session != null) session.setActive(false);
        });
    }

    static void mediaKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY: Bridge.media(0, 0); break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: Bridge.media(1, 0); break;
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: Bridge.media(2, 0); break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: Bridge.media(3, 0); break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: Bridge.media(4, 0); break;
            case KeyEvent.KEYCODE_MEDIA_STOP: Bridge.media(5, 0); break;
            default: break;
        }
    }

    // ---- the session

    static void ensureSession(Context c) {
        if (session != null) return;
        app = c.getApplicationContext();
        session = new MediaSession(app, "ytm-rs");
        watchOutputs(app);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { Bridge.media(0, 0); }
            @Override public void onPause() { Bridge.media(1, 0); }
            @Override public void onSkipToNext() { Bridge.media(3, 0); }
            @Override public void onSkipToPrevious() { Bridge.media(4, 0); }
            @Override public void onStop() { Bridge.media(1, 0); }
            @Override public void onSeekTo(long pos) { Bridge.media(6, pos); }
            // Android Auto: a song picked from Up next, Downloads or On this phone.
            @Override public void onPlayFromMediaId(String mediaId, android.os.Bundle extras) { Bridge.autoPlay(mediaId); }
            @Override public void onFastForward() { Bridge.media(7, 10_000); }
            @Override public void onRewind() { Bridge.media(8, 10_000); }
            @Override public void onCustomAction(String action, android.os.Bundle extras) {
                if ("shuffle".equals(action)) Bridge.media(9, shuffleOn ? 0 : 1);
                else if ("repeat".equals(action)) Bridge.media(10, (repeatMode + 1) % 3);
                else if ("close".equals(action)) Bridge.tray(2);
            }
            @Override public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (key != null && key.getAction() == KeyEvent.ACTION_DOWN) {
                    mediaKey(key.getKeyCode());
                    return true;
                }
                return super.onMediaButtonEvent(intent);
            }
        });
        Intent open = new Intent(app, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        session.setSessionActivity(PendingIntent.getActivity(app, 0, open, PendingIntent.FLAG_IMMUTABLE));
        Intent button = new Intent(Intent.ACTION_MEDIA_BUTTON).setClass(app, MediaButtonReceiver.class);
        session.setMediaButtonReceiver(PendingIntent.getBroadcast(app, 0, button, PendingIntent.FLAG_IMMUTABLE));

        NotificationManager nm = (NotificationManager) app.getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Playing", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        app.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                switch (intent.getIntExtra("what", -1)) {
                    case 0: Bridge.media(4, 0); break;
                    case 1: Bridge.media(2, 0); break;
                    case 2: Bridge.media(3, 0); break;
                    case 3: Bridge.tray(1); break;
                    case 4: Bridge.tray(2); break;
                    default: break;
                }
            }
        }, new IntentFilter(ACTION), Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_NOT_EXPORTED : 0);
    }

    static void pushMetadata() {
        MediaMetadata.Builder b = new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, album);
        if (duration > 0) b.putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
        if (art != null) b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
        session.setMetadata(b.build());
    }

    static void pushState() {
        if (session == null) return;
        int s = state == 2 ? PlaybackState.STATE_PLAYING : state == 1 ? PlaybackState.STATE_PAUSED : PlaybackState.STATE_STOPPED;
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO
            | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_STOP;
        PlaybackState.Builder b = new PlaybackState.Builder()
            .setActions(actions)
            .setState(s, position < 0 ? PlaybackState.PLAYBACK_POSITION_UNKNOWN : position, state == 2 ? 1f : 0f, SystemClock.elapsedRealtime());
        // The media player (Android 13+) shows two of these next to previous, play and
        // next: shuffle, and ✕, which closes the app. Repeat stays in the app.
        b.addCustomAction(new PlaybackState.CustomAction.Builder("shuffle", shuffleOn ? "Shuffle on" : "Shuffle off",
            android.R.drawable.ic_menu_rotate).build());
        b.addCustomAction(new PlaybackState.CustomAction.Builder("close", "Close Enormeer",
            android.R.drawable.ic_menu_close_clear_cancel).build());
        session.setPlaybackState(b.build());
        session.setActive(state != 0);
    }

    static void loadArt(final String url) {
        if (url == null || url.isEmpty()) return;
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                byte[] data = null;
                if (url.startsWith("localcover:")) {
                    String path = Bridge.localCover(null, url.substring("localcover:".length()));
                    if (path != null) data = java.nio.file.Files.readAllBytes(new java.io.File(path).toPath());
                } else if (url.startsWith("http")) {
                    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(10_000);
                    conn.setReadTimeout(15_000);
                    try (InputStream in = conn.getInputStream()) { data = readAll(in); }
                } else {
                    data = java.nio.file.Files.readAllBytes(new java.io.File(url.startsWith("file://") ? url.substring(7) : url).toPath());
                }
                if (data != null) bmp = decodeSmall(data);
            } catch (Exception ignored) {
            }
            final Bitmap got = bmp;
            ui.post(() -> {
                if (!url.equals(cover) || got == null) return;
                art = got;
                ResumePlayer.rememberArt(app, got);
                pushMetadata();
                refresh();
            });
        }, "cover-art").start();
    }

    /** Covers go to the notification, lock screen and widget over Binder (1 MB at most):
     *  at most ART_PX across, which is all they show anyway. */
    static final int ART_PX = 512;

    static Bitmap decodeSmall(byte[] data) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= ART_PX) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (b == null) return null;
        int big = Math.max(b.getWidth(), b.getHeight());
        if (big <= ART_PX) return b;
        float k = ART_PX / (float) big;
        return Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
    }

    static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1 << 15];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /** A song downloading: Wi-Fi is held at full speed only then (a song takes seconds). */
    static volatile boolean fetching;

    /** Let go of Wi-Fi a few seconds after the last block, not between blocks. */
    private static final Runnable wifiIdle = () -> {
        fetching = false;
        if (running != null) running.updateWifi();
    };

    static void setFetching(boolean on) {
        ui.post(() -> {
            ui.removeCallbacks(wifiIdle);
            if (on) {
                fetching = true;
                if (running != null) running.updateWifi();
            } else {
                ui.postDelayed(wifiIdle, 3000);
            }
        });
    }

    private void updateWifi() {
        if (wifi == null) return;
        if (fetching && state != 0) wifi.acquire();
        else if (wifi.isHeld()) wifi.release();
    }

    static PendingIntent action(int what) {
        Intent i = new Intent(ACTION).setPackage(app.getPackageName()).putExtra("what", what);
        return PendingIntent.getBroadcast(app, 100 + what, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static Notification build() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(app, CHANNEL) : new Notification.Builder(app);
        boolean playing = state == 2;
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title.isEmpty() ? "Enormeer" : title)
            .setContentText(artist)
            .setSubText(album.isEmpty() ? null : album)
            .setLargeIcon(art)
            .setContentIntent(session.getController().getSessionActivity())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            // Paused, it can be swiped away, which closes the app (as ✕ does).
            .setOngoing(playing)
            .setDeleteIntent(action(4))
            .setShowWhen(false)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Previous", action(0)).build())
            .addAction(new Notification.Action.Builder(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                playing ? "Pause" : "Play", action(1)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", action(2)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_search, "Recognize song", action(3)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Quit", action(4)).build())
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2));
        return b.build();
    }

    static void refresh() {
        if (app != null) PlayerWidget.update(app);
        if (session == null || state == 0) return;
        NotificationManager nm = (NotificationManager) app.getSystemService(NOTIFICATION_SERVICE);
        nm.notify(NOTIFICATION, build());
    }

    // ---- the service

    @Override
    public void onCreate() {
        super.onCreate();
        ensureSession(this);
        running = this;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ytm-rs:playback");
        wake.setReferenceCounted(false);
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wifi = wm.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_HIGH_PERF : WifiManager.WIFI_MODE_FULL, "ytm-rs:playback");
        wifi.setReferenceCounted(false);
        // Created with no app in this process: Android starting it again after the app was
        // ended from outside (a phone maker's Recents ends the whole app when its card is
        // swiped away, music or not). It may never get a start call then, so it's handled
        // here.
        if (!Bridge.ready) ui.post(this::orphaned);
    }

    private boolean orphanHandled;

    /**
     * No app to play anything: the old player Android puts back (its controls would do
     * nothing) goes, and the song it was on waits as a paused player (ResumePlayer).
     */
    private void orphaned() {
        if (orphanHandled) return;
        orphanHandled = true;
        android.util.Log.i("enormeer", "started again after the app was ended from outside");
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(NOTIFICATION);
        ResumePlayer.show(this);
        stopSelf();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (key != null && key.getAction() == KeyEvent.ACTION_DOWN) mediaKey(key.getKeyCode());
        }
        // Started with no app in this process: see onCreate.
        if (!Bridge.ready) {
            orphaned();
            return START_NOT_STICKY;
        }
        foreground();
        onPlayingChanged(state == 2);
        // Ended from outside while playing: Android starts it again (above).
        return START_STICKY;
    }

    /** Android 12+ can refuse a foreground service started from the background: the
     *  notification is shown anyway, rather than the app crashing. */
    private void foreground() {
        Notification n = build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NOTIFICATION, n);
        } catch (RuntimeException e) {
            android.util.Log.w("enormeer", "startForeground: " + e);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION, n);
        }
    }

    void onPlayingChanged(boolean playing) {
        if (playing) {
            // Played again by hand: headphones coming back later aren't a reason to resume.
            pausedByUnplug = 0;
            wake.acquire(6 * 60 * 60 * 1000L);
            updateWifi();
            requestFocus();
            listenNoisy(true);
            foreground();
        } else {
            if (wake.isHeld()) wake.release();
            if (wifi.isHeld()) wifi.release();
            listenNoisy(false);
            // Paused: still a foreground service, so battery saver, Doze and the phone
            // maker's task killers leave the app (and the song, where it stopped) alone.
            refresh();
        }
    }

    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                resumeOnGain = false;
                Bridge.media(1, 0);
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                resumeOnGain = state == 2;
                Bridge.media(1, 0);
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (resumeOnGain) Bridge.media(0, 0);
                resumeOnGain = false;
                break;
            default:
                // Ducking: Android lowers the volume itself.
                break;
        }
    };

    private void requestFocus() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            if (focus == null) {
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setOnAudioFocusChangeListener(focusListener, ui)
                    .setWillPauseWhenDucked(false)
                    .build();
            }
            am.requestAudioFocus(focus);
        } else {
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
    }

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pausedByUnplug = SystemClock.elapsedRealtime();
                Bridge.media(1, 0);
            }
        }
    };

    /** When headphones or the car went away and paused the music (0: they didn't). */
    static long pausedByUnplug;
    static final long RESUME_WITHIN = 30 * 60 * 1000L;

    static boolean autoResume(Context c) {
        return c.getSharedPreferences("app", MODE_PRIVATE).getBoolean("auto_resume", true);
    }

    /**
     * Bluetooth headphones, a car or a headset coming back within half an hour of
     * unplugging them pauses: the music goes on (Settings › Playback can turn it off).
     */
    static void watchOutputs(Context c) {
        AudioManager am = (AudioManager) c.getSystemService(AUDIO_SERVICE);
        am.registerAudioDeviceCallback(new android.media.AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] added) {
                if (pausedByUnplug == 0 || state != 1 || !autoResume(c)) return;
                if (SystemClock.elapsedRealtime() - pausedByUnplug > RESUME_WITHIN) return;
                for (android.media.AudioDeviceInfo d : added) {
                    int t = d.getType();
                    boolean personal = d.isSink() && (t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == android.media.AudioDeviceInfo.TYPE_USB_HEADSET || (Build.VERSION.SDK_INT >= 31 && t == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET));
                    if (personal) {
                        pausedByUnplug = 0;
                        // A moment for the route to settle, or the first second plays on the speaker.
                        ui.postDelayed(() -> Bridge.media(0, 0), 1500);
                        return;
                    }
                }
            }
        }, ui);
    }

    private void listenNoisy(boolean on) {
        if (on && !noisyRegistered) {
            registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
            noisyRegistered = true;
        } else if (!on && noisyRegistered) {
            unregisterReceiver(noisy);
            noisyRegistered = false;
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Swiped out of Recents: the music plays on, the player stays in the notifications
        // (its ✕ quits). With nothing playing or paused there's nothing to keep.
        // (Only for the app running here: started again after an end from outside, this
        // service only shows the paused player, which this mustn't take away.)
        if (state == 0 && Bridge.ready) Bridge.closedByUser();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        listenNoisy(false);
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        if (focus != null && Build.VERSION.SDK_INT >= 26) ((AudioManager) getSystemService(AUDIO_SERVICE)).abandonAudioFocusRequest(focus);
        stopForeground(true);
        if (running == this) running = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
