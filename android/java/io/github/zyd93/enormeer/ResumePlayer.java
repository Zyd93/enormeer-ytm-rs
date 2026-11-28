package io.github.zyd93.enormeer;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;

/**
 * The song that was playing when the app was ended from outside (ColorOS and other
 * phone makers' Recents end the whole app when its card is swiped away, music or not),
 * as a paused player in the notifications: Play, or a tap, opens the app and carries on
 * where it stopped; ✕ (or swiping it away) removes it; it goes by itself after an hour.
 *
 * Android restarts the playback service after such an end (it was running); that
 * restart, with no app to play anything, shows this instead (PlaybackService).
 */
public final class ResumePlayer extends BroadcastReceiver {
    static final int ID = 3;
    static final String CLOSE = "io.github.zyd93.enormeer.RESUME_CLOSE";
    static final String PREFS = "last_song";
    static final long FOR = 60 * 60 * 1000L;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The song now, for after an end from outside. */
    static void remember(Context c, String title, String artist, String album) {
        prefs(c).edit().putString("title", title).putString("artist", artist).putString("album", album).apply();
    }

    /** Playing or paused (something to carry on with), or not. */
    static void setResumable(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean("resumable", false) != on) p.edit().putBoolean("resumable", on).apply();
    }

    /** The cover, kept small for the notification. */
    static void rememberArt(Context c, Bitmap art) {
        new Thread(() -> {
            try (FileOutputStream out = new FileOutputStream(new File(c.getCacheDir(), "last-cover.png"))) {
                art.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (Exception ignored) {
            }
        }, "last-cover").start();
    }

    static void show(Context c) {
        Notification n = build(c);
        if (n != null) ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(ID, n);
    }

    /** The paused player, or null when there's nothing to carry on with. */
    static Notification build(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("resumable", false)) return null;
        // Only once for this end: ✕, a tap or the hour clears it.
        p.edit().putBoolean("resumable", false).apply();
        String title = p.getString("title", "");
        PendingIntent resume = PendingIntent.getActivity(c, 40,
            new Intent(Intent.ACTION_VIEW, Uri.parse("ytm-rs://app/resume"), c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent close = PendingIntent.getBroadcast(c, 41, new Intent(c, ResumePlayer.class).setAction(CLOSE),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "playback") : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title == null || title.isEmpty() ? "Enormeer" : title)
            .setContentText(p.getString("artist", ""))
            .setSubText("Paused · tap to carry on")
            .setContentIntent(resume)
            .setDeleteIntent(close)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_play, "Play", resume).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Close", close).build())
            .setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0, 1));
        if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(FOR);
        File cover = new File(c.getCacheDir(), "last-cover.png");
        if (cover.isFile()) {
            Bitmap art = BitmapFactory.decodeFile(cover.getPath());
            if (art != null) b.setLargeIcon(art);
        }
        return b.build();
    }

    static void hide(Context c) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(ID);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (CLOSE.equals(intent.getAction())) hide(c);
    }
}
