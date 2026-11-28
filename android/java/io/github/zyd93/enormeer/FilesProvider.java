package io.github.zyd93.enormeer;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Hands a downloaded song to another app (open with, share) as a content:// link,
 * read-only, and a theme file to a text editor, writable: Android doesn't let apps pass
 * file paths to each other.
 */
public class FilesProvider extends ContentProvider {
    static final String AUTHORITY = "io.github.zyd93.enormeer.files";

    static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).path(f.getAbsolutePath()).build();
    }

    private static File fileOf(Uri uri) {
        return new File(uri.getPath());
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f = fileOf(uri);
        MatrixCursor c = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[] {f.getName(), f.length()});
        return c;
    }

    @Override
    public String getType(Uri uri) {
        String name = fileOf(uri).getName();
        int dot = name.lastIndexOf('.');
        String t = dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase());
        return t == null ? "application/octet-stream" : t;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        // Writing only for the app's own files (a theme being edited), never shared storage.
        File f = fileOf(uri);
        boolean own;
        try {
            own = f.getCanonicalPath().startsWith(getContext().getFilesDir().getCanonicalPath() + File.separator);
        } catch (java.io.IOException e) {
            own = false;
        }
        if (own && mode.contains("w")) return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
