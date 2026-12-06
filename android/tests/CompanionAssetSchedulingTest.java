// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Looper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
        static volatile boolean partial;

        @Implementation protected static byte[] nativeTalismanText() { return null; }
        @Implementation protected static String nativeJournal() { return "1" + JOURNAL; }
        @Implementation protected static String nativeMetrics() { return METRICS; }
        @Implementation protected static byte[][] nativeMenuArt() {
            artCalls.incrementAndGet();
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
            return partial ? new byte[23][] : null;
        }
    }

    @Before public void setUp() throws Exception {
        Sampler.artStarted = new CountDownLatch(1);
        Sampler.releaseArt = new CountDownLatch(1);
        Sampler.artCalls = new AtomicInteger();
        Sampler.partial = false;
        Context app = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(app, app.getSystemService(DisplayManager.class).getDisplay(0), 2);
        view.onCreate(null);
        field("gameState").setInt(view, 0);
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
        Sampler.partial = true;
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
}
