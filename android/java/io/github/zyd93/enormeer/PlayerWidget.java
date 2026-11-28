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
        v.setTextViewText(R.id.widget_title, title == null || title.isEmpty() ? "Enormeer ytm-rs" : title);
        v.setTextViewText(R.id.widget_artist, PlaybackService.artist == null ? "" : PlaybackService.artist);
        if (PlaybackService.art != null) v.setImageViewBitmap(R.id.widget_art, PlaybackService.art);
        else v.setImageViewResource(R.id.widget_art, R.mipmap.ic_launcher);
        v.setImageViewResource(R.id.widget_play, PlaybackService.state == 2 ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        v.setOnClickPendingIntent(R.id.widget_prev, button(c, 0));
        v.setOnClickPendingIntent(R.id.widget_play, button(c, 1));
        v.setOnClickPendingIntent(R.id.widget_next, button(c, 2));
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(c, 20, open, PendingIntent.FLAG_IMMUTABLE));
        wm.updateAppWidget(ids, v);
    }

    /** The notification's own buttons (PlaybackService's ACTION receiver). */
    static PendingIntent button(Context c, int what) {
        Intent i = new Intent("io.github.zyd93.enormeer.ACTION").setPackage(c.getPackageName()).putExtra("what", what);
        return PendingIntent.getBroadcast(c, 30 + what, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
