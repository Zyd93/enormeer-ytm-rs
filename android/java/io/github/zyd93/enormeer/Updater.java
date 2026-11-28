package io.github.zyd93.enormeer;

import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

/**
 * New versions from the GitHub releases: checked at start and twice a day in the
 * background (Android's job scheduler, so with the app closed too). A newer one gets a
 * notification with Download and Not now; Not now skips that version for good, and the
 * next one asks again. Download fetches the APK into Download and installs it over the
 * app. An APK signed with another key can't replace the app: then the app's data is
 * backed up first (Backup), and the new one restores it after the old one is removed.
 */
public class Updater extends JobService {
    static final String API = "https://api.github.com/repos/Zyd93/enormeer-ytm-rs/releases/latest";
    static final String CHANNEL = "updates";
    static final int NOTIFICATION = 2, JOB = 77;
    static final String DOWNLOAD = "io.github.zyd93.enormeer.UPDATE_DOWNLOAD", SKIP = "io.github.zyd93.enormeer.UPDATE_SKIP";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("updates", MODE_PRIVATE);
    }

    /** Drops the background check that versions before 1.1.2 scheduled, and its notification. */
    static void unschedule(Context c) {
        ((JobScheduler) c.getSystemService(JOB_SCHEDULER_SERVICE)).cancel(JOB);
        ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).cancel(NOTIFICATION);
    }

    /** Twice a day, on any network (no longer used: updates show in the app). */
    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(JOB_SCHEDULER_SERVICE);
        if (js.getPendingJob(JOB) != null) return;
        try {
            js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, Updater.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(12 * 60 * 60 * 1000L)
            .setPersisted(true)
            .build());
        } catch (RuntimeException e) {
            // The check at each start still runs.
            android.util.Log.w("enormeer", "update job: " + e);
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        // A job left from an older version: no notification, just stop it running again.
        unschedule(getApplicationContext());
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    static String installedVersion(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "0";
        }
    }

    /** -1, 0, 1 as a is older, the same, newer than b ("1.2.10" > "1.2.9"). */
    static int compare(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("\\D", "")); } catch (NumberFormatException e) { return 0; }
    }

    /** Looks at the latest release; posts the notification if it's new and not skipped. Off the main thread. */
    static void check(Context c) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(API).openConnection();
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(20_000);
            String body;
            try (InputStream in = conn.getInputStream()) {
                body = new String(in.readAllBytes(), "UTF-8");
            }
            JSONObject rel = new JSONObject(body);
            String version = rel.optString("tag_name").replaceFirst("^android-", "").replaceFirst("^v", "");
            String apk = null;
            JSONArray assets = rel.optJSONArray("assets");
            for (int i = 0; assets != null && i < assets.length(); i++) {
                String url = assets.getJSONObject(i).optString("browser_download_url");
                if (url.endsWith(".apk")) apk = url;
            }
            if (apk == null || version.isEmpty()) return;
            if (compare(version, installedVersion(c)) <= 0) return;
            if (version.equals(prefs(c).getString("skipped", ""))) return;
            prefs(c).edit().putString("version", version).putString("apk", apk).apply();
            notifyNew(c, version);
        } catch (Exception e) {
            android.util.Log.i("enormeer", "update check: " + e);
        }
    }

    static PendingIntent action(Context c, String what) {
        Intent i = new Intent(c, Actions.class).setAction(what);
        return PendingIntent.getBroadcast(c, what.hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The app's own Updates page (Settings › About): Download, a progress bar, then Install. */
    static PendingIntent openUpdates(Context c) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("ytm-rs://app/updates"), c, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 9, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void notifyNew(Context c, String version) {
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Enormeer " + version + " is out")
            .setContentText("Update in the app, or stay on " + installedVersion(c) + ".")
            .setAutoCancel(true)
            .setContentIntent(openUpdates(c))
            .addAction(new Notification.Action.Builder(android.R.drawable.stat_sys_download, "Update", openUpdates(c)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Not now", action(c, SKIP)).build());
        nm.notify(NOTIFICATION, b.build());
    }

    /** The notification's buttons, and the download finishing. */
    public static class Actions extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent intent) {
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            String action = intent.getAction();
            if (SKIP.equals(action)) {
                prefs(c).edit().putString("skipped", prefs(c).getString("version", "")).apply();
                nm.cancel(NOTIFICATION);
            } else if (DOWNLOAD.equals(action)) {
                nm.cancel(NOTIFICATION);
                String version = prefs(c).getString("version", ""), apk = prefs(c).getString("apk", null);
                if (apk == null) return;
                DownloadManager dm = (DownloadManager) c.getSystemService(DOWNLOAD_SERVICE);
                long id = dm.enqueue(new DownloadManager.Request(Uri.parse(apk))
                    .setTitle("Enormeer " + version)
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "enormeer-ytm-rs-" + version + ".apk"));
                prefs(c).edit().putLong("download", id).apply();
            } else if (DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(action)) {
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != prefs(c).getLong("download", -2)) return;
                install(c, id);
            }
        }
    }

    /** The downloaded APK: installed over the app, or, signed with another key, after a backup and removing the old one. */
    static void install(Context c, long id) {
        DownloadManager dm = (DownloadManager) c.getSystemService(DOWNLOAD_SERVICE);
        Uri uri = dm.getUriForDownloadedFile(id);
        if (uri == null) return;
        boolean sameKey = true;
        try (android.database.Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (cur != null && cur.moveToFirst()) {
                String local = cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI));
                if (local != null && local.startsWith("file://")) sameKey = sameSigner(c, Uri.parse(local).getPath());
            }
        } catch (Exception ignored) {
        }
        if (!sameKey) {
            Backup.export(c);
            Intent remove = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            nm.notify(NOTIFICATION, b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("This update replaces the app")
                .setStyle(new Notification.BigTextStyle().bigText("Your sign-in, settings and downloads are backed up in Download. Uninstall this version, open the new APK in Download, then choose Restore when it starts."))
                .setContentIntent(PendingIntent.getActivity(c, 3, remove, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build());
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    @SuppressWarnings("deprecation")
    static boolean sameSigner(Context c, String apkPath) {
        PackageManager pm = c.getPackageManager();
        int flag = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        try {
            PackageInfo mine = pm.getPackageInfo(c.getPackageName(), flag);
            PackageInfo theirs = pm.getPackageArchiveInfo(apkPath, flag);
            if (theirs == null) return true;
            Signature[] a = Build.VERSION.SDK_INT >= 28 ? mine.signingInfo.getApkContentsSigners() : mine.signatures;
            Signature[] b = Build.VERSION.SDK_INT >= 28 && theirs.signingInfo != null ? theirs.signingInfo.getApkContentsSigners() : theirs.signatures;
            return b == null || Arrays.equals(a, b);
        } catch (Exception e) {
            return true;
        }
    }
}
