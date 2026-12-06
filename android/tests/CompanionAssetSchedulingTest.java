// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.os.Looper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionAssetSchedulingTest.Sampler.class)
public class CompanionAssetSchedulingTest {
    private CompanionPresentation view;
    private boolean stopped;
    private static final String JOURNAL = "{\"availableMissions\":[\"ep02\"]}";
    private static final String METRICS = "{\"area\":\"fixture\",\"values\":[60,100,40,2,10,37]}";

    @Implements(CompanionPresentation.class)
    public static class Sampler extends ShadowDialog {
        static CountDownLatch artStarted, releaseArt;
        static AtomicInteger artCalls;
        static volatile byte[][] images;
        static volatile int lastMask;

        @Implementation protected static byte[] nativeTalismanText() { return null; }
        @Implementation protected static String nativeJournal() { return "1" + JOURNAL; }
        @Implementation protected static String nativeMetrics() { return METRICS; }
        @Implementation protected static byte[][] nativeMenuArt(int missingSlots) {
            artCalls.incrementAndGet();
            lastMask = missingSlots;
            artStarted.countDown();
            // JNI reads may finish after shutdownNow interrupts their Java wrapper.
            boolean interrupted = false;
            for (;;) {
                try {
                    if (!releaseArt.await(20, TimeUnit.SECONDS)) throw new AssertionError("art gate timed out");
                    break;
                } catch (InterruptedException e) { interrupted = true; }
            }
            if (interrupted) Thread.currentThread().interrupt();
            return images;
        }
    }

    @Before public void setUp() throws Exception {
        Sampler.artStarted = new CountDownLatch(1);
        Sampler.releaseArt = new CountDownLatch(1);
        Sampler.artCalls = new AtomicInteger();
        Sampler.images = null;
        Context app = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(app, app.getSystemService(DisplayManager.class).getDisplay(0), 2);
        view.onCreate(null);
        field("gameState").setInt(view, 0);
        field("viewfinderStarted").setBoolean(view, true);
        field("activityForeground").setBoolean(view, true);
    }

    @After public void tearDown() {
        Sampler.releaseArt.countDown();
        if (!stopped) view.onStop();
    }

