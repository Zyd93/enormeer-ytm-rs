package io.github.zyd93.enormeer;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Crash reports from people's phones, sent only when they choose to: the next start after
 * a crash or a freeze asks, and "Send report" opens Android's share sheet with the report
 * as a text file (WhatsApp, email, anything).
 *
 * What goes in: Java crashes (caught here as they happen), Rust panics (written by the
 * panic hook in src/android/mod.rs to crash/rust-panics.txt), and what Android itself
 * recorded about how the app last ended (Android 11+): "not responding" freezes with the
 * threads' stacks, and native crashes. Plus the app version, the phone and Android version.
 */
final class CrashReport {
    static final String DIR = "crash";
    static final String JAVA = "java-crash.txt";
    static final String RUST = "rust-panics.txt";
    static final String REPORT = "enormeer-crash-report.txt";
    /** Android's ANR traces are dumps of every thread: enough to see what was stuck. */
    static final int TRACE_MAX = 256 * 1024;

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), DIR);
        d.mkdirs();
        return d;
    }

    /** Java crashes on any thread go to crash/java-crash.txt, then on to Android as before. */
    static void install(Context context) {
        final Context c = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        if (previous instanceof Handler) return;
        Thread.setDefaultUncaughtExceptionHandler(new Handler(c, previous));
    }

    private static final class Handler implements Thread.UncaughtExceptionHandler {
        final Context c;
        final Thread.UncaughtExceptionHandler previous;

        Handler(Context c, Thread.UncaughtExceptionHandler previous) {
            this.c = c;
            this.previous = previous;
        }

        @Override
        public void uncaughtException(Thread t, Throwable e) {
            try {
                StringWriter w = new StringWriter();
                e.printStackTrace(new PrintWriter(w));
                String entry = "== Java crash, " + now() + ", thread '" + t.getName() + "'\n" + w + "\n";
                Files.write(new File(dir(c), JAVA).toPath(), entry.getBytes(StandardCharsets.UTF_8));
            } catch (Throwable ignored) {
            }
            if (previous != null) previous.uncaughtException(t, e);
        }
    }

    /** After a crash or freeze since the last time: ask whether to send a report (once). */
    static void offer(final Activity a) {
        final String body;
        try {
            body = collect(a);
        } catch (Throwable e) {
            android.util.Log.w("enormeer", "crash report: " + e);
            return;
        }
        if (body == null) return;
        // After the first frames and any first-start questions.
        PlaybackService.ui.postDelayed(() -> {
            if (a.isFinishing() || a.isDestroyed()) return;
            new AlertDialog.Builder(a)
                .setTitle("Enormeer stopped last time")
                .setMessage("Enormeer crashed or stopped responding the last time it ran. Send a report to help fix it? "
                    + "It has what went wrong, the app's version and your phone's model and Android version, nothing else, "
                    + "and goes to the developer's crash inbox (Sentry).")
                .setPositiveButton("Send report", (d, w) -> upload(a, body))
                .setNeutralButton("Share instead", (d, w) -> send(a, body))
                .setNegativeButton("No thanks", null)
                .show();
        }, 1500);
    }

    /** The report, or null when nothing went wrong since the last one. Clears what it took. */
    static String collect(Context c) throws Exception {
        StringBuilder out = new StringBuilder();
        File d = dir(c);
        for (String name : new String[] {JAVA, RUST}) {
            File f = new File(d, name);
            if (f.isFile()) {
                out.append(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).append('\n');
                f.delete();
            }
        }
        if (Build.VERSION.SDK_INT >= 30) exits(c, out);
        if (out.length() == 0) return null;
        return header(c) + "\n" + out;
    }

    /** How the app ended, as Android recorded it, since the last report. */
    private static void exits(Context c, StringBuilder out) {
        if (Build.VERSION.SDK_INT < 30) return;
        SharedPreferences prefs = c.getSharedPreferences("app", Context.MODE_PRIVATE);
        long seen = prefs.getLong("crash_seen", 0);
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 8);
        long newest = seen;
        boolean first = seen == 0;
        for (ApplicationExitInfo e : list) {
            newest = Math.max(newest, e.getTimestamp());
            // On the first run of this version, only remember where Android's record is.
            if (first || e.getTimestamp() <= seen) continue;
            int r = e.getReason();
            if (r != ApplicationExitInfo.REASON_ANR && r != ApplicationExitInfo.REASON_CRASH
                && r != ApplicationExitInfo.REASON_CRASH_NATIVE) continue;
            String what = r == ApplicationExitInfo.REASON_ANR ? "Not responding (ANR)"
                : r == ApplicationExitInfo.REASON_CRASH_NATIVE ? "Native crash" : "Java crash";
            out.append("== ").append(what).append(", ").append(format(e.getTimestamp()))
                .append(", importance ").append(e.getImportance())
                .append("\n").append(e.getDescription() == null ? "" : e.getDescription()).append('\n');
            // ANR thread dumps (Android 11+) and native tombstones (Android 12+).
            if (r == ApplicationExitInfo.REASON_ANR || (r == ApplicationExitInfo.REASON_CRASH_NATIVE && Build.VERSION.SDK_INT >= 31)) {
                try (InputStream in = e.getTraceInputStream()) {
                    if (in != null) out.append(readCapped(in, TRACE_MAX)).append('\n');
                } catch (Exception ignored) {
                }
            }
            out.append('\n');
        }
        prefs.edit().putLong("crash_seen", Math.max(newest, first ? System.currentTimeMillis() : newest)).apply();
    }

    private static String readCapped(InputStream in, int max) throws java.io.IOException {
        byte[] buf = new byte[max];
        int n = 0, r;
        while (n < max && (r = in.read(buf, n, max - n)) > 0) n += r;
        String s = new String(buf, 0, n, StandardCharsets.UTF_8);
        return n == max ? s + "\n[... cut at " + (max / 1024) + " KB]" : s;
    }

    private static String header(Context c) {
        String version = "?";
        long code = 0;
        try {
            android.content.pm.PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            version = p.versionName;
            code = Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception ignored) {
        }
        return "Enormeer crash report\n"
            + "App: " + version + " (" + code + ")\n"
            + "Phone: " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")\n"
            + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
            + "ABIs: " + String.join(", ", Build.SUPPORTED_ABIS) + "\n"
            + "Made: " + now() + "\n";
    }

    /** The report as a file through Android's share sheet. */
    // ---- Sentry: the developer's crash inbox (project enormeer-android). The DSN's key
    // only lets reports in; it can't read anything.
    static final String DSN_KEY = "032d05ce23a74a3d08062e3a6313ee6f";
    static final String ENVELOPE = "https://o4512541727326208.ingest.de.sentry.io/api/4512541736239184/envelope/";
    static final String DSN = "https://" + DSN_KEY + "@o4512541727326208.ingest.de.sentry.io/4512541736239184";

    /** "Send report": straight to Sentry; if that doesn't work, the share sheet. */
    static void upload(Activity a, String body) {
        final Context c = a.getApplicationContext();
        new Thread(() -> {
            boolean ok = postToSentry(c, body);
            PlaybackService.ui.post(() -> {
                if (ok) {
                    android.widget.Toast.makeText(c, "Report sent. Thanks!", android.widget.Toast.LENGTH_SHORT).show();
                } else if (!a.isFinishing() && !a.isDestroyed()) {
                    android.widget.Toast.makeText(c, "Couldn't send it (no internet?). Share it instead.", android.widget.Toast.LENGTH_LONG).show();
                    send(a, body);
                }
            });
        }, "crash-report").start();
    }

    /** The report as a Sentry event (what failed, the app's version, the phone) with the
     *  whole report attached. True when Sentry took it. */
    static boolean postToSentry(Context c, String body) {
        try {
            String id = java.util.UUID.randomUUID().toString().replace("-", "");
            String version = "?";
            try {
                version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            } catch (Exception ignored) {
            }
            String kind = body.contains("== Not responding (ANR)") ? "anr"
                : body.contains("== Native crash") ? "native"
                : body.contains("== Rust panic") ? "rust"
                : body.contains("== Java crash") ? "java" : "other";
            org.json.JSONObject event = new org.json.JSONObject()
                .put("event_id", id)
                .put("timestamp", System.currentTimeMillis() / 1000.0)
                .put("platform", "java")
                .put("level", "fatal")
                .put("logger", "crash-report")
                .put("release", "enormeer@" + version)
                .put("environment", "production")
                .put("message", new org.json.JSONObject().put("formatted", headline(body, kind)))
                .put("tags", new org.json.JSONObject().put("kind", kind).put("device", Build.MANUFACTURER + " " + Build.MODEL))
                .put("contexts", new org.json.JSONObject()
                    .put("device", new org.json.JSONObject().put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL)
                        .put("family", Build.DEVICE).put("arch", Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : ""))
                    .put("os", new org.json.JSONObject().put("name", "Android").put("version", Build.VERSION.RELEASE)
                        .put("build", String.valueOf(Build.VERSION.SDK_INT)))
                    .put("app", new org.json.JSONObject().put("app_version", version).put("app_identifier", c.getPackageName())))
                .put("extra", new org.json.JSONObject().put("report_start", body.length() > 8000 ? body.substring(0, 8000) : body));
            byte[] ev = event.toString().getBytes(StandardCharsets.UTF_8);
            byte[] att = body.getBytes(StandardCharsets.UTF_8);
            java.io.ByteArrayOutputStream env = new java.io.ByteArrayOutputStream();
            env.write(new org.json.JSONObject().put("event_id", id).put("dsn", DSN).toString().getBytes(StandardCharsets.UTF_8));
            env.write('\n');
            env.write(new org.json.JSONObject().put("type", "event").put("length", ev.length).toString().getBytes(StandardCharsets.UTF_8));
            env.write('\n');
            env.write(ev);
            env.write('\n');
            env.write(new org.json.JSONObject().put("type", "attachment").put("length", att.length)
                .put("filename", REPORT).put("content_type", "text/plain").toString().getBytes(StandardCharsets.UTF_8));
            env.write('\n');
            env.write(att);
            env.write('\n');
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(ENVELOPE).openConnection();
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(30_000);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/x-sentry-envelope");
            conn.setRequestProperty("X-Sentry-Auth", "Sentry sentry_version=7, sentry_client=enormeer/" + version + ", sentry_key=" + DSN_KEY);
            try (java.io.OutputStream out = conn.getOutputStream()) {
                out.write(env.toByteArray());
            }
            int code = conn.getResponseCode();
            conn.disconnect();
            android.util.Log.i("enormeer", "crash report to Sentry: HTTP " + code);
            return code / 100 == 2;
        } catch (Exception e) {
            android.util.Log.w("enormeer", "crash report to Sentry: " + e);
            return false;
        }
    }

    /** The report's first line of substance: the exception, panic or freeze it's about. */
    static String headline(String body, String kind) {
        String[] lines = body.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (!l.startsWith("== ")) continue;
            // The line after a section header: the exception or panic message.
            for (int j = i + 1; j < lines.length && j < i + 4; j++) {
                String next = lines[j].trim();
                if (!next.isEmpty() && !next.startsWith("== ")) {
                    String what = l.substring(3).split(",")[0];
                    String text = what + ": " + next;
                    return text.length() > 200 ? text.substring(0, 200) : text;
                }
            }
            return l.substring(3);
        }
        return "Enormeer " + kind + " report";
    }

    static void send(Activity a, String body) {
        try {
            File f = new File(dir(a), REPORT);
            Files.write(f.toPath(), body.getBytes(StandardCharsets.UTF_8));
            Uri uri = FilesProvider.uriFor(f);
            Intent i = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Enormeer crash report")
                .putExtra(Intent.EXTRA_TEXT, "Enormeer crash report (attached)")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(android.content.ClipData.newRawUri(REPORT, uri));
            Intent chooser = Intent.createChooser(i, "Send crash report").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // Not to Enormeer itself (it takes shared text for links).
            chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new android.content.ComponentName[] {new android.content.ComponentName(a, MainActivity.class)});
            a.startActivity(chooser);
        } catch (Exception e) {
            android.util.Log.w("enormeer", "crash report: " + e);
        }
    }

    private static String now() {
        return format(System.currentTimeMillis());
    }

    private static String format(long t) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date(t));
    }
}
