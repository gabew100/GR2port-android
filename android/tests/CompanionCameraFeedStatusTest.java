// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionCameraFeedStatusTest.Demand.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class CompanionCameraFeedStatusTest {
    private static final long EPOCH = 7L;
    private static final String WAITING = "Waiting for game view";
    private static final String PAUSED = "Game view paused";
    private static final String INTERRUPTED = "Game view interrupted. Waiting for a fresh frame.";
    private static final String TIMED_OUT = "Game view request timed out. Retrying…";

    @Implements(CompanionPresentation.class)
    public static class Demand extends ShadowDialog {
        static int requests, cancels;
        @Implementation protected static long nativeRequestPreview() { ++requests; return 0; }
        @Implementation protected static void nativeCancelCameraPreviews() { ++cancels; }
        @Implementation protected static long nativeLatestScreenshot() { return 0; }
    }

    private CompanionPresentation ui;

    @Before public void start() throws Exception {
        Demand.requests = Demand.cancels = 0;
        Context context = RuntimeEnvironment.getApplication();
        ui = new CompanionPresentation(context, context.getSystemService(DisplayManager.class).getDisplay(0), 3);
        ui.onCreate(null);
        ui.onStart();
        set("gameState", 4);
        ui.setActivityForeground(true);
    }

    @After public void stop() { ui.onStop(); }

    @Test public void actualHostPauseIsVisibleEvenBeforeThereIsAPictureEpoch() throws Exception {
        assertEquals(WAITING, status());
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, statusLabel().getAccessibilityLiveRegion());
        assertEquals(0L, get("cameraPictureEpoch"));
        ui.setActivityForeground(false);
        assertEquals(PAUSED, status());
        assertNull(image().getDrawable());
        assertEquals(0, Demand.requests);

        ui.setActivityForeground(true);
        assertEquals(WAITING, status());
        epoch(EPOCH);
        accept(17L, 1000L);
        assertEquals(View.GONE, statusLabel().getVisibility());
        ui.setActivityForeground(false);
        assertEquals(PAUSED, status());
        assertNull(image().getDrawable());
        ui.setActivityForeground(true);
        assertEquals(WAITING, status());
        assertEquals(0, Demand.requests); // Label transitions do not request frames.
    }

    @Test public void onlyAnAcceptedFrameCanTurnWaitingIntoInterruptedForItsScope() throws Exception {
        epoch(EPOCH);
        set("cameraRequest", 10L);
        publish(10L, bitmap(), 500L, EPOCH + 1, 600L);
        assertEquals(WAITING, status());
        assertNull(image().getDrawable());

        publish(10L, bitmap(), 500L, EPOCH, 3500L); // Already expired when delivered to UI.
        assertEquals(WAITING, status());
        assertNull(image().getDrawable());
        accept(11L, 3600L);
        assertEquals(View.GONE, statusLabel().getVisibility());
        refresh(6600L);
        assertEquals(View.VISIBLE, statusLabel().getVisibility());
        assertEquals(INTERRUPTED, status());
        assertNull(image().getDrawable());

        epoch(0L); // Heartbeat loss while the Android host is still foregrounded.
        assertEquals(INTERRUPTED, status());
        epoch(EPOCH);
        assertEquals(INTERRUPTED, status());
        accept(12L, 6800L);
        assertEquals(View.GONE, statusLabel().getVisibility());

        epoch(EPOCH + 1); // A different native scope has no accepted frame yet.
        assertEquals(WAITING, status());
        assertNull(image().getDrawable());
        call("showPage", new Class<?>[]{int.class}, 0);
        call("showPage", new Class<?>[]{int.class}, 3);
        assertEquals(WAITING, status());
        assertEquals(0, Demand.requests);
    }

    @Test public void zeroAndNullAreAmbiguousUntilNonzeroRequestActuallyExpires() throws Exception {
        epoch(EPOCH);
        poll(1000L); // Native returns zero without a request.
        assertEquals(1, Demand.requests);
        assertEquals(2000L, get("nextCameraFrame"));
        assertEquals(WAITING, status());

        set("cameraRequest", 23L);
        set("cameraRequestTime", 2100L);
        publish(23L, null, 0, 0, 2200L);
        assertEquals(23L, get("cameraRequest"));
        refresh(5099L);
        assertEquals(WAITING, status());
        poll(5100L);
        assertEquals(TIMED_OUT, status());
        assertEquals(1, Demand.cancels);
        assertEquals(0L, get("cameraRequest"));
        assertEquals(6100L, get("nextCameraFrame"));
        poll(6099L);
        assertEquals(1, Demand.requests);
        poll(6100L);
        assertEquals(2, Demand.requests);
        assertEquals(TIMED_OUT, status()); // Refusal neither clears nor invents a timeout.

        accept(24L, 7200L);
        assertEquals(View.GONE, statusLabel().getVisibility());
        refresh(10200L);
        assertEquals(INTERRUPTED, status()); // A newer accepted frame retired the old timeout.
    }

    @Test public void reviewKeepsItsOwnLabelAndReturningStartsFramingFresh() throws Exception {
        epoch(EPOCH);
        accept(31L, 1100L);
        final String name = "CUSA03694_20261206_231000_123_game_000031.png";
        @SuppressWarnings("unchecked") List<String> receipts = (List<String>) get("photoReceipts");
        receipts.add(name); // Synthetic receipt only; the fixture does not read user files.
        call("openSavedPhoto", new Class<?>[]{String.class}, name);
        assertEquals(name, get("reviewedPhoto"));
        String reviewLabel = status();
        assertTrue(reviewLabel.startsWith("Opening saved photo"));
        refresh(5100L);
        assertEquals(reviewLabel, status());
        call("returnToLiveCamera", new Class<?>[0]);
        assertEquals(WAITING, status());

        call("openSavedPhoto", new Class<?>[]{String.class}, name);
        ui.setActivityForeground(false);
        assertEquals(reviewLabel, status());
        ui.setActivityForeground(true);
        assertEquals(reviewLabel, status());
        assertEquals(0, Demand.requests);
    }

    private static Bitmap bitmap() { return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888); }

    private void accept(long id, long time) throws Exception {
        set("cameraRequest", id);
        set("cameraRequestTime", time);
        publish(id, bitmap(), time, EPOCH, time);
        assertNotNull(image().getDrawable());
    }

    private void publish(long id, Bitmap bitmap, long source, long epoch, long now) throws Exception {
        call("publishCameraFrame", new Class<?>[]{long.class, Bitmap.class, long.class, long.class, long.class},
                id, bitmap, source, epoch, now);
    }

    private TextView statusLabel() throws Exception { return (TextView) get("cameraPreviewStatus"); }
    private String status() throws Exception { return statusLabel().getText().toString(); }
    private ImageView image() throws Exception { return (ImageView) get("cameraPreview"); }
    private void epoch(long epoch) throws Exception { call("updateCameraPictureEpoch", new Class<?>[]{long.class}, epoch); }
    private void refresh(long now) throws Exception { call("updateCameraPreview", new Class<?>[]{long.class}, now); }
    private void poll(long now) throws Exception { call("pollCamera", new Class<?>[]{long.class}, now); }

    private void call(String name, Class<?>[] arguments, Object... values) throws Exception {
        Method method = CompanionPresentation.class.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        method.invoke(ui, values);
    }

    private Field field(String name) throws Exception {
        Field field = CompanionPresentation.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private Object get(String name) throws Exception { return field(name).get(ui); }
    private void set(String name, Object value) throws Exception { field(name).set(ui, value); }
}
