package com.rajatnagpure.pcmplayerconverter;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Hands out files the way a phone's media index does: the address ends in a number, and the name is only told when
 * someone asks for it. The address also carries the name and the first bytes, so nothing has to be prepared.
 *
 * In Java on purpose. It runs in the test app's own process, which doesn't contain the Kotlin library.
 */
public class NumberedFilesProvider extends ContentProvider {

    /** A file called name that starts with these characters, one byte each, and goes on with zeros. */
    public static Uri uri(String name, String type, String start, int size) {
        return new Uri.Builder().scheme("content").authority("com.rajatnagpure.pcmplayerconverter.test.files")
                .appendQueryParameter("name", name).appendQueryParameter("type", type)
                .appendQueryParameter("start", start).appendQueryParameter("size", String.valueOf(size))
                .path("external/file/1000012345").build();
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        MatrixCursor cursor = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        cursor.addRow(new Object[]{uri.getQueryParameter("name"), Integer.valueOf(uri.getQueryParameter("size"))});
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = new File(getContext().getCacheDir(), "handed-out");
        try (FileOutputStream out = new FileOutputStream(file)) {
            byte[] content = new byte[Integer.parseInt(uri.getQueryParameter("size"))];
            byte[] start = uri.getQueryParameter("start").getBytes(StandardCharsets.ISO_8859_1);
            System.arraycopy(start, 0, content, 0, start.length);
            out.write(content);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return uri.getQueryParameter("type"); }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
