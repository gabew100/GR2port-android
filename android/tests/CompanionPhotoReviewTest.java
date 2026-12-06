// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.hardware.display.DisplayManager;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionPhotoReviewTest.Receipt.class)
public class CompanionPhotoReviewTest {
    private Context app;
    private CompanionPresentation view;
    private Path directory;

    @Implements(CompanionPresentation.class)
    public static class Receipt extends ShadowDialog {
        static String filename;
        @Implementation protected static long nativeLatestScreenshot() { return filename == null ? 0 : 17; }
        @Implementation protected static String nativeScreenshotResult(long id) { return filename; }
    }

    @Before public void start() throws Exception {
        Receipt.filename = null;
        app = RuntimeEnvironment.getApplication();
        directory = Files.createDirectories(app.getFilesDir().toPath().resolve("GR2port/screenshots"));
        view = new CompanionPresentation(app, app.getSystemService(DisplayManager.class).getDisplay(0), 3);
        view.onCreate(null);
    }

    @After public void stop() { view.onStop(); }

    private Object get(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(view);
    }

    private void set(String name, Object value) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(view, value);
    }

    private void call(String method, Class<?>[] types, Object... args) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(method, types);
        m.setAccessible(true);
        m.invoke(view, args);
    }

    private static String name(int counter) {
        return String.format(Locale.ROOT, "CUSA03694_20261205_231000_123_game_%06d.png", counter);
    }

    private void saved(int counter) throws Exception {
        Receipt.filename = name(counter);
        set("screenshotRequest", 17L);
        call("pollScreenshot", new Class<?>[0]);
    }

    private void finishDecode() throws Exception {
        ((ExecutorService) get("photoWorker")).submit(() -> {}).get(15, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void confirmedReceiptIsDeduplicatedAndStripIsBoundedAcrossTabs() throws Exception {
        assertEquals(View.GONE, ((View) get("photoShelf")).getVisibility());
        assertEquals(View.GONE, ((View) get("reviewLatest")).getVisibility());
        for (int i = 0; i < 10; ++i) saved(i);
        saved(9);
        List<?> names = (List<?>) get("photoReceipts");
        assertEquals(8, names.size());
        assertEquals(name(9), names.get(0));
        assertEquals(name(2), names.get(7));
        assertEquals(8, ((LinearLayout) get("photoStrip")).getChildCount());
        assertEquals(View.VISIBLE, ((View) get("reviewLatest")).getVisibility());
        call("showPage", new Class<?>[]{int.class}, 0);
        call("showPage", new Class<?>[]{int.class}, 3);
        assertEquals(8, ((LinearLayout) get("photoStrip")).getChildCount());
        assertEquals("Review latest saved photo",
                ((LinearLayout) get("photoStrip")).getChildAt(0).getContentDescription());
        assertNull(get("reviewedPhoto"));
    }

    @Test public void reviewOpensOriginalPixelsAndIgnoresLateGameFrame() throws Exception {
        BufferedImage pixels = new BufferedImage(96, 48, BufferedImage.TYPE_INT_RGB);
        pixels.setRGB(4, 4, 0x37a541);
        assertTrue(ImageIO.write(pixels, "png", directory.resolve(name(1)).toFile()));
        saved(1);
        ImageView preview = (ImageView) get("cameraPreview");
        preview.layout(0, 0, 192, 96);
        assertTrue(((View) get("reviewLatest")).performClick());
        finishDecode();
        assertEquals("Saved photo: " + name(1), preview.getContentDescription());
        assertEquals(0xff37a541, ((BitmapDrawable) preview.getDrawable()).getBitmap().getPixel(4, 4));
        assertEquals(View.GONE, ((View) get("cameraActions")).getVisibility());
        set("gameState", 0);
        set("cameraPictureEpoch", 1L);
        set("cameraRequest", 81L);
        call("publishCameraFrame", new Class<?>[]{long.class, Bitmap.class, long.class, long.class,
                long.class}, 81L, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888),
                5000L, 1L, 5000L);
        assertEquals(0xff37a541, ((BitmapDrawable) preview.getDrawable()).getBitmap().getPixel(4, 4));
        assertTrue(((View) get("backToLive")).performClick());
        assertNull(preview.getDrawable());
        assertEquals("Game view", preview.getContentDescription());
        assertEquals(View.VISIBLE, ((View) get("cameraActions")).getVisibility());
    }

    @Test public void missingFileRetainsReceiptAndStaleReviewCannotReplaceCurrentView() throws Exception {
        saved(1);
        ImageView preview = (ImageView) get("cameraPreview");
        preview.layout(0, 0, 160, 80);
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        long old = (Long) get("reviewGeneration");
        finishDecode();
        assertTrue(((TextView) get("cameraPreviewStatus")).getText().toString().contains("unavailable"));
        assertTrue(((TextView) get("screenshotStatus")).getText().toString().contains(name(1)));
        call("showPage", new Class<?>[]{int.class}, 0);
        call("showPage", new Class<?>[]{int.class}, 3);
        ImageView current = (ImageView) get("cameraPreview");
        assertNotSame(preview, current);
        call("publishPhotoReview", new Class<?>[]{long.class, String.class, ImageView.class, Bitmap.class},
                old, name(1), preview, Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888));
        assertNull(current.getDrawable());
        assertEquals("Game view", current.getContentDescription());
    }
}
