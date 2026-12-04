package io.github.zyd93.enormeer;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Installs a downloaded update over the app with Android's PackageInstaller, as
 * ReVanced Manager does. Android asks the listener to confirm the first time; from
 * Android 12 on, once the app installed itself, later updates go through on the app's
 * own Install button. An APK signed with another key can't replace the app: the data is
 * backed up and the listener is asked to remove the old app first (see Backup).
 */
public final class Installer extends BroadcastReceiver {
    static final String ACTION = "io.github.zyd93.enormeer.INSTALLED";

    static void install(Context c, File apk) {
        // "Install unknown apps" for Enormeer: Android's switch for it first, then Install again.
        if (Build.VERSION.SDK_INT >= 26 && !c.getPackageManager().canRequestPackageInstalls()) {
            Bridge.nativeInstallFailed("Allow Enormeer to install updates (the switch that just opened), then tap Install again.");
            try {
                c.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
            }
            return;
        }
        try {
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(c.getPackageName());
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            int id = pi.createSession(params);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
                Intent done = new Intent(c, Installer.class).setAction(ACTION);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                s.commit(PendingIntent.getBroadcast(c, id, done, flags).getIntentSender());
            }
        } catch (Exception e) {
            Bridge.nativeInstallFailed(String.valueOf(e.getMessage()));
        }
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION: {
                // Android's "Update this app?" dialog.
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                break;
            }
            case PackageInstaller.STATUS_SUCCESS:
                // The app is replaced (and this process with it).
                break;
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                // Signed with another key: back up, then the old app has to go first.
                // (INCOMPATIBLE is a lower version, a missing ABI or a newer Android: an
                // uninstall wouldn't help, so it's reported below as it is.)
                Backup.export(c);
                Bridge.nativeInstallFailed("This update has to replace the app. Your sign-in, settings and downloads are backed up in Download: uninstall Enormeer, install the update, and choose Restore when it starts.");
                c.startActivity(new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                break;
            default: {
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                String why = status == PackageInstaller.STATUS_FAILURE_ABORTED ? "Install cancelled" : "Install failed: " + msg;
                Bridge.nativeInstallFailed(why);
                // Seen whatever's on screen (the download stays ready to install).
                android.widget.Toast.makeText(c, why, android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }
}
