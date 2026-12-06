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

    @After public void stop() throws Exception {
        view.onStop();
        drainCatalog();
    }

    private static void drainCatalog() throws Exception {
        java.util.concurrent.CountDownLatch fence = new java.util.concurrent.CountDownLatch(1);
        CompanionPhotoCatalog.enqueue(fence::countDown);
        assertTrue(fence.await(15, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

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

    @Test public void archiveSurvivesRecreationWithoutNativeReceiptAndPagesOnlyOnRequest() throws Exception {
        for (int i = 0; i < 11; ++i) saved(i);
        drainCatalog();
        view.onStop();
        Receipt.filename = null;
        view = new CompanionPresentation(app, app.getSystemService(DisplayManager.class).getDisplay(0), 3);
        view.onCreate(null);
        assertTrue(((List<?>)get("photoReceipts")).isEmpty());
        assertTrue(((List<?>)get("galleryReceipts")).isEmpty());
        assertEquals(View.GONE, ((View)get("photoShelf")).getVisibility());
        assertTrue(((View)get("galleryButton")).performClick());
        drainCatalog();
        assertEquals(8, ((LinearLayout)get("photoStrip")).getChildCount());
        assertTrue(((TextView)get("galleryStatus")).getText().toString().contains("1–8 of 11"));
        assertFalse(((View)get("newerPhotos")).isEnabled());
        assertTrue(((View)get("olderPhotos")).performClick());
        assertEquals(3, ((LinearLayout)get("photoStrip")).getChildCount());
        assertFalse(((View)get("olderPhotos")).isEnabled());
        assertTrue(((View)get("newerPhotos")).isEnabled());
        ImageView preview = (ImageView)get("cameraPreview");
        preview.layout(0, 0, 160, 80);
        assertTrue(((LinearLayout)get("photoStrip")).getChildAt(0).performClick());
        assertEquals(name(2), get("reviewedPhoto"));
        finishDecode();
        assertTrue(((TextView)get("cameraPreviewStatus")).getText().toString().contains("unavailable"));
        assertTrue(((View)get("backToLive")).performClick());
        assertTrue(((View)get("galleryButton")).performClick());
        assertEquals(View.GONE, ((View)get("photoShelf")).getVisibility());
        assertNull(get("reviewedPhoto"));
    }

    @Test public void closedOrLeftGalleryIgnoresLateRead() throws Exception {
        saved(2);
        assertTrue(((View)get("galleryButton")).performClick());
        assertTrue(((View)get("galleryButton")).performClick());
        drainCatalog();
        assertTrue(((List<?>)get("galleryReceipts")).isEmpty());
        assertEquals(1, ((LinearLayout)get("photoStrip")).getChildCount());
        assertTrue(((View)get("galleryButton")).performClick());
        call("showPage", new Class<?>[]{int.class}, 0);
        drainCatalog();
        assertFalse((Boolean)get("galleryOpen"));
        assertNull(get("photoStrip"));
    }

    @Test public void rapidTogglesAndNewCapturesDoNotQueueObsoleteReads() throws Exception {
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch unblock = new java.util.concurrent.CountDownLatch(1);
        assertNotNull(CompanionPhotoCatalog.enqueue(() -> {
            started.countDown();
            try { unblock.await(15, TimeUnit.SECONDS); }
            catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
        }));
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS));
            View toggle = (View)get("galleryButton");
            for (int i = 0; i < 100; ++i) toggle.performClick();
            toggle.performClick(); // A fresh load queues behind the test's blocked worker.
            saved(1);
            saved(2);
            saved(2);
            Field pool = CompanionPhotoCatalog.class.getDeclaredField("IO");
            pool.setAccessible(true);
            java.util.concurrent.ThreadPoolExecutor io = (java.util.concurrent.ThreadPoolExecutor)pool.get(null);
            assertEquals(3, io.getQueue().size()); // Two distinct writes, one latest read.
        } finally { unblock.countDown(); }
        drainCatalog();
        assertEquals(java.util.Arrays.asList(name(2), name(1)), get("galleryReceipts"));
        assertEquals(2, ((LinearLayout)get("photoStrip")).getChildCount());
    }

    @Test public void failedArchiveWriteNeverClaimsThatOriginalWasLost() throws Exception {
        Path index = app.getNoBackupFilesDir().toPath().resolve("companion-photo-receipts-v1");
        byte[] bad = "not-a-receipt".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        Files.write(index, bad);
        saved(1);
        drainCatalog();
        assertTrue(((TextView)get("screenshotStatus")).getText().toString().contains("PNG saved, but"));
        assertEquals(1, ((List<?>)get("photoReceipts")).size());
        assertTrue(((View)get("galleryButton")).performClick());
        drainCatalog();
        assertTrue(((TextView)get("galleryStatus")).getText().toString().contains("unavailable"));
        assertArrayEquals(bad, Files.readAllBytes(index));
    }

    @Test public void lateCatalogErrorDoesNotReplaceNextCaptureStatus() throws Exception {
        Path index = app.getNoBackupFilesDir().toPath().resolve("companion-photo-receipts-v1");
        Files.write(index, new byte[]{7});
        saved(1);
        set("screenshotRequest", 23L);
        ((TextView)get("screenshotStatus")).setText("Saving PNG.");
        drainCatalog();
        assertEquals("Saving PNG.", ((TextView)get("screenshotStatus")).getText().toString());
    }

    @Test public void favoritePersistsAcrossRecreationFiltersAndCanBeRemoved() throws Exception {
        assertTrue(ImageIO.write(new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), "png",
                directory.resolve(name(1)).toFile()));
        byte[] original = Files.readAllBytes(directory.resolve(name(1)));
        saved(1);
        saved(2);
        ImageView preview = (ImageView)get("cameraPreview");
        preview.layout(0, 0, 160, 80);
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        drainCatalog();
        finishDecode();
        View toggle = (View)get("favoriteToggle");
        assertTrue(toggle.isEnabled());
        assertTrue(toggle.performClick());
        drainCatalog();
        assertTrue(toggle.isSelected());
        assertEquals(java.util.Collections.singletonList(name(1)), CompanionPhotoCatalog.readFavorites(app));
        assertEquals("Added to favorites.", ((TextView)get("favoriteStatus")).getText().toString());
        view.onStop();
        Receipt.filename = null;
        view = new CompanionPresentation(app, app.getSystemService(DisplayManager.class).getDisplay(0), 3);
        view.onCreate(null);
        ((View)get("galleryButton")).performClick();
        ((View)get("galleryFilter")).performClick();
        drainCatalog();
        assertEquals(1, ((LinearLayout)get("photoStrip")).getChildCount());
        assertTrue(((TextView)get("galleryStatus")).getText().toString().contains("Favorite screenshots"));
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        drainCatalog();
        toggle = (View)get("favoriteToggle");
        assertTrue(toggle.isSelected());
        assertTrue(toggle.performClick());
        drainCatalog();
        drainCatalog(); // The write completion refreshes the filtered strip.
        assertFalse(toggle.isSelected());
        assertEquals(0, ((LinearLayout)get("photoStrip")).getChildCount());
        assertArrayEquals(original, Files.readAllBytes(directory.resolve(name(1))));
        assertEquals(2, CompanionPhotoCatalog.read(app).size());
    }

    @Test public void missingOriginalDoesNotOfferAFavoriteButAllowsRemovingExistingOne() throws Exception {
        saved(1);
        ImageView preview = (ImageView)get("cameraPreview");
        preview.layout(0, 0, 160, 80);
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        finishDecode();
        drainCatalog();
        View toggle = (View)get("favoriteToggle");
        assertFalse(toggle.isEnabled());
        CompanionPhotoCatalog.setFavorite(app, name(1), true);
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        finishDecode();
        drainCatalog();
        assertTrue(toggle.isSelected());
        assertTrue(toggle.isEnabled());
        assertTrue(toggle.performClick());
        drainCatalog();
        assertFalse(toggle.isEnabled());
        assertTrue(CompanionPhotoCatalog.readFavorites(app).isEmpty());
    }

    @Test public void favoriteWriteIsBoundToTappedReceiptEvenAfterSwitchingReview() throws Exception {
        for (int i = 1; i <= 2; i++) {
            assertTrue(ImageIO.write(new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), "png",
                    directory.resolve(name(i)).toFile()));
            saved(i);
        }
        ImageView preview = (ImageView)get("cameraPreview");
        preview.layout(0, 0, 160, 80);
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        drainCatalog();
        finishDecode();
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch unblock = new java.util.concurrent.CountDownLatch(1);
        assertNotNull(CompanionPhotoCatalog.enqueue(() -> {
            started.countDown();
            try { unblock.await(15, TimeUnit.SECONDS); }
            catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
        }));
        View toggle = (View)get("favoriteToggle");
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS));
            assertTrue(toggle.isEnabled());
            assertTrue(toggle.performClick());
            call("openSavedPhoto", new Class<?>[]{String.class}, name(2));
            assertFalse(toggle.isEnabled());
            // performClick can dispatch in Robolectric independent of enabled state; the
            // controller still cannot attach the pending write to the new photo.
            toggle.performClick();
        } finally { unblock.countDown(); }
        drainCatalog();
        finishDecode();
        assertEquals(name(2), get("reviewedPhoto"));
        assertEquals(java.util.Collections.singletonList(name(1)), CompanionPhotoCatalog.readFavorites(app));
        assertFalse(toggle.isSelected());
        assertTrue(toggle.isEnabled());
        assertEquals("", ((TextView)get("favoriteStatus")).getText().toString());
    }

    @Test public void exportRequiresAnExplicitTapOnTheSameSuccessfullyDecodedReview() throws Exception {
        assertTrue(ImageIO.write(new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), "png",
                directory.resolve(name(1)).toFile()));
        saved(1);
        saved(2);
        set("activityForeground", true);
        java.util.ArrayList<CompanionPhotoExportFlow.Review> taps = new java.util.ArrayList<>();
        view.setPhotoExportAction(CompanionPhotoExportFlow.QA_PACKAGE, (name, request) -> {
            assertEquals(name(1), name);
            taps.add(request);
            request.status("Preparing original PNG.", true);
        });
        View button = (View)get("photoExportButton");
        assertEquals(View.GONE, button.getVisibility());
        button.performClick(); // No native/capture actions can offer a live preview.
        assertTrue(taps.isEmpty());
        ImageView preview = (ImageView)get("cameraPreview");
        preview.layout(0, 0, 160, 80);
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        assertFalse(button.isEnabled()); // Recorded isn't enough without a successful review.
        drainCatalog();
        finishDecode();
        assertTrue(button.isEnabled());
        assertTrue(taps.isEmpty());
        button.performClick();
        button.performClick();
        assertEquals(1, taps.size());
        assertTrue(taps.get(0).current());
        assertFalse(button.isEnabled());
        call("openSavedPhoto", new Class<?>[]{String.class}, name(2));
        finishDecode();
        assertFalse(taps.get(0).current());
        taps.get(0).status("Stale status", false);
        assertFalse(button.isEnabled()); // Second original is missing despite its known receipt.
        assertEquals("", ((TextView)get("photoExportStatus")).getText().toString());
    }

    @Test public void releasePackageCannotInitiateExportEvenFromAConfirmedPhoto() throws Exception {
        assertTrue(ImageIO.write(new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), "png",
                directory.resolve(name(1)).toFile()));
        saved(1);
        set("activityForeground", true);
        view.setPhotoExportAction("org.gr2port.android", (name, request) -> fail("Release may not export"));
        ImageView preview = (ImageView)get("cameraPreview");
        preview.layout(0, 0, 160, 80);
        call("openSavedPhoto", new Class<?>[]{String.class}, name(1));
        drainCatalog();
        finishDecode();
        assertTrue((Boolean)get("reviewPixelsConfirmed"));
        View button = (View)get("photoExportButton");
        assertEquals(View.GONE, button.getVisibility());
        assertFalse(button.isEnabled());
        button.performClick();
    }
}
