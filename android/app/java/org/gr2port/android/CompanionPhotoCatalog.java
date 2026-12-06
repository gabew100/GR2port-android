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
    private static final int BYTE_LIMIT = LIMIT * (96 + 1);
    private static final String INDEX = "companion-photo-receipts-v1";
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

    private static Path index(Context app) throws IOException {
        File parent = app.getNoBackupFilesDir();
        if (parent == null || !Files.isDirectory(parent.toPath(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Private receipt directory unavailable");
        return parent.toPath().resolve(INDEX);
    }

    static synchronized ArrayList<String> read(Context app) throws IOException {
        Path path = index(app);
        ArrayList<String> names = new ArrayList<>();
        BasicFileAttributes attrs;
        try {
            attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException notStarted) {
            return names;
        }
        if (!attrs.isRegularFile() || attrs.size() > BYTE_LIMIT) throw new IOException("Invalid catalog");
        // A changed directory entry cannot swap the data read from this handle. Add one byte to
        // detect an oversized file even if its size changed since the attribute check.
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buf = ByteBuffer.allocate(BYTE_LIMIT + 1);
            while (buf.hasRemaining()) {
                int n = channel.read(buf);
                if (n < 0) break;
                if (n == 0) throw new IOException("Incomplete catalog");
            }
            int length = buf.position();
            // An empty gallery has no index yet. A zero-byte existing index was truncated.
            if (length == 0 || length > BYTE_LIMIT || buf.array()[length - 1] != '\n')
                throw new IOException("Incomplete catalog");
            String lines = new String(buf.array(), 0, length - 1, StandardCharsets.US_ASCII);
            for (String name : lines.split("\n", -1)) {
                if (names.size() == LIMIT || !CompanionSavedPhotos.validReceipt(name) || names.contains(name))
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
        Path path = index(app);
        Path tmp = Files.createTempFile(path.getParent(), ".companion-receipts-", ".tmp");
        try {
            try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS)) {
                ByteBuffer data = StandardCharsets.US_ASCII.encode(String.join("\n", names) + "\n");
                while (data.hasRemaining()) out.write(data);
                out.force(true);
            }
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp); // Own transient index file only, never a photo.
        }
    }
}
