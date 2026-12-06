package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.ImageView;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE, shadows = CompanionBackgroundIdleTest.Demand.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class CompanionBackgroundIdleTest {
    @Implements(CompanionPresentation.class)
    public static class Demand extends ShadowDialog {
        static int polls, changes, retiredTransitions;
        static boolean map;
        static String png;
        @Implementation protected static int nativeState() { ++polls; return -1; }
        @Implementation protected static void nativeSetMapRequested(boolean wanted) { ++changes; map = wanted; }
        @Implementation protected static void nativeCancelMapTransition(long id) { ++retiredTransitions; }
        @Implementation protected static long nativeLatestScreenshot() { return 0; }
        @Implementation protected static String nativeScreenshotResult(long id) { return id == 72 ? png : null; }
        @Implementation protected static long nativeGamePictureEpoch() { return 0; }
    }

    private CompanionPresentation dialog;
    private void make(int tab, boolean foreground) {
        Demand.polls = Demand.changes = Demand.retiredTransitions = 0;
        Demand.map = false;
        Demand.png = null;
        Context ctx = RuntimeEnvironment.getApplication();
        dialog = new CompanionPresentation(ctx, ctx.getSystemService(DisplayManager.class).getDisplay(0), tab);
        dialog.setActivityForeground(foreground); // Same order as GameActivity, before show.
        dialog.onCreate(null);
        dialog.onStart();
    }
    @After public void stop() { if (dialog != null) dialog.onStop(); }
    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private void put(String name, Object value) throws Exception { field(name).set(dialog, value); }
    private Object get(String name) throws Exception { return field(name).get(dialog); }
    private void call(String name, Class<?>[] args, Object... values) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, args);
        m.setAccessible(true);
        m.invoke(dialog, values);
    }
    private void assertWindow(boolean awake) {
        int flags = dialog.getWindow().getAttributes().flags;
        assertEquals(awake, (flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
        assertEquals(!awake, (flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
    }
    @Test public void pausedMapStopsDemandAndPollingUntilActualResume() throws Exception {
        make(0, false);
        Runnable poll = (Runnable)get("poll");
        Handler handler = (Handler)get("handler");
        assertWindow(false);
        assertFalse(Demand.map);
        assertFalse(handler.hasCallbacks(poll));
        poll.run();
        assertEquals(0, Demand.polls);
        dialog.setActivityForeground(true);
        dialog.setActivityForeground(true);
        assertWindow(true);
        assertTrue(Demand.map);
        assertEquals(1, Demand.changes);
        assertTrue(handler.hasCallbacks(poll));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, Demand.polls);
        put("nativeMapVisible", true);
        put("nativeMapFrameTime", 10L);
        put("nativeMapRequest", 42L);
        put("mapTransitionRequest", 81L);
        put("mapInputReady", true);
        ImageView map = (ImageView)get("nativeMapView");
        Field gesture = map.getClass().getDeclaredField("gestureActive");
        gesture.setAccessible(true);
        gesture.setBoolean(map, true);
        dialog.setActivityForeground(false);
        assertWindow(false);
        assertFalse(Demand.map);
        assertEquals(0, dialog.selectedTab());
        assertEquals(0L, get("nativeMapFrameTime"));
        assertEquals(0L, get("nativeMapRequest"));
        assertEquals(false, get("mapInputReady"));
        assertFalse(gesture.getBoolean(map));
        assertEquals(1, Demand.retiredTransitions);
        poll.run(); // Even a runnable removed too late must not sample or requeue.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        assertEquals(1, Demand.polls);
        assertFalse(handler.hasCallbacks(poll));
        dialog.setActivityForeground(true);
        assertTrue(Demand.map);
        assertTrue(handler.hasCallbacks(poll));
        // A late worker result from the previous foreground cannot arm the map.
        call("publishMapFrame", new Class<?>[]{long.class, int.class, Bitmap.class, long.class,
                long.class,long.class,long.class,int.class,long.class}, 42L,0,
                Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888), 100L,0L,0L,0L,0,100L);
        assertNull(map.getDrawable());
        assertEquals(false, get("mapInputReady"));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2, Demand.polls);
    }

    @Test public void pausedJournalCallbackCannotReplaceRecordedProgress() throws Exception {
        assertJournalRetiredAcrossPause(false);
    }

    @Test public void resumedJournalRejectsCallbackFromBeforePause() throws Exception {
        assertJournalRetiredAcrossPause(true);
    }

    private void assertJournalRetiredAcrossPause(boolean resumeBeforeDelivery) throws Exception {
        make(1, true);
        put("gameState", 0);
        Class<?>[] args = {int.class, String.class, String.class};
        int old = (int)get("gameDataGeneration");
        call("publishCompanionData", args, old, "1{\"gems\":17}", "{\"area\":\"cc\"}");
        assertEquals(true, get("journalLive"));
        assertNotNull(get("metricPayload"));
        dialog.setActivityForeground(false);
        if (resumeBeforeDelivery) dialog.setActivityForeground(true);
        call("publishCompanionData", args, old, "1{\"gems\":33}", "{\"area\":\"ed\"}");
        assertEquals(17, ((JSONObject)get("journal")).getInt("gems"));
        assertEquals(false, get("journalLive"));
        assertNull(get("metricPayload"));
        if (!resumeBeforeDelivery) dialog.setActivityForeground(true);
        int fresh = (int)get("gameDataGeneration");
        call("publishCompanionData", args, fresh, "1{\"gems\":41}", "{\"area\":\"go\"}");
        assertEquals(41, ((JSONObject)get("journal")).getInt("gems"));
        assertEquals(true, get("journalLive"));
        assertNotNull(get("metricPayload"));
    }

    @Test public void pausingCameraRetiresPreviewNotSavedPhotoOrPendingReceipt() throws Exception {
        make(3, true);
        put("cameraRequest", 39L);
        put("cameraPictureEpoch", 24L);
        put("screenshotRequest", 72L);
        put("reviewedPhoto", "existing.png");
        ImageView preview = (ImageView)get("cameraPreview");
        preview.setImageBitmap(Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888));
        Object saved = preview.getDrawable();
        dialog.setActivityForeground(false);
        assertEquals(3, dialog.selectedTab());
        assertEquals("existing.png", get("reviewedPhoto"));
        assertSame(saved, preview.getDrawable());
        assertEquals(0L, get("cameraPictureEpoch"));
        assertEquals(0L, get("cameraRequest"));
        assertEquals(72L, get("screenshotRequest"));
        Demand.png = ""; // Writer reports failure while hidden, no real filesystem/PNG.
        dialog.setActivityForeground(true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0L, get("screenshotRequest"));
        assertSame(saved, preview.getDrawable());
    }
}
