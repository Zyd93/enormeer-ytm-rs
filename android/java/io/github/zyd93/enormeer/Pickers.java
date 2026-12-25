package io.github.zyd93.enormeer;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The system's document and folder pickers, standing in for the desktop's file
 * dialogs. A picked document is copied into the cache under its own name (Rust reads
 * paths, and Android hands out content:// links); a picked folder on the phone's
 * storage is given as its path there.
 */
final class Pickers {
    private static final int FILES = 4101, FOLDER = 4102;
    private static int pendingId;

    /** A new request answers one still waiting (only one picker shows at a time). */
    private static void begin(int id) {
        if (pendingId != 0 && pendingId != id) Bridge.cancelled(pendingId);
        pendingId = id;
    }

    static void pickFiles(Activity a, int id, String exts, boolean many) {
        begin(id);
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        List<String> types = new ArrayList<>();
        boolean unknown = false; // an ending Android has no type for (.lrc): any file, then
        for (String e : exts.split(",")) {
            if (e.isEmpty()) continue;
            String t = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
            if (t == null) unknown = true;
            else if (!types.contains(t)) types.add(t);
        }
        if (unknown) types.clear();
        i.setType(types.size() == 1 ? types.get(0) : "*/*");
        if (types.size() > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many);
        try {
            a.startActivityForResult(i, FILES);
        } catch (Exception e) {
            Bridge.failed(id, e.toString());
        }
    }

    static void pickFolder(Activity a, int id) {
        begin(id);
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        try {
            a.startActivityForResult(i, FOLDER);
        } catch (Exception e) {
            Bridge.failed(id, e.toString());
        }
    }

    static void onResult(Activity a, int request, int result, Intent data) {
        if (request != FILES && request != FOLDER) return;
        final int id = pendingId;
        if (result != Activity.RESULT_OK || data == null) {
            Bridge.cancelled(id);
            return;
        }
        if (request == FOLDER) {
            Uri tree = data.getData();
            String doc = DocumentsContract.getTreeDocumentId(tree);
            // "primary:Music/Downloads" is the phone's own storage; an SD card is "1234-ABCD:...".
            int colon = doc.indexOf(':');
            String volume = colon < 0 ? doc : doc.substring(0, colon);
            String rel = colon < 0 ? "" : doc.substring(colon + 1);
            String root = "primary".equals(volume) ? Environment.getExternalStorageDirectory().getAbsolutePath() : "/storage/" + volume;
            Bridge.ok(id, rel.isEmpty() ? root : root + "/" + rel);
            return;
        }
        final List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int k = 0; k < data.getClipData().getItemCount(); k++) uris.add(data.getClipData().getItemAt(k).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        final ContentResolver cr = a.getContentResolver();
        final File dir = new File(a.getCacheDir(), "picked/" + System.currentTimeMillis());
        new Thread(() -> {
            StringBuilder paths = new StringBuilder();
            dir.mkdirs();
            for (Uri u : uris) {
                String name = nameOf(cr, u);
                File out = new File(dir, name);
                try (InputStream in = cr.openInputStream(u); OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    if (paths.length() > 0) paths.append('\n');
                    paths.append(out.getAbsolutePath());
                } catch (Exception e) {
                    // Skipped; the rest still go.
                }
            }
            Bridge.ok(id, paths.toString());
        }, "picked-files").start();
    }

    static String nameOf(ContentResolver cr, Uri u) {
        try (Cursor c = cr.query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n.replace('/', '_');
            }
        } catch (Exception ignored) {
        }
        return "file-" + Math.abs(u.hashCode());
    }
}
