package io.github.zyd93.enormeer;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The app's own data (sign-ins, settings, the downloads list, lyrics choices) as one
 * zip in Download, for an update that has to replace the app: the new one offers to
 * restore it on its first start. Downloaded songs are in Music already and stay.
 */
final class Backup {
    static final String NAME = "enormeer-ytm-rs-backup.zip";
    static final int PICK = 4103;
    /** Caches, which come back by themselves. */
    static final String[] SKIP = {"thumbs", "ejs", "node", "updates", "webview"};

    static void export(Context c) {
        try (OutputStream os = open(c); ZipOutputStream zip = new ZipOutputStream(os)) {
            add(zip, c.getFilesDir(), "");
        } catch (Exception e) {
            android.util.Log.w("enormeer", "backup: " + e);
        }
    }

    private static OutputStream open(Context c) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, NAME);
            v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
            Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            return c.getContentResolver().openOutputStream(uri);
        }
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dir.mkdirs();
        return new FileOutputStream(new File(dir, NAME));
    }

    private static void add(ZipOutputStream zip, File dir, String prefix) throws Exception {
        File[] files = dir.listFiles();
        if (files == null) return;
        byte[] buf = new byte[1 << 16];
        for (File f : files) {
            if (prefix.isEmpty() && java.util.Arrays.asList(SKIP).contains(f.getName())) continue;
            String name = prefix + f.getName();
            if (f.isDirectory()) {
                add(zip, f, name + "/");
                continue;
            }
            zip.putNextEntry(new ZipEntry(name));
            try (InputStream in = new FileInputStream(f)) {
                int n;
                while ((n = in.read(buf)) > 0) zip.write(buf, 0, n);
            }
            zip.closeEntry();
        }
    }

    /** First start of a fresh install: offer to restore a backup, once. */
    static void offer(Activity a) {
        android.content.SharedPreferences p = a.getSharedPreferences("app", Context.MODE_PRIVATE);
        if (p.getBoolean("offered_restore", false) || new File(a.getFilesDir(), "app.ron").exists()) return;
        p.edit().putBoolean("offered_restore", true).apply();
        new AlertDialog.Builder(a)
            .setTitle("Restore your data?")
            .setMessage("Updating from an older Enormeer that had to be removed? Pick " + NAME + " in Download to bring back your sign-in, settings and downloads.")
            .setPositiveButton("Restore", (d, w) -> a.startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"), PICK))
            .setNegativeButton("Start fresh", null)
            .show();
    }

    /** The picked backup into the app's files, then the app starts again on it. */
    static void restore(Activity a, Uri uri) {
        File root = a.getFilesDir();
        try (InputStream in = a.getContentResolver().openInputStream(uri); ZipInputStream zip = new ZipInputStream(in)) {
            byte[] buf = new byte[1 << 16];
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                File out = new File(root, e.getName());
                // Nothing outside the app's own folder.
                if (!out.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) continue;
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = zip.read(buf)) > 0) os.write(buf, 0, n);
                }
            }
        } catch (Exception ex) {
            android.util.Log.w("enormeer", "restore: " + ex);
            return;
        }
        Intent again = new Intent(a, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        AlarmManager am = (AlarmManager) a.getSystemService(Context.ALARM_SERVICE);
        am.set(AlarmManager.RTC, System.currentTimeMillis() + 800, PendingIntent.getActivity(a, 5, again, PendingIntent.FLAG_IMMUTABLE));
        // Android 10+ may not let it open itself from the background: say so.
        android.widget.Toast.makeText(a.getApplicationContext(), "Restored. If Enormeer doesn't reopen by itself, open it again.", android.widget.Toast.LENGTH_LONG).show();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
            () -> android.os.Process.killProcess(android.os.Process.myPid()), 1500);
    }
}
