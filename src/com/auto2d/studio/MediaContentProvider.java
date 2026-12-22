package com.auto2d.studio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

public class MediaContentProvider extends ContentProvider {

    public static final String AUTHORITY = "com.example.jarvis.files";

    public static Uri uriForVaultFile(String filename) {
        return Uri.parse("content://" + AUTHORITY + "/vault/" + Uri.encode(filename));
    }

    public static Uri uriForUpdateApk(String filename) {
        return Uri.parse("content://" + AUTHORITY + "/updates/" + Uri.encode(filename));
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolveFile(Uri uri) throws FileNotFoundException {
        if (getContext() == null || uri == null) throw new FileNotFoundException("Invalid context/uri");
        List<String> segs = uri.getPathSegments();
        String seg = uri.getLastPathSegment();
        if (seg == null || seg.contains("..") || seg.contains("/")) {
            throw new FileNotFoundException("Invalid filename");
        }
        File dir = (segs.size() >= 2 && "updates".equals(segs.get(0)))
            ? new File(getContext().getFilesDir(), "updates")
            : VideoRenderer2D.getVaultDir(getContext());
        File f = new File(dir, seg);
        if (!f.exists()) throw new FileNotFoundException("File not found: " + seg);
        return f;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolveFile(uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name != null && name.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (name != null && name.endsWith(".png")) return "image/png";
        return "video/mp4";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        try {
            File f = resolveFile(uri);
            String[] cols = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            MatrixCursor mc = new MatrixCursor(cols);
            mc.addRow(new Object[]{f.getName(), f.length()});
            return mc;
        } catch (Exception e) {
            return null;
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
