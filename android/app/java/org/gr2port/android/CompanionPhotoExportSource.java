// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.CRC32;

/** Worker-only staging for an exact receipt; this class never launches a picker or opens a URI. */
final class CompanionPhotoExportSource implements AutoCloseable {
    private static final int BUFFER_BYTES = 32 * 1024;
    private static final int MAX_CHUNKS = 16 * 1024;
    private static final int IHDR = 0x49484452, IDAT = 0x49444154, IEND = 0x49454e44;

    final String receipt;
    final long length;
    private final FileChannel snapshot;
    private boolean consumed;

    private CompanionPhotoExportSource(String receipt, long length, FileChannel snapshot) {
        this.receipt = receipt;
        this.length = length;
        this.snapshot = snapshot;
    }

    /**
     * Accept only persisted, already acknowledged port captures, not a matching filename found
     * by scanning storage. Freeze the original bytes before an interactive caller asks for any
     * destination. The caller must close the stage on any abandoned request.
     */
    static CompanionPhotoExportSource stage(Context app, String receipt) throws IOException {
        checkCanceled();
        if (app == null || !CompanionPhotoCatalog.containsRecordedCapture(app, receipt))
            throw new IOException("Not a recorded port capture");
        checkCanceled();
        try (FileChannel source = CompanionSavedPhotos.openOriginal(app, receipt)) {
            long length = CompanionSavedPhotos.inspectOriginal(source).bytes;
            File directory = app.getCacheDir();
            if (directory == null || !Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Private staging unavailable");
            Path temp = Files.createTempFile(directory.toPath(), ".companion-export-", ".png");
            boolean linked = true;
            FileChannel stage = null;
            try {
                stage = FileChannel.open(temp, StandardOpenOption.READ, StandardOpenOption.WRITE,
                        LinkOption.NOFOLLOW_LINKS);
                // Android's local filesystem permits an open file to be unlinked. Require that
                // before copying any image bytes; a process kill leaves no named export behind.
                Files.delete(temp);
                linked = false;
                source.position(0);
                ByteBuffer buffer = ByteBuffer.allocate(BUFFER_BYTES);
                long left = length;
                while (left > 0) {
                    checkCanceled();
                    readExactly(source, buffer, Math.min(left, buffer.capacity()));
                    left -= buffer.remaining();
                    while (buffer.hasRemaining()) {
                        if (stage.write(buffer) <= 0) throw new IOException("Incomplete staging write");
                    }
                }
                if (source.size() != length) throw new IOException("Original changed while reading");
                source.close();
                verifyChunks(stage, length);
                checkCanceled();
                CompanionPhotoExportSource result = new CompanionPhotoExportSource(receipt, length, stage);
                stage = null; // Ownership transfers once, only after validation.
                return result;
            } finally {
                try { if (stage != null) stage.close(); }
                finally { if (linked) Files.deleteIfExists(temp); } // Only our generated temp.
            }
        }
    }

    /** The caller supplies the explicitly approved destination stream and owns its flush/close. */
    synchronized void writeTo(OutputStream destination) throws IOException {
        if (consumed || !snapshot.isOpen() || destination == null)
            throw new IOException("Original export is no longer available");
        consumed = true;
        try {
            snapshot.position(0);
            ByteBuffer buffer = ByteBuffer.allocate(BUFFER_BYTES);
            long left = length;
            while (left > 0) {
                checkCanceled();
                readExactly(snapshot, buffer, Math.min(left, buffer.capacity()));
                destination.write(buffer.array(), 0, buffer.remaining());
                left -= buffer.remaining();
            }
        } finally { snapshot.close(); }
    }

    @Override public void close() throws IOException {
        // Not synchronized: retiring a job may abort reads while a provider's write is stalled.
        snapshot.close();
    }

    /** Validate the full staged PNG framing/CRC without decoding or recompressing the original. */
    private static void verifyChunks(FileChannel staged, long length) throws IOException {
        if (CompanionSavedPhotos.inspectOriginal(staged).bytes != length)
            throw new IOException("Incomplete PNG stage");
        staged.position(8); // inspectOriginal already validated the first eight signature bytes.
        ByteBuffer header = ByteBuffer.allocate(8);
        ByteBuffer scratch = ByteBuffer.allocate(BUFFER_BYTES);
        ByteBuffer expected = ByteBuffer.allocate(4);
        CRC32 crc = new CRC32();
        boolean hasImageData = false, idatEnded = false;
        for (int i = 0; i < MAX_CHUNKS; ++i) {
            checkCanceled();
            if (length - staged.position() < 12) break;
            readExactly(staged, header, 8);
            long size = Integer.toUnsignedLong(header.getInt());
            int type = header.getInt();
            if (size > length - staged.position() - 4 || (i == 0 && (type != IHDR || size != 13))
                    || (i != 0 && type == IHDR) || (type == IDAT && idatEnded))
                throw new IOException("Invalid PNG chunk structure");
            if (type == IDAT && size > 0) hasImageData = true;
            if (type != IDAT && hasImageData) idatEnded = true;
            crc.reset();
            crc.update(header.array(), 4, 4);
            for (long left = size; left > 0;) {
                checkCanceled();
                readExactly(staged, scratch, Math.min(left, scratch.capacity()));
                crc.update(scratch.array(), 0, scratch.remaining());
                left -= scratch.remaining();
            }
            readExactly(staged, expected, 4);
            if (crc.getValue() != Integer.toUnsignedLong(expected.getInt()))
                throw new IOException("PNG checksum mismatch");
            if (type == IEND) {
                if (size == 0 && staged.position() == length && hasImageData) return;
                throw new IOException("Invalid PNG ending");
            }
        }
        throw new IOException("Incomplete or oversized PNG chunk table");
    }

    private static void readExactly(FileChannel channel, ByteBuffer buffer, long count) throws IOException {
        buffer.clear();
        buffer.limit((int) count);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) throw new IOException("Incomplete snapshot read");
        }
        buffer.flip();
    }

    private static void checkCanceled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Export canceled");
    }
}
