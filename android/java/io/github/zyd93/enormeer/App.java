package io.github.zyd93.enormeer;

import android.app.Application;

/**
 * The app's process, whatever started it (the screen, playback, a media button, the
 * widget, Android Auto): Java crashes are recorded from the start (CrashReport).
 */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashReport.install(this);
    }
}
