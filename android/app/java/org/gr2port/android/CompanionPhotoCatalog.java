// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** A bounded index of observed, successful native capture receipts. Never scans photo storage. */
final class CompanionPhotoCatalog {
    private CompanionPhotoCatalog() {}
    static final int LIMIT = 64, PAGE = 8;
    static final int FAVORITE_LIMIT = 32;
    private static final String INDEX = "companion-photo-receipts-v1";
    private static final String FAVORITES = "companion-photo-favorites-v1";
    private static final String FAVORITES_HEADER = "v1\n";
    // Keep writes alive across transient Presentation destruction. Record then load in FIFO order.
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(0, 1, 10,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(LIMIT + 2), r -> {
                Thread t = new Thread(r, "Companion photo receipts");
                t.setDaemon(true);
                return t;
            });

    static Future<?> enqueue(Runnable task) {
        try { return IO.submit(task); }
        catch (RejectedExecutionException busy) { return null; }
    }

    static void cancelRead(Future<?> work) {
        if (work == null) return;
        work.cancel(false);
        // A user can open/close the gallery rapidly on a stalled device. Remove canceled reads
        // immediately rather than letting stale callbacks fill the shared queue ahead of receipts.
        if (work instanceof Runnable) IO.remove((Runnable)work);
    }

    private static Path index(Context app, String index) throws IOException {
        File parent = app.getNoBackupFilesDir();
        if (parent == null || !Files.isDirectory(parent.toPath(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Private receipt directory unavailable");
        return parent.toPath().resolve(index);
    }

    static synchronized ArrayList<String> read(Context app) throws IOException {
        return readNames(index(app, INDEX), LIMIT, "");
    }

    static synchronized ArrayList<String> readFavorites(Context app) throws IOException {
        return readNames(index(app, FAVORITES), FAVORITE_LIMIT, FAVORITES_HEADER);
    }

    static final class FavoriteState {
        final boolean recorded, starred;
        FavoriteState(boolean recorded, boolean starred) {
            this.recorded = recorded;
            this.starred = starred;
        }
    }

    static synchronized FavoriteState favoriteState(Context app, String name) throws IOException {
        if (!CompanionSavedPhotos.validReceipt(name)) return new FavoriteState(false, false);
        boolean starred = readFavorites(app).contains(name);
        return new FavoriteState(starred || read(app).contains(name), starred);
    }

    static synchronized boolean containsRecordedCapture(Context app, String name) throws IOException {
        if (!CompanionSavedPhotos.validReceipt(name)) return false;
        IOException recentError = null;
        try { if (read(app).contains(name)) return true; }
        catch (IOException unavailable) { recentError = unavailable; }
        if (readFavorites(app).contains(name)) return true;
        if (recentError != null) throw recentError;
        return false;
    }

    enum FavoriteResult {
        SAVED, REMOVED_AGED, FULL, NOT_RECORDED;
        boolean saved() { return this == SAVED || this == REMOVED_AGED; }
    }

    /**
     * Intent is an explicit target value, not a toggle that could race with an older UI.
     * Favorites keep their own bounded receipt names even after the recent catalog rolls over.
     */
    static synchronized FavoriteResult setFavorite(Context app, String name, boolean favorite) throws IOException {
        if (!CompanionSavedPhotos.validReceipt(name)) return FavoriteResult.NOT_RECORDED;
        ArrayList<String> favorites = readFavorites(app);
        boolean wasFavorite = favorites.contains(name);
        boolean recent = false;
        if (!wasFavorite || !favorite) {
            try { recent = read(app).contains(name); }
            catch (IOException | SecurityException unavailable) {
                // A pinned entry is still removable even if the ordinary catalog is unusable.
                if (!wasFavorite) throw unavailable;
            }
        }
        if (!wasFavorite && !recent) return FavoriteResult.NOT_RECORDED;
        if (wasFavorite == favorite) return FavoriteResult.SAVED;
        if (favorite) {
            if (favorites.size() >= FAVORITE_LIMIT) return FavoriteResult.FULL;
            favorites.add(0, name);
        } else {
            favorites.remove(name);
        }
        writeNames(index(app, FAVORITES), favorites, FAVORITES_HEADER);
        return !favorite && !recent ? FavoriteResult.REMOVED_AGED : FavoriteResult.SAVED;
    }

    private static ArrayList<String> readNames(Path path, int limit, String header) throws IOException {
        ArrayList<String> names = new ArrayList<>();
        int maxBytes = limit * (96 + 1) + header.length();
        BasicFileAttributes attrs;
        try {
            attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException notStarted) {
            return names;
        }
        if (!attrs.isRegularFile() || attrs.size() > maxBytes) throw new IOException("Invalid catalog");
        // A changed directory entry cannot swap the data read from this handle. Add one byte to
        // detect an oversized file even if its size changed since the attribute check.
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buf = ByteBuffer.allocate(maxBytes + 1);
            while (buf.hasRemaining()) {
                int n = channel.read(buf);
                if (n < 0) break;
                if (n == 0) throw new IOException("Incomplete catalog");
            }
            int length = buf.position();
            // An empty gallery has no index yet. A zero-byte existing index was truncated.
            if (length == 0 || length > maxBytes || buf.array()[length - 1] != '\n')
                throw new IOException("Incomplete catalog");
            String lines = new String(buf.array(), 0, length, StandardCharsets.US_ASCII);
            if (!lines.startsWith(header)) throw new IOException("Unknown catalog version");
            if (lines.length() == header.length()) return names;
            for (String name : lines.substring(header.length(), length - 1).split("\n", -1)) {
                if (names.size() == limit || !CompanionSavedPhotos.validReceipt(name) || names.contains(name))
                    throw new IOException("Invalid catalog entry");
                names.add(name);
            }
            return names;
        }
    }

    static synchronized void record(Context app, String name) throws IOException {
        if (!CompanionSavedPhotos.validReceipt(name)) throw new IOException("Not a capture receipt");
        ArrayList<String> names = read(app);
        if (names.contains(name)) return; // Polling the last receipt twice must not reshuffle it.
        names.add(0, name);
        if (names.size() > LIMIT) names.remove(names.size() - 1); // Never deletes a PNG.
        writeNames(index(app, INDEX), names, "");
    }

    private static void writeNames(Path path, ArrayList<String> names, String header) throws IOException {
        Path tmp = Files.createTempFile(path.getParent(), ".companion-receipts-", ".tmp");
        try {
            try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS)) {
                ByteBuffer data = StandardCharsets.US_ASCII.encode(header +
                        (names.isEmpty() ? "" : String.join("\n", names) + "\n"));
                while (data.hasRemaining()) {
                    if (out.write(data) <= 0) throw new IOException("Incomplete catalog write");
                }
                out.force(true);
            }
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp); // Own transient index file only, never a photo.
        }
    }
}
