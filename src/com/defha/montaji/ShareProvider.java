package com.defha.montaji;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Shares exported videos / SRT files from app storage without
 * androidx FileProvider. Only files under cacheDir/exports and
 * filesDir/exports are reachable, by bare file name.
 */
public final class ShareProvider extends ContentProvider {
    public static Uri uriFor(android.content.Context context,
            File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority("com.defha.montaji.share")
                .appendPath(file.getName())
                .build();
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..")) {
            throw new FileNotFoundException("bad name");
        }
        File[] roots = {
                new File(getContext().getCacheDir(), "exports"),
                new File(getContext().getFilesDir(), "exports")
        };
        for (File root : roots) {
            File f = new File(root, name);
            if (f.isFile()) return f;
        }
        throw new FileNotFoundException(name);
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        return ParcelFileDescriptor.open(resolve(uri),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection,
            String selection, String[] selectionArgs,
            String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File f = resolve(uri);
            cursor.addRow(new Object[]{f.getName(), f.length()});
        } catch (FileNotFoundException ignored) {
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name != null && name.endsWith(".srt")) {
            return "application/x-subrip";
        }
        if (name != null && name.endsWith(".mp3")) return "audio/mpeg";
        return "video/mp4";
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        return null;
    }
    @Override public int delete(Uri uri, String s, String[] a) {
        return 0;
    }
    @Override public int update(Uri uri, ContentValues v, String s,
            String[] a) {
        return 0;
    }
}
