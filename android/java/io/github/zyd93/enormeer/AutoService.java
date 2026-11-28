package io.github.zyd93.enormeer;

import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.net.Uri;
import android.os.Bundle;
import android.service.media.MediaBrowserService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Android Auto (and other media browsers: car head units, Assistant, Wear): Up next,
 * Downloads and On this phone to browse, played through the app's own player, with the
 * playback session's controls. The lists come from the app as it runs (Bridge.autoLists).
 */
public class AutoService extends MediaBrowserService {
    static volatile String lists = null;
    /** The one Android Auto (or another browser) is connected to, if any. */
    static volatile AutoService running;
    static final String CACHE = "auto-lists.json";
    static final String[][] ROOTS = {{"queue", "Up next"}, {"downloads", "Downloads"}, {"phone", "On this phone"}};

    @Override
    public void onCreate() {
        super.onCreate();
        PlaybackService.ensureSession(this);
        setSessionToken(PlaybackService.session.getSessionToken());
        running = this;
        // Started by the car with the app not running: the lists it last had.
        if (lists == null) {
            try {
                lists = new String(java.nio.file.Files.readAllBytes(new java.io.File(getFilesDir(), CACHE).toPath()), "UTF-8");
            } catch (Exception e) {
                lists = "{}";
            }
        }
    }

    @Override
    public void onDestroy() {
        if (running == this) running = null;
        super.onDestroy();
    }

    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        return new BrowserRoot("root", null);
    }

    @Override
    public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        List<MediaBrowser.MediaItem> items = new ArrayList<>();
        if ("root".equals(parentId)) {
            for (String[] r : ROOTS) {
                items.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(r[0]).setTitle(r[1]).build(),
                    MediaBrowser.MediaItem.FLAG_BROWSABLE));
            }
        } else {
            try {
                JSONArray songs = new JSONObject(lists == null ? "{}" : lists).optJSONArray(parentId);
                for (int i = 0; songs != null && i < songs.length(); i++) {
                    JSONObject s = songs.getJSONObject(i);
                    MediaDescription.Builder d = new MediaDescription.Builder()
                        .setMediaId(parentId + ":" + i)
                        .setTitle(s.optString("title"))
                        .setSubtitle(s.optString("artist"));
                    String art = s.optString("art");
                    if (art.startsWith("http")) d.setIconUri(Uri.parse(art));
                    items.add(new MediaBrowser.MediaItem(d.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
                }
            } catch (Exception ignored) {
            }
        }
        result.sendResult(items);
    }

    /** New lists from the app: browsers showing them load them again. */
    static void update(String json) {
        if (json.equals(lists)) return;
        lists = json;
        android.content.Context c = PlaybackService.app != null ? PlaybackService.app : MainActivity.current;
        if (c != null) {
            new Thread(() -> {
                try {
                    java.nio.file.Files.write(new java.io.File(c.getFilesDir(), CACHE).toPath(), json.getBytes("UTF-8"));
                } catch (Exception ignored) {
                }
            }, "auto-lists").start();
        }
        AutoService s = running;
        if (s != null) {
            PlaybackService.ui.post(() -> {
                for (String[] r : ROOTS) s.notifyChildrenChanged(r[0]);
            });
        }
    }
}