    private static Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private void call(String name, long time) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, long.class);
        m.setAccessible(true);
        m.invoke(view, time);
    }

    private void awaitQueue(String name) throws Exception {
        ((ExecutorService) field(name).get(view)).submit(() -> {}).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void liveSamplePublishesWhileGearArtIsStillBlockedAndFailedReadBacksOff() throws Exception {
        call("loadPageAssets", 1000);
        assertTrue("stalled art was never requested", Sampler.artStarted.await(5, TimeUnit.SECONDS));
        call("pollCompanionData", 1000);
        awaitQueue("worker");
        assertEquals("live journal must arrive before the art gate opens", JOURNAL, field("journalPayload").get(view));
        assertEquals("live gauge sample must arrive before the art gate opens", 37, field("liveGems").getInt(view));
        assertTrue(field("artLoading").getBoolean(view));
        call("loadPageAssets", 2000);
        Sampler.releaseArt.countDown();
        awaitQueue("assetWorker");
        assertEquals("only one simultaneous art request", 1, Sampler.artCalls.get());
        assertFalse(field("artLoading").getBoolean(view));
        assertNull(field("gearArt").get(view));
        long retry = field("artRetry").getLong(view);
        assertTrue(retry > 0);
        call("loadPageAssets", retry - 1);
        awaitQueue("assetWorker");
        assertEquals("retry before backoff", 1, Sampler.artCalls.get());
        call("loadPageAssets", retry);
        awaitQueue("assetWorker");
        assertEquals("failed bundle should be retried", 2, Sampler.artCalls.get());
    }

    @Test public void delayedArtCompletionAfterStopDoesNotMutateDismissedPresentation() throws Exception {
        Sampler.images = icons(2);
        call("loadPageAssets", 1);
        assertTrue(Sampler.artStarted.await(5, TimeUnit.SECONDS));
        ExecutorService assets = (ExecutorService) field("assetWorker").get(view);
        view.onStop();
        stopped = true;
        Sampler.releaseArt.countDown();
        assertTrue("asset reader should shut down", assets.awaitTermination(5, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull("late artwork must not be retained", field("gearArt").get(view));
        assertEquals("late callback must not schedule a retry", 0L, field("artRetry").getLong(view));
    }

    // Generated local fixture; no game assets or guest required.
    private static byte[][] icons(int... slots) {
        Bitmap pixel = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        pixel.eraseColor(0xffa02040);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(pixel.compress(Bitmap.CompressFormat.PNG, 100, out));
        byte[][] bundle = new byte[23][];
        for (int slot : slots) bundle[slot] = out.toByteArray();
        return bundle;
    }

    @Test public void openGearRecoversEmptyThenPartialArtOnJournalPollWithoutRepeatingGoodSlots() throws Exception {
        Sampler.releaseArt.countDown();
        Sampler.images = new byte[23][]; // JNI can return this before an archive is readable.
        call("pollCompanionData", 1000);
        awaitQueue("worker");
        awaitQueue("assetWorker");
        assertNull(field("gearArt").get(view));
        long due = field("artRetry").getLong(view);
        Sampler.images = icons(2);
        call("pollCompanionData", due);
        awaitQueue("worker");
        awaitQueue("assetWorker");
        Bitmap first = ((Bitmap[])field("gearArt").get(view))[2];
        assertNotNull(first);
        Sampler.images = icons(22);
        // Advance beyond both the asset backoff and the live journal's 250 ms cadence.
        call("pollCompanionData", due + 30000);
        awaitQueue("worker");
        awaitQueue("assetWorker");
        assertEquals("retired slot not requested again", 0, Sampler.lastMask & (1 << 2));
        assertNotEquals(0, Sampler.lastMask & (1 << 22));
        Bitmap[] art = (Bitmap[])field("gearArt").get(view);
        assertSame(first, art[2]);
        assertNotNull(art[22]);
        call("loadPageAssets", due + 90000);
        awaitQueue("assetWorker");
        assertEquals("permanent holes must not trigger endless archive reads", 3, Sampler.artCalls.get());
    }

    @Test public void fullBundleStopsEarlyAndHiddenOrBackgroundGearDoesNotRetry() throws Exception {
        Sampler.releaseArt.countDown();
        call("loadPageAssets", 1000);
        awaitQueue("assetWorker");
        long due = field("artRetry").getLong(view);
        field("tab").setInt(view, 1);
        call("loadPageAssets", due);
        field("tab").setInt(view, 2);
        view.setActivityForeground(false);
        call("loadPageAssets", due);
        awaitQueue("assetWorker");
        assertEquals(1, Sampler.artCalls.get());
        field("activityForeground").setBoolean(view, true);
        Sampler.images = icons(2);
        Arrays.fill(Sampler.images, 2, 23, Sampler.images[2]);
        call("loadPageAssets", due);
        awaitQueue("assetWorker");
        call("loadPageAssets", due + 90000);
        awaitQueue("assetWorker");
        assertEquals("no further reads after all slots decode", 2, Sampler.artCalls.get());
    }

    @Test public void pauseAndResumeWhileWorkerIsBlockedDiscardsOldVisit() throws Exception {
        Sampler.images = icons(2);
        call("loadPageAssets", 1000);
        assertTrue(Sampler.artStarted.await(5, TimeUnit.SECONDS));
        view.setActivityForeground(false);
        field("activityForeground").setBoolean(view, true); // Same panel is foreground again.
        Sampler.releaseArt.countDown();
        awaitQueue("assetWorker");
        assertNull("previous visit cannot install stale icons", field("gearArt").get(view));
        assertEquals(0, field("gearArtAttempts").getInt(view));
        call("loadPageAssets", 2000);
        awaitQueue("assetWorker");
        assertNotNull(((Bitmap[])field("gearArt").get(view))[2]);
    }
}
