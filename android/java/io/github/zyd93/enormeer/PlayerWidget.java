package io.github.zyd93.enormeer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * The home-screen widget: the song playing (from PlaybackService), with previous,
 * play/pause and next, which go to the same place as the notification's. A tap
 * elsewhere opens the app. Updated whenever the playback service's notification is.
 */
public class PlayerWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager wm, int[] ids) {
        update(c);
    }

    static void update(Context c) {
        AppWidgetManager wm = AppWidgetManager.getInstance(c);
        int[] ids = wm.getAppWidgetIds(new ComponentName(c, PlayerWidget.class));
        if (ids.length == 0) return;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        String title = PlaybackService.title;
        v.setTextViewText(R.id.widget_title, title == null || title.isEmpty() ? "Enormeer" : title);
        v.setTextViewText(R.id.widget_artist, PlaybackService.artist == null ? "" : PlaybackService.artist);
        if (PlaybackService.art != null) v.setImageViewBitmap(R.id.widget_art, PlaybackService.art);
        else v.setImageViewResource(R.id.widget_art, R.mipmap.ic_launcher);
        v.setImageViewResource(R.id.widget_play, PlaybackService.state == 2 ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent opens = PendingIntent.getActivity(c, 20, open, PendingIntent.FLAG_IMMUTABLE);
        // With the app running, the buttons control it; otherwise (after a restart, or
        // Android closed it) any of them opens it.
        boolean running = Bridge.ready;
        v.setOnClickPendingIntent(R.id.widget_prev, running ? button(c, 0) : opens);
        v.setOnClickPendingIntent(R.id.widget_play, running ? button(c, 1) : opens);
        v.setOnClickPendingIntent(R.id.widget_next, running ? button(c, 2) : opens);
        v.setOnClickPendingIntent(R.id.widget_root, opens);
        wm.updateAppWidget(ids, v);
    }

    static final String BUTTON = "io.github.zyd93.enormeer.WIDGET_BUTTON";

    /** Previous, play/pause or next: to this receiver (in the manifest, so it's there even
     *  when the app process was ended). */
    static PendingIntent button(Context c, int what) {
        Intent i = new Intent(c, PlayerWidget.class).setAction(BUTTON).putExtra("what", what);
        return PendingIntent.getBroadcast(c, 30 + what, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (!BUTTON.equals(intent.getAction())) {
            super.onReceive(c, intent);
            return;
        }
        if (PlaybackService.app == null) PlaybackService.app = c.getApplicationContext();
        if (!Bridge.ready) {
            // The app isn't running: open it, and make the buttons do that from now on.
            Bridge.openApp();
            update(c);
            return;
        }
        switch (intent.getIntExtra("what", -1)) {
            case 0: Bridge.media(4, 0); break;
            case 1: Bridge.media(2, 0); break;
            case 2: Bridge.media(3, 0); break;
            default: break;
        }
    }
}
