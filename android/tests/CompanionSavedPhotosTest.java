// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;

import java.awt.image.BufferedImage;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {33, 35}, manifest = Config.NONE)
public class CompanionSavedPhotosTest {
    private static final String NAME = "CUSA03694_20261205_231000_123_game_000001.png";
    private Context app;
    private Path dir;

    @Before public void setUp() throws Exception {
        app = RuntimeEnvironment.getApplication();
        dir = Files.createDirectories(app.getFilesDir().toPath().resolve("GR2port/screenshots"));
    }

    private void png(Path path, int width, int height, int rgb) throws Exception {
        BufferedImage content = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D graphics = content.createGraphics();
        try {
            graphics.setColor(new java.awt.Color(rgb));
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        assertTrue(ImageIO.write(content, "png", path.toFile()));
    }

    @Test public void decodesSavedPixelsAtIndependentBudgetsWithoutChangingEitherOriginal()
            throws Exception {
        String second = NAME.replace("000001", "10000000000");
        png(dir.resolve(NAME), 1920, 1080, 0x204080);
        png(dir.resolve(second), 257, 129, 0xa03010);
        byte[] before = Files.readAllBytes(dir.resolve(NAME));
        Bitmap thumb = CompanionSavedPhotos.thumbnail(app, NAME);
        Bitmap review = CompanionSavedPhotos.review(app, NAME, 960, 540);
        Bitmap other = CompanionSavedPhotos.thumbnail(app, second);
        assertNotNull(thumb);
        assertNotNull(review);
        assertNotNull(other);
        assertTrue(thumb.getWidth() <= 160 && thumb.getHeight() <= 160);
        assertEquals(960, review.getWidth());
        assertEquals(540, review.getHeight());
        assertEquals(0xff204080, review.getPixel(0, 0));
        assertEquals(0xffa03010, other.getPixel(0, 0));
        Bitmap intermediate = CompanionSavedPhotos.review(app, NAME, 799, 540);
        assertNotNull(intermediate);
        assertEquals(799, intermediate.getWidth());
        assertEquals(449, intermediate.getHeight());
        assertArrayEquals(before, Files.readAllBytes(dir.resolve(NAME)));
        assertNull(CompanionSavedPhotos.review(app, NAME, 0, 540));
    }

    @Test public void rejectsOutsidePathsLinksAndStagingFiles() throws Exception {
        Path files = app.getFilesDir().toPath();
        png(files.resolve(NAME), 2, 2, 0x001122);
        assertNull(CompanionSavedPhotos.thumbnail(app, null));
        assertNull(CompanionSavedPhotos.thumbnail(app, files.resolve(NAME).toString()));
        assertNull(CompanionSavedPhotos.thumbnail(app, "../../" + NAME));
        assertNull(CompanionSavedPhotos.thumbnail(app, "..\\..\\" + NAME));
        assertNull(CompanionSavedPhotos.thumbnail(app, NAME)); // No real capture yet.
        png(dir.resolve(NAME + ".part"), 2, 2, 0x001122);
        assertNull(CompanionSavedPhotos.thumbnail(app, NAME + ".part"));
        Path link = Files.createSymbolicLink(dir.resolve(NAME), files.resolve(NAME));
        assertNull(CompanionSavedPhotos.review(app, NAME, 8, 8));
        Files.delete(link);
        Files.move(dir, dir.resolveSibling("original-shots"));
        Files.createSymbolicLink(dir, files);
        assertNull(CompanionSavedPhotos.review(app, NAME, 8, 8));
        Files.delete(dir);
        Files.createDirectory(files.resolve("outside"));
        Files.move(files.resolve("GR2port"), files.resolve("original-game"));
        Files.createSymbolicLink(files.resolve("GR2port"), files.resolve("outside"));
        Path reparented = Files.createDirectories(files.resolve("outside/screenshots"));
        png(reparented.resolve(NAME), 2, 2, 0x001122);
        assertNull(CompanionSavedPhotos.review(app, NAME, 8, 8));
    }

    @Test public void rejectsTruncatedNonPngAndUnreasonableDimensionsBeforePixelDecode()
            throws Exception {
        Path file = dir.resolve(NAME);
        Files.write(file, new byte[300]);
        assertNull(CompanionSavedPhotos.thumbnail(app, NAME));
        png(file, 3, 3, 0x003311);
        byte[] valid = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(valid, valid.length - 8));
        assertNull(CompanionSavedPhotos.thumbnail(app, NAME));
        byte[] huge = valid.clone();
        ByteBuffer.wrap(huge).putInt(16, Integer.MAX_VALUE).putInt(20, Integer.MAX_VALUE);
        Files.write(file, huge);
        assertNull(CompanionSavedPhotos.review(app, NAME, Integer.MAX_VALUE, Integer.MAX_VALUE));
        try (RandomAccessFile fake = new RandomAccessFile(file.toFile(), "rw")) {
            fake.setLength(65L * 1024 * 1024);
        }
        assertNull(CompanionSavedPhotos.thumbnail(app, NAME));
    }
}
