// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.regex.Pattern;

/** Worker-thread decoder for a confirmed native screenshot receipt, not a storage browser. */
final class CompanionSavedPhotos {
    private CompanionSavedPhotos() {}

    // NextPath() in screenshot.cpp uses the serial, local timestamp and a minimum six-digit counter.
    private static final Pattern RECEIPT = Pattern.compile(
            "[A-Za-z0-9]{1,32}_[0-9]{8}_[0-9]{6}_[0-9]{3}_game_[0-9]{6,20}\\.png");
    private static final byte[] PNG_START = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private static final byte[] PNG_END = {0, 0, 0, 0, 73, 69, 78, 68,
            (byte) 174, 66, 96, (byte) 130};
    private static final long MAX_INPUT_BYTES = 64L * 1024 * 1024;
    private static final long MAX_SOURCE_PIXELS = 64L * 1024 * 1024;
    private static final int MAX_SOURCE_EDGE = 16384;
    // At most 16 MiB of ARGB pixels for the decoded source, independent of panel size.
    private static final long MAX_DECODE_PIXELS = 4L * 1024 * 1024;
    static final int THUMBNAIL_EDGE = 160;
    static final int MAX_REVIEW_EDGE = 2048;

    static boolean validReceipt(String name) {
        return name != null && name.length() <= 96 && RECEIPT.matcher(name).matches();
    }

    /** No full-size decode for filmstrip entries, even on a 4K source. */
    static Bitmap thumbnail(Context context, String receipt) {
        return decode(context, receipt, THUMBNAIL_EDGE, THUMBNAIL_EDGE);
    }

    /** The requested dimensions are the review surface's measured size in physical pixels. */
    static Bitmap review(Context context, String receipt, int width, int height) {
        return decode(context, receipt, Math.min(width, MAX_REVIEW_EDGE),
                Math.min(height, MAX_REVIEW_EDGE));
    }

    private static Bitmap decode(Context context, String receipt, int width, int height) {
        if (context == null || !validReceipt(receipt) || width <= 0 || height <= 0) return null;
        try (FileChannel channel = openOriginal(context, receipt)) {
            // Bounds checks and decode see the same handle even if the filename is replaced.
            OriginalBounds bounds = inspectOriginal(channel);
            int sourceWidth = bounds.width, sourceHeight = bounds.height;
            channel.position(0);
            try (InputStream in = Channels.newInputStream(channel)) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(in, null, options);
                if (!"image/png".equals(options.outMimeType) || options.outWidth != sourceWidth
                        || options.outHeight != sourceHeight) return null;
                // Decode just above the visible size, then fit precisely. Sampling directly
                // below the target would unnecessarily soften a 720p photo on a 540p panel.
                double scale = Math.min(1.0, Math.min((double) width / sourceWidth,
                        (double) height / sourceHeight));
                int outWidth = Math.max(1, (int) Math.round(sourceWidth * scale));
                int outHeight = Math.max(1, (int) Math.round(sourceHeight * scale));
                int sample = 1;
                while (sourceWidth / (2 * sample) >= outWidth
                        && sourceHeight / (2 * sample) >= outHeight) sample *= 2;
                // Bound decoder output even when fitting very large or very thin inputs.
                long pixelBudget = Math.min(MAX_DECODE_PIXELS, 4L * outWidth * outHeight);
                while ((long) ((sourceWidth + sample - 1) / sample)
                        * ((sourceHeight + sample - 1) / sample) > pixelBudget
                        || (sourceWidth + sample - 1) / sample > 2 * width
                        || (sourceHeight + sample - 1) / sample > 2 * height) sample *= 2;
                channel.position(0);
                options.inJustDecodeBounds = false;
                options.inSampleSize = sample;
                options.inScaled = false;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
                if (bitmap == null) return null;
                if ((long) bitmap.getWidth() * bitmap.getHeight() > pixelBudget) {
                    bitmap.recycle();
                    return null;
                }
                if (bitmap.getWidth() <= outWidth && bitmap.getHeight() <= outHeight) {
                    return bitmap;
                }
                Bitmap fitted = Bitmap.createScaledBitmap(bitmap, outWidth, outHeight, true);
                if (fitted != bitmap) bitmap.recycle();
                return fitted;
            }
        } catch (IOException | SecurityException | UnsupportedOperationException unavailable) {
            return null;
        }
    }

    /** Shared read-only path binding for review and export. Caller owns the returned handle. */
    static FileChannel openOriginal(Context context, String receipt) throws IOException {
        if (context == null || !validReceipt(receipt)) throw new IOException("Invalid capture receipt");
        // SDL_GetAndroidInternalStoragePath() is Context.getFilesDir(). Only app-owned paths
        // below that trusted root are permitted. Do not follow a symlink at any of those levels.
        File internal = context.getFilesDir();
        if (internal == null) throw new IOException("Private screenshot directory unavailable");
        Path files = internal.toPath();
        Path game = files.resolve("GR2port");
        Path dir = game.resolve("screenshots");
        Path file = dir.resolve(receipt);
        if (!Files.isDirectory(files, LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(game, LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Private screenshot unavailable");
        return FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
    }

    static final class OriginalBounds {
        final long bytes;
        final int width, height;
        OriginalBounds(long bytes, int width, int height) {
            this.bytes = bytes;
            this.width = width;
            this.height = height;
        }
    }

    static OriginalBounds inspectOriginal(FileChannel channel) throws IOException {
        long size = channel.size();
        if (size < 45 || size > MAX_INPUT_BYTES) throw new IOException("Invalid PNG size");
        ByteBuffer header = ByteBuffer.allocate(24);
        if (!readAt(channel, 0, header)) throw new IOException("Incomplete PNG");
        for (byte b : PNG_START) if (header.get() != b) throw new IOException("Not a PNG");
        if (header.getInt() != 13 || header.getInt() != 0x49484452) throw new IOException("Invalid IHDR");
        int width = header.getInt(), height = header.getInt();
        if (width <= 0 || height <= 0 || width > MAX_SOURCE_EDGE || height > MAX_SOURCE_EDGE
                || (long) width * height > MAX_SOURCE_PIXELS) throw new IOException("Invalid PNG dimensions");
        ByteBuffer tail = ByteBuffer.allocate(PNG_END.length);
        if (!readAt(channel, size - PNG_END.length, tail)) throw new IOException("Incomplete PNG");
        for (byte b : PNG_END) if (tail.get() != b) throw new IOException("Invalid IEND");
        return new OriginalBounds(size, width, height);
    }

    private static boolean readAt(FileChannel channel, long offset, ByteBuffer buffer)
            throws IOException {
        channel.position(offset);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) return false;
        }
        buffer.flip();
        return true;
    }
}
