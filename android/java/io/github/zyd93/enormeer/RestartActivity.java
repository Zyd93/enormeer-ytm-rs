package io.github.zyd93.enormeer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import java.io.File;

/**
 * Opens the app again once its process has ended, for a restart the user asked for. An
 * empty screen in a process of its own: Android 10 and later let only an app that's on
 * the screen open one, which an alarm set by the ended app isn't.
 */
public class RestartActivity extends Activity {
    private static final String PID = "pid";
    /** How long the app has to save and end by itself before it's ended from here. */
    private static final long PATIENCE_MS = 6000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long until;

    /** Call while the app is on the screen, just before its process ends. */
    static void start(Context c) {
        c.startActivity(new Intent(c, RestartActivity.class).putExtra(PID, Process.myPid())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        until = android.os.SystemClock.uptimeMillis() + PATIENCE_MS;
        reopen(getIntent().getIntExtra(PID, 0));
    }

    private void reopen(int pid) {
        if (pid > 0 && pid != Process.myPid() && new File("/proc/" + pid).exists()) {
            if (android.os.SystemClock.uptimeMillis() > until) Process.killProcess(pid);
            handler.postDelayed(() -> reopen(pid), 100);
            return;
        }
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Nothing else runs in this process.
        Process.killProcess(Process.myPid());
    }
}
