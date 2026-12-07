// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowContentResolver;

import static org.junit.Assert.*;

/** Synthetic Activity, document choices and provider only: never opens a real system picker. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE)
public class CompanionPhotoExportFlowTest {
    private static final String RECEIPT = "CUSA03694_20261205_231000_123_game_000010.png";
    private static final String AUTH = "org.gr2port.android.synthetic.exports";
    private static Uri one() { return Uri.parse("content://" + AUTH + "/document/one"); }
    private static Uri other() { return Uri.parse("content://" + AUTH + "/document/unselected"); }

    public static class Host extends Activity {
        CompanionPhotoExportFlow flow;
        boolean foreground = true;
        @Override protected void onPause() {
            foreground = false;
            if (flow != null) flow.onHostPaused();
            super.onPause();
        }
        @Override protected void onDestroy() {
            if (flow != null) flow.close();
            super.onDestroy();
        }
    }

    private static class Review implements CompanionPhotoExportFlow.Review {
        boolean current = true, busy;
        String status;
        @Override public boolean current() { return current; }
        @Override public void status(String message, boolean busy) {
            this.busy = busy;
            this.status = message;
        }
    }

    private static class Document extends ContentProvider {
        Path target;
        int opens, deletes;
        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String sort) { return null; }
        @Override public String getType(Uri uri) { return "image/png"; }
        @Override public Uri insert(Uri uri, ContentValues values) { return null; }
        @Override public int delete(Uri uri, String s, String[] a) { ++deletes; return 0; }
        @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            if (!one().equals(uri) || !"wt".equals(mode)) throw new FileNotFoundException("Unselected test output");
            ++opens;
            return ParcelFileDescriptor.open(target.toFile(), ParcelFileDescriptor.parseMode(mode));
        }
    }

    private static class Access implements CompanionPhotoExportFlow.DestinationAccess {
        boolean grants = true;
        volatile Throwable error;
        @Override public boolean isDocument(Activity host, Uri uri) { return one().equals(uri); }
        @Override public boolean canWrite(Activity host, Uri uri) { return grants; }
        @Override public OutputStream open(Activity host, Uri uri, CancellationSignal signal) throws IOException {
            OutputStream out;
            try { out = CompanionPhotoExportFlow.ANDROID.open(host, uri, signal); }
            catch (IOException | RuntimeException failure) { error = failure; throw failure; }
            return new java.io.FilterOutputStream(out) {
                @Override public void write(byte[] bytes, int start, int size) throws IOException {
                    try { out.write(bytes, start, size); }
                    catch (IOException | RuntimeException failure) { error = failure; throw failure; }
                }
                @Override public void close() throws IOException {
                    try { super.close(); }
                    catch (IOException | RuntimeException failure) { error = failure; throw failure; }
                }
            };
        }
    }

    private ActivityController<Host> controller;
    private Host host;
    private Review review;
    private Document document;
    private Access access;
    private byte[] pixels;
    private Path original;

    @Before public void start() throws Exception {
        controller = Robolectric.buildActivity(Host.class).create().start().resume();
        host = controller.get();
        review = new Review();
        access = new Access();
        host.flow = new CompanionPhotoExportFlow(host, () -> host.foreground, access);
        document = new Document();
        document.target = host.getCacheDir().toPath().resolve("synthetic-provider-destination.png");
        ProviderInfo info = new ProviderInfo();
        info.authority = AUTH;
        document.attachInfo(host, info);
        ShadowContentResolver.registerProviderInternal(AUTH, document);
        BufferedImage bitmap = new BufferedImage(64, 32, BufferedImage.TYPE_INT_RGB);
        bitmap.setRGB(4, 9, 0xa17593);
        ByteArrayOutputStream encode = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(bitmap, "png", encode));
        pixels = encode.toByteArray();
        Path folder = Files.createDirectories(host.getFilesDir().toPath().resolve("GR2port/screenshots"));
        original = folder.resolve(RECEIPT);
        Files.write(original, pixels);
        CompanionPhotoCatalog.record(host, RECEIPT);
    }

    @After public void destroy() { controller.pause().stop().destroy(); }

    private void until(BooleanSupplier done) throws Exception {
        long end = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < end) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Timed out, status: " + review.status);
    }

    private ShadowActivity.IntentForResult launch() throws Exception {
        int previousOpens = document.opens;
        host.flow.begin(RECEIPT, review);
        ShadowActivity.IntentForResult[] actual = {null};
        until(() -> (actual[0] = Shadows.shadowOf(host).getNextStartedActivityForResult()) != null);
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, actual[0].intent.getAction());
        assertTrue(actual[0].intent.hasCategory(Intent.CATEGORY_OPENABLE));
        assertEquals("image/png", actual[0].intent.getType());
        assertEquals(RECEIPT, actual[0].intent.getStringExtra(Intent.EXTRA_TITLE));
        assertTrue(actual[0].intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false));
        assertNull(actual[0].intent.getData());
        assertNull(actual[0].intent.getClipData());
        assertEquals(previousOpens, document.opens);
        return actual[0];
    }

    private static Intent selected(Uri uri) {
        return new Intent().setData(uri).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }

    @Test public void explicitPickerAndExactProviderWriteIgnoreWrongAndRepeatedResult() throws Exception {
        int request = launch().requestCode;
        assertTrue(CompanionPhotoExportFlow.ownsRequestCode(request));
        assertFalse(CompanionPhotoExportFlow.ownsRequestCode(1)); // SDL's first native dialog range.
        host.flow.onHostPaused(); // Releasing gameplay input is normal while DocumentsUI owns focus.
        host.foreground = false;
        host.flow.onResult(request - 1, Activity.RESULT_OK, selected(other()));
        assertEquals(0, document.opens);
        host.flow.onResult(request, Activity.RESULT_OK, selected(one()));
        host.flow.onResult(request, Activity.RESULT_OK, selected(one()));
        until(() -> !review.busy);
        assertEquals(String.valueOf(access.error), "Original PNG saved.", review.status);
        assertArrayEquals(pixels, Files.readAllBytes(document.target));
        assertArrayEquals(pixels, Files.readAllBytes(original));
        assertEquals(1, document.opens);
        assertEquals(0, document.deletes);
        assertFalse(review.busy);
    }

    @Test public void cancelThenNewPickerCannotConsumeOldResult() throws Exception {
        int first = launch().requestCode;
        host.flow.onResult(first, Activity.RESULT_CANCELED, selected(one()));
        assertFalse(review.busy);
        assertTrue(review.status.contains("canceled"));
        int second = launch().requestCode;
        assertNotEquals(first, second);
        host.flow.onResult(first, Activity.RESULT_OK, selected(one()));
        assertTrue(review.busy);
        host.flow.onResult(second, Activity.RESULT_OK, selected(one()));
        until(() -> !review.busy);
        assertEquals(String.valueOf(access.error), "Original PNG saved.", review.status);
        assertEquals(1, document.opens);
    }

    @Test public void refuseNonDocumentMultipleAndMissingWriteGrant() throws Exception {
        Intent multiple = selected(one());
        ClipData clip = ClipData.newRawUri("unselected", one());
        clip.addItem(new ClipData.Item(other()));
        multiple.setClipData(clip);
        Intent[] malformed = {null, selected(Uri.parse("file:///placeholder.png")), multiple,
                new Intent().setData(one()), selected(other())};
        for (Intent bad : malformed) {
            int request = launch().requestCode;
            host.flow.onResult(request, Activity.RESULT_OK, bad);
            until(() -> !review.busy);
            assertTrue(review.status.contains("No writable"));
        }
        access.grants = false;
        host.flow.onResult(launch().requestCode, Activity.RESULT_OK, selected(one()));
        until(() -> !review.busy);
        assertEquals(0, document.opens);
        assertFalse(Files.exists(document.target));
        assertEquals(0, document.deletes);
    }

    @Test public void losingReviewWhilePreparationIsRunningMakesNoChooser() throws Exception {
        ThreadPoolExecutor executor = exportWorker();
        Future<?> stage;
        synchronized (CompanionPhotoCatalog.class) {
            // Preparation cannot finish while we hold the real catalog lookup's monitor.
            // Wait for the staging job to leave the queue before changing the review.
            host.flow.begin(RECEIPT, review);
            stage = stagingWork();
            until(() -> executor.getActiveCount() == 1 && !executor.getQueue().contains(stage));
            assertFalse(stage.isDone());
            review.current = false; // The same filename in another view is not this generation.
        }
        stage.get(15, TimeUnit.SECONDS); // The real worker has posted its completion.
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(Shadows.shadowOf(host).getNextStartedActivityForResult());
        assertNull(activeRequest());
        assertEquals(0, document.opens);
    }

    @Test public void losingHostWithPreparationQueuedMakesNoChooser() throws Exception {
        ThreadPoolExecutor executor = exportWorker();
        CountDownLatch blockerRunning = new CountDownLatch(1);
        CountDownLatch releaseBlocker = new CountDownLatch(1);
        Future<?> blocker = executor.submit(() -> {
            blockerRunning.countDown();
            assertTrue(releaseBlocker.await(15, TimeUnit.SECONDS));
            return null;
        });
        try {
            assertTrue(blockerRunning.await(15, TimeUnit.SECONDS));
            host.flow.begin(RECEIPT, review);
            Future<?> stage = stagingWork();
            assertTrue(executor.getQueue().contains(stage));
            assertEquals(0, executor.getQueue().remainingCapacity());
            controller.pause(); // The real Activity callback cancels the queued preparation.
            assertTrue(stage.isCancelled());
            assertFalse(executor.getQueue().contains(stage));
        } finally {
            releaseBlocker.countDown();
        }
        blocker.get(15, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(Shadows.shadowOf(host).getNextStartedActivityForResult());
        assertNull(activeRequest());
        assertTrue(review.status.contains("canceled"));
        assertEquals(0, document.opens);
    }

    @Test public void destructionRetiresOldRequestWithoutOpeningDestination() throws Exception {
        int code = launch().requestCode;
        host.flow.close();
        host.flow.onResult(code, Activity.RESULT_OK, selected(one()));
        assertEquals(0, document.opens);
        assertFalse(Files.exists(document.target));
    }

    @Test public void chooserAlreadyLaunchedKeepsExactSnapshotAfterPresentationGoesAway()
            throws Exception {
        int code = launch().requestCode;
        review.current = false;
        controller.pause().stop();
        Files.write(original, new byte[]{1, 2, 3});
        host.flow.onResult(code, Activity.RESULT_OK, selected(one()));
        until(() -> org.robolectric.shadows.ShadowToast.getTextOfLatestToast() != null);
        assertEquals(String.valueOf(access.error), "Original PNG saved.",
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        assertEquals("Choose where to save the PNG on the game screen.", review.status);
        assertArrayEquals(pixels, Files.readAllBytes(document.target));
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(original));
        controller.start().resume();
    }

    @Test public void closeFailureDoesNotClaimSuccessOrDeleteDestination() throws Exception {
        host.flow.close();
        host.flow = new CompanionPhotoExportFlow(host, () -> host.foreground, new Access() {
            @Override public OutputStream open(Activity host, Uri uri, CancellationSignal signal)
                    throws IOException {
                return new java.io.FilterOutputStream(super.open(host, uri, signal)) {
                    @Override public void close() throws IOException {
                        super.close();
                        throw new IOException("Synthetic provider could not finalize document");
                    }
                };
            }
        });
        host.flow.onResult(launch().requestCode, Activity.RESULT_OK, selected(one()));
        until(() -> !review.busy);
        assertTrue(review.status.contains("may contain an incomplete file"));
        assertFalse(review.status.contains("saved"));
        assertEquals(1, document.opens);
        assertEquals(0, document.deletes);
    }

    @Test public void partialWritePreservesOriginalAndAllowsAnExplicitRetry() throws Exception {
        host.flow.close();
        host.flow = new CompanionPhotoExportFlow(host, () -> host.foreground, new Access() {
            @Override public OutputStream open(Activity host, Uri uri, CancellationSignal signal)
                    throws IOException {
                OutputStream out = super.open(host, uri, signal);
                if (document.opens != 1) return out;
                return new java.io.FilterOutputStream(out) {
                    @Override public void write(byte[] bytes, int offset, int size) throws IOException {
                        out.write(bytes, offset, Math.min(12, size));
                        throw new IOException("Synthetic provider stopped mid-write");
                    }
                };
            }
        });
        int failed = launch().requestCode;
        host.flow.onResult(failed, Activity.RESULT_OK, selected(one()));
        until(() -> !review.busy);
        assertTrue(review.status.contains("may contain an incomplete file"));
        assertArrayEquals(java.util.Arrays.copyOf(pixels, 12), Files.readAllBytes(document.target));
        assertArrayEquals(pixels, Files.readAllBytes(original));
        assertEquals(0, document.deletes);
        assertNull(activeRequest());

        int retry = launch().requestCode;
        assertNotEquals(failed, retry);
        host.flow.onResult(failed, Activity.RESULT_OK, selected(one()));
        assertEquals(1, document.opens);
        host.flow.onResult(retry, Activity.RESULT_OK, selected(one()));
        until(() -> !review.busy);
        assertEquals("Original PNG saved.", review.status);
        assertArrayEquals(pixels, Files.readAllBytes(document.target));
        assertArrayEquals(pixels, Files.readAllBytes(original));
        assertEquals(2, document.opens);
        assertEquals(0, document.deletes);
    }

    private ThreadPoolExecutor exportWorker() throws Exception {
        java.lang.reflect.Field worker = CompanionPhotoExportFlow.class.getDeclaredField("worker");
        worker.setAccessible(true);
        return (ThreadPoolExecutor) worker.get(host.flow);
    }

    private Object activeRequest() throws Exception {
        java.lang.reflect.Field active = CompanionPhotoExportFlow.class.getDeclaredField("active");
        active.setAccessible(true);
        return active.get(host.flow);
    }

    private Future<?> stagingWork() throws Exception {
        Object request = activeRequest();
        assertNotNull(request);
        java.lang.reflect.Field work = request.getClass().getDeclaredField("work");
        work.setAccessible(true);
        Future<?> stage = (Future<?>) work.get(request);
        assertNotNull(stage);
        return stage;
    }
}
