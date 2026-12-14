package edu.gdut.schedule;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal, zero-dependency ContentProvider that exposes ONLY the verified
 * in-app update APK inside {@code <cacheDir>/updates/gdut-schedule-update.apk}
 * to the Android package installer via temporary URI grant permissions.
 */
public final class UpdateApkProvider extends ContentProvider {
    static final String AUTHORITY = "edu.gdut.schedule.updateprovider";
    static final String APK_PATH_SEGMENT = "gdut-schedule-update.apk";
    private static final String MIME_APK = "application/vnd.android.package-archive";

    static Uri apkUri(Context context) {
        return new Uri.Builder()
            .scheme("content")
            .authority(context.getPackageName() + ".updateprovider")
            .appendPath(APK_PATH_SEGMENT)
            .build();
    }

    static File apkFile(Context context) {
        File dir = new File(context.getCacheDir(), "updates");
        return new File(dir, APK_PATH_SEGMENT);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        if (isValidApkUri(uri)) return MIME_APK;
        return null;
    }

    @Override
    public Cursor query(
        Uri uri,
        String[] projection,
        String selection,
        String[] selectionArgs,
        String sortOrder
    ) {
        Context ctx = getContext();
        if (ctx == null || !isValidApkUri(uri)) return null;
        File file = apkFile(ctx);
        if (!file.isFile()) return null;
        String[] cols =
            projection != null && projection.length > 0
                ? projection
                : new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE };
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = APK_PATH_SEGMENT;
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = file.length();
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || !isValidApkUri(uri)) {
            throw new FileNotFoundException("Invalid update APK URI");
        }
        if (mode != null && !mode.equals("r")) {
            throw new SecurityException("Read-only provider");
        }
        File file = apkFile(ctx);
        if (!file.isFile()) {
            throw new FileNotFoundException("Update APK not found");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    private boolean isValidApkUri(Uri uri) {
        if (uri == null) return false;
        Context ctx = getContext();
        String expectedAuth = ctx != null ? (ctx.getPackageName() + ".updateprovider") : AUTHORITY;
        return expectedAuth.equals(uri.getAuthority())
            && ("/" + APK_PATH_SEGMENT).equals(uri.getPath());
    }
}
