package io.github.zyd93.enormeer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** Headset and Bluetooth buttons when the session isn't active: play resumes the app. */
public class MediaButtonReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (key == null || key.getAction() != KeyEvent.ACTION_DOWN) return;
        if (PlaybackService.app == null) PlaybackService.app = context.getApplicationContext();
        PlaybackService.mediaKey(key.getKeyCode());
    }
}
