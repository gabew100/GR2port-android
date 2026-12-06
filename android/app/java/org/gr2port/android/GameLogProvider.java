// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public final class GameLogProvider extends ContentProvider {
    private static final String AUTHORITY = "org.gr2port.android.game-logs";
    static final String MIME_TYPE = "application/zip";
    private static final Pattern SNAPSHOT_NAME = Pattern.compile("gr2port-diagnostics-[0-9]+\\.zip");

    static Uri snapshot(Context context) throws IOException {
        File directory = directory(context);
        File[] files = directory.listFiles();
        if (files != null) {
            long expired = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1);
            for (File file : files) {
                if (file.lastModified() < expired) file.delete();
            }
        }
        String build = "unknown";
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(),
                    PackageManager.PackageInfoFlags.of(0));
            build = info.versionName + " (" + info.getLongVersionCode() + ")";
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        File copy = GameLogs.publicBundle(context.getFilesDir().toPath(), directory.toPath(),
                Build.MODEL, Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
                build).toFile();
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(copy.getName()).build();
    }

    private static File directory(Context context) {
        return new File(context.getCacheDir(), "shared-public-game-logs");
    }

    private File resolve(Uri uri) {
        String name = uri.getLastPathSegment();
        if (uri.getPathSegments().size() != 1 || name == null || !SNAPSHOT_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid game log URI");
        }
        return new File(directory(getContext()), name);
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return MIME_TYPE; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        File file = resolve(uri);
        String[] columns = projection == null
                ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        if (file.isFile()) {
            Object[] row = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                switch (columns[i]) {
                case OpenableColumns.DISPLAY_NAME:
                    row[i] = "gr2port-diagnostics.zip";
                    break;
                case OpenableColumns.SIZE:
                    row[i] = file.length();
                    break;
                }
            }
            cursor.addRow(row);
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Game logs are read-only");
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
    @Override public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
