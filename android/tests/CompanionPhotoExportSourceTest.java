// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.content.ContextWrapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import javax.imageio.ImageIO;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE)
public class CompanionPhotoExportSourceTest {
    private static final String RECEIPT = "CUSA03694_20261205_231000_123_game_000010.png";
    private Context app;
    private Path directory, original;

    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        directory = Files.createDirectories(app.getFilesDir().toPath().resolve("GR2port/screenshots"));
        original = directory.resolve(RECEIPT);
    }

    private static byte[] png(int pixel) throws IOException {
        BufferedImage bitmap = new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB);
        bitmap.setRGB(4, 5, pixel);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(bitmap, "png", bytes));
        return bytes.toByteArray();
    }

    private void save(byte[] bytes) throws Exception {
        Files.write(original, bytes);
        CompanionPhotoCatalog.record(app, RECEIPT);
    }

    private void assertNoStagedFile() throws IOException {
        try (java.util.stream.Stream<Path> paths = Files.list(app.getCacheDir().toPath())) {
            assertFalse(paths.anyMatch(p -> p.getFileName().toString().startsWith(".companion-export-")));
        }
    }

    @Test public void onlyPreviouslyRecordedPortPngCanBeStaged() throws Exception {
        byte[] pixels = png(0xa37114);
        Files.write(original, pixels); // A plausible PNG by name doesn't create a receipt.
        assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(app, RECEIPT));
        for (String bad : new String[]{null, "", "../" + RECEIPT, original.toString(),
                RECEIPT + ".part", "phone-photo.jpg"})
            assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(app, bad));
        assertNoStagedFile();
        assertArrayEquals(pixels, Files.readAllBytes(original));
    }

    @Test public void byteExactOneShotSnapshotSurvivesReplacingOriginalAfterStaging() throws Exception {
        BufferedImage sourcePixels = new BufferedImage(256, 128, BufferedImage.TYPE_INT_RGB);
        java.util.SplittableRandom bits = new java.util.SplittableRandom(11);
        for (int y = 0; y < sourcePixels.getHeight(); ++y)
            for (int x = 0; x < sourcePixels.getWidth(); ++x) sourcePixels.setRGB(x, y, bits.nextInt());
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(sourcePixels, "png", encoded));
        byte[] pixels = encoded.toByteArray();
        assertTrue(pixels.length > 64 * 1024); // Prove the multi-buffer streaming path.
        save(pixels);
        try (CompanionPhotoExportSource source = CompanionPhotoExportSource.stage(app, RECEIPT)) {
            assertEquals(RECEIPT, source.receipt);
            assertEquals(pixels.length, source.length);
            assertNoStagedFile(); // Already unlinked, not just on success.
            byte[] replacement = png(0x40dcab);
            Files.write(original, replacement);
            ByteArrayOutputStream destination = new ByteArrayOutputStream();
            source.writeTo(destination);
            assertArrayEquals(pixels, destination.toByteArray());
            assertArrayEquals(replacement, Files.readAllBytes(original));
            assertThrows(IOException.class, () -> source.writeTo(destination));
        }
        assertNoStagedFile();
    }

    @Test public void onlyKnownFavoriteRemainsExportableBeyondRecentRecord() throws Exception {
        byte[] bytes = png(0xfed87a);
        save(bytes);
        assertEquals(CompanionPhotoCatalog.FavoriteResult.SAVED,
                CompanionPhotoCatalog.setFavorite(app, RECEIPT, true));
        Files.delete(app.getNoBackupFilesDir().toPath().resolve("companion-photo-receipts-v1"));
        try (CompanionPhotoExportSource stage = CompanionPhotoExportSource.stage(app, RECEIPT)) {
            ByteArrayOutputStream destination = new ByteArrayOutputStream();
            stage.writeTo(destination);
            assertArrayEquals(bytes, destination.toByteArray());
        }
        assertEquals(CompanionPhotoCatalog.FavoriteResult.REMOVED_AGED,
                CompanionPhotoCatalog.setFavorite(app, RECEIPT, false));
        assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(app, RECEIPT));
    }

    @Test public void corruptChunksTruncationAndOversizeNeverLeaveStageOrChangeOriginal() throws Exception {
        byte[] valid = png(0xcf76d3);
        byte[] corrupt = valid.clone();
        // Keep IHDR and IEND intact; old preview header/tail inspection alone cannot catch this.
        ByteBuffer stream = ByteBuffer.wrap(corrupt);
        stream.position(8);
        boolean found = false;
        while (stream.remaining() >= 12) {
            int size = stream.getInt(), type = stream.getInt();
            if (type == 0x49444154 && size > 0) {
                corrupt[stream.position()] ^= 1;
                found = true;
                break;
            }
            stream.position(stream.position() + size + 4);
        }
        assertTrue(found);
        for (byte[] bad : new byte[][]{new byte[]{1, 2, 3}, corrupt,
                java.util.Arrays.copyOf(valid, valid.length - 5)}) {
            save(bad);
            assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(app, RECEIPT));
            assertNoStagedFile();
            assertArrayEquals(bad, Files.readAllBytes(original));
        }
        try (FileChannel f = FileChannel.open(original, StandardOpenOption.WRITE)) {
            f.position(64L * 1024 * 1024);
            f.write(ByteBuffer.wrap(new byte[]{0}));
        }
        assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(app, RECEIPT));
        assertNoStagedFile();
    }

    @Test public void linkedSourceOrCacheAreNeverReadWrittenOrFollowed() throws Exception {
        byte[] pixels = png(0x96661d);
        Path outside = Files.createTempFile(app.getCacheDir().toPath(), "non-capture-", ".png");
        Files.write(outside, pixels);
        Files.createSymbolicLink(original, outside);
        CompanionPhotoCatalog.record(app, RECEIPT);
        assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(app, RECEIPT));
        Files.delete(original);
        Path linkedFolder = directory.resolveSibling("linked-screenshots");
        Path realFolder = Files.move(directory, linkedFolder);
        Files.write(realFolder.resolve(RECEIPT), pixels);
        Files.createSymbolicLink(directory, realFolder);
        assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(app, RECEIPT));
        Files.delete(directory);
        Files.move(realFolder, directory);
        Path alternateCache = Files.createDirectory(app.getCacheDir().toPath().resolve("private-target"));
        Path cacheLink = Files.createSymbolicLink(app.getCacheDir().toPath().resolve("test-link"), alternateCache);
        Context unsafeCache = new ContextWrapper(app) {
            @Override public File getCacheDir() { return cacheLink.toFile(); }
        };
        assertThrows(IOException.class, () -> CompanionPhotoExportSource.stage(unsafeCache, RECEIPT));
        assertArrayEquals(pixels, Files.readAllBytes(outside));
        assertArrayEquals(pixels, Files.readAllBytes(original));
        assertNoStagedFile();
    }

    @Test public void canceledAndFailedStagesNeverRetryAnotherDestination() throws Exception {
        byte[] pixels = png(0xadde73);
        save(pixels);
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> CompanionPhotoExportSource.stage(app, RECEIPT));
        } finally { Thread.interrupted(); }
        try (CompanionPhotoExportSource stage = CompanionPhotoExportSource.stage(app, RECEIPT)) {
            stage.close(); // User canceled a hypothetical picker before any destination.
            ByteArrayOutputStream place = new ByteArrayOutputStream();
            assertThrows(IOException.class, () -> stage.writeTo(place));
            assertEquals(0, place.size());
        }
        try (CompanionPhotoExportSource stage = CompanionPhotoExportSource.stage(app, RECEIPT)) {
            OutputStream fails = new OutputStream() {
                @Override public void write(int value) throws IOException { throw new IOException("test provider error"); }
                @Override public void close() { fail("caller, not source, owns destination"); }
            };
            assertThrows(IOException.class, () -> stage.writeTo(fails));
            assertThrows(IOException.class, () -> stage.writeTo(new ByteArrayOutputStream()));
        }
        assertNoStagedFile();
        assertArrayEquals(pixels, Files.readAllBytes(original));
    }
}
