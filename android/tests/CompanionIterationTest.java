// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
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
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE, qualifiers = "w620dp-h540dp")
public class CompanionIterationTest {
    private CompanionPresentation view;
    @Before public void create() { create(0); }
    private void create(int tab) {
        Context app = RuntimeEnvironment.getApplication();
        DisplayManager manager = app.getSystemService(DisplayManager.class);
        view = new CompanionPresentation(app, manager.getDisplay(0), tab);
        view.onCreate(null);
    }
    @After public void stop() { if (view != null) view.onStop(); }
    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private Object get(String name) throws Exception { return field(name).get(view); }
    private void set(String name, Object data) throws Exception { field(name).set(view, data); }
    private Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(view, args);
    }
    private void page(int tab) throws Exception {
        call("showPage", new Class<?>[]{int.class}, tab);
        if (tab == 3) set("cameraPictureEpoch", 1L); // Synthetic verified render source.
    }
    private void journal(String json) throws Exception { call("updateJournal", new Class<?>[]{String.class}, json); }
    private void metrics(String json) throws Exception { call("updateMetrics", new Class<?>[]{String.class}, json); }
    private String text(String name) throws Exception { return ((TextView) get(name)).getText().toString(); }

    @Test public void savedTabOpensAndReselectDoesNotResetPage() throws Exception {
        view.onStop();
        create(3);
        assertEquals(3, view.selectedTab());
        ImageView preview = (ImageView) get("cameraPreview");
        assertNotNull(preview);
        page(3);
        assertSame(preview, get("cameraPreview"));
    }

    @Test public void liveMapFrameLosesInputWhenStale() throws Exception {
        set("gameState", 32 | 64 | 2048);
        set("nativeMapVisible", true);
        set("nativeMapFrameMode", 32 | 64 | 2048);
        set("nativeMapFrameTime", 100L);
        call("updateMapInput", new Class<?>[]{long.class}, 199L);
        assertTrue(((Button) get("zoomInButton")).isEnabled());
        call("updateMapInput", new Class<?>[]{long.class}, 600L);
        assertFalse(((Button) get("zoomInButton")).isEnabled());
        assertEquals("Showing last map frame", text("nativeMapStatus"));
    }

    @Test
    @Config(sdk = {33, 35}, shadows = CancelDragRecorder.class)
    public void accessibilityReflectsLiveDistrictStaleFrameAndWorldMap() throws Exception {
        final int district = 32 | 64 | 2048, world = 32 | 64 | 256;
        View status = (View) get("nativeMapStatus");
        View map = (View) get("nativeMapView");
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, status.getAccessibilityLiveRegion());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, map.getImportantForAccessibility());
        view.setActivityForeground(true);
        Bitmap frame = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
        set("nativeMapVisible", true);
        set("gameState", district);
        set("nativeMapRequest", 1L);
        CancelDragRecorder.mapPage = 21L;
        CancelDragRecorder.mapView = 22L;
        publishStampedMap(1L, district, frame, 100L, 21L, 22L, 23L, 100L);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, map.getImportantForAccessibility());
        assertTrue(map.getContentDescription().toString().contains("District map"));
        assertEquals(View.GONE, status.getVisibility());

        call("updateMapInput", new Class<?>[]{long.class}, 600L);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, map.getImportantForAccessibility());
        assertNull(map.getContentDescription());
        assertEquals(View.VISIBLE, status.getVisibility());
        assertEquals("Showing last map frame", text("nativeMapStatus"));

        set("gameState", world);
        set("nativeMapRequest", 2L);
        CancelDragRecorder.mapView = 24L;
        publishStampedMap(2L, world, frame, 610L, 21L, 24L, 25L, 610L);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, map.getImportantForAccessibility());
        assertTrue(map.getContentDescription().toString().contains("World map"));
        assertFalse(map.getContentDescription().toString().contains("waypoint"));
    }

    @Test public void switchingFromDistrictToWorldCancelsAnInFlightTouch() throws Exception {
        int district = 32 | 64 | 2048;
        int world = 32 | 64 | 256;
        View map = openMap(district, 100L);
        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 120, 90));

        set("gameState", world);
        call("updateMapInput", new Class<?>[]{long.class}, 160L);
        assertFalse(((Button) get("zoomInButton")).isEnabled());
        assertFalse(touch(map, MotionEvent.ACTION_MOVE, 145, 90));

        assertSame(map, openMap(world, 170L));
        // The old finger-up must not reach nativeMapTap, even over the new live frame.
        assertTrue(touch(map, MotionEvent.ACTION_UP, 120, 90));
    }

    @Test public void switchingMapModeRetiresThePreviousCaptureWithoutWaitingForTimeout() throws Exception {
        int district = 32 | 64 | 2048;
        int world = 32 | 64 | 256;
        openMap(district, 100L);
        set("nativeMapRequest", 35L);
        set("nativeMapRequestTime", 105L);
        set("nativeMapRequestMode", district);
        set("nativeMapRequestWidth", 240);
        set("nativeMapRequestHeight", 180);
        set("nativeMapRequestCrop", true);
        set("nativeMapLoading", true); // A short worker read is still in flight.
        call("pollNativeMap", new Class<?>[]{long.class}, 130L);
        assertEquals("Keep the request while still on District", 35L, get("nativeMapRequest"));
        set("gameState", world);
        call("pollNativeMap", new Class<?>[]{long.class}, 131L);
        assertEquals("The District request cannot hold up World", 0L, get("nativeMapRequest"));
        call("updateMapInput", new Class<?>[]{long.class}, 131L);
        Bitmap bitmap = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
        publishMap(35L, district, bitmap, 132L, 132L);
        assertEquals(100L, get("nativeMapFrameTime"));
        assertFalse((boolean) get("mapInputReady"));
        assertFalse((boolean) get("nativeMapLoading"));
        set("nativeMapRequest", 36L);
        set("nativeMapRequestCrop", false);
        publishMap(36L, world, bitmap, 140L, 140L);
        assertEquals(world, get("nativeMapFrameMode"));
        assertEquals(140L, get("nativeMapFrameTime"));
        assertTrue((boolean) get("mapInputReady"));
    }

    @Test public void resizedMapDoesNotPublishTheOldSizedRequest() throws Exception {
        int district = 32 | 64 | 2048;
        ImageView map = openMap(district, 100L);
        var oldImage = map.getDrawable();
        set("nativeMapRequest", 42L);
        set("nativeMapRequestWidth", 240);
        set("nativeMapRequestHeight", 180);
        set("nativeMapRequestCrop", true);
        Bitmap bitmap = Bitmap.createBitmap(160, 96, Bitmap.Config.ARGB_8888);
        map.layout(0, 0, 180, 124);
        publishMap(42L, district, bitmap, 125L, 130L);
        assertSame(oldImage, map.getDrawable());
        assertEquals(100L, get("nativeMapFrameTime"));
        assertEquals(0L, get("nativeMapRequest"));

        set("nativeMapRequest", 43L);
        set("nativeMapRequestWidth", 180);
        set("nativeMapRequestHeight", 124);
        publishMap(43L, district, bitmap, 145L, 150L);
        assertNotSame(oldImage, map.getDrawable());
        assertEquals(145L, get("nativeMapFrameTime"));
        assertTrue((boolean) get("mapInputReady"));
    }

    @Test public void delayedMapCallbackDoesNotMakeAnExpiredFrameInteractive() throws Exception {
        int district = 32 | 64 | 2048;
        ImageView map = openMap(district, 100L);
        var oldImage = map.getDrawable();
        Bitmap bitmap = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
        set("nativeMapRequest", 38L);
        publishMap(38L, district, bitmap, 130L, 630L);
        assertSame(oldImage, map.getDrawable());
        assertEquals(100L, get("nativeMapFrameTime"));
        assertFalse((boolean) get("mapInputReady"));
        assertEquals(0L, get("nativeMapRequest"));

        set("nativeMapRequest", 39L);
        publishMap(39L, district, bitmap, 640L, 665L);
        assertNotSame(oldImage, map.getDrawable());
        assertEquals(640L, get("nativeMapFrameTime"));
        assertTrue((boolean) get("mapInputReady"));
    }

    private void publishMap(long request, int mode, Bitmap bitmap, long availableAt, long now) throws Exception {
        publishStampedMap(request, mode, bitmap, availableAt, 0L, 0L, 0L, now);
    }

    private void publishStampedMap(long request, int mode, Bitmap bitmap, long producedAt, long page,
                                   long view, long projection, long now) throws Exception {
        call("publishMapFrame", new Class<?>[]{long.class, int.class, Bitmap.class, long.class,
                long.class, long.class, long.class, int.class, long.class},
                request, mode, bitmap, producedAt, page, view, projection, mode & ~(32 | 64), now);
    }

    @Test public void idleWorldMapSkipsCaptureWithoutThrottlingDistrictOrInteraction() throws Exception {
        int world = 32 | 64 | 256;
        int district = 32 | 64 | 2048;
        View map = openMap(world, 100L);
        assertTrue(idleWorldCaptureWait(130L, world));
        call("pollNativeMap", new Class<?>[]{long.class}, 130L); // Must not call the native capture yet.
        assertFalse(idleWorldCaptureWait(181L, world));
        assertFalse(idleWorldCaptureWait(130L, district)); // Old frame; never block a new view.

        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 95, 100));
        assertTrue((long) get("mapInteractionUntil") > 0L);
        assertFalse(idleWorldCaptureWait(130L, world));
        assertTrue(touch(map, MotionEvent.ACTION_CANCEL, 95, 100));
        set("mapInteractionUntil", 140L);
        assertFalse(idleWorldCaptureWait(130L, world));
        assertTrue(idleWorldCaptureWait(150L, world));
        set("objectiveUntil", 230L);
        assertFalse(idleWorldCaptureWait(150L, world));
        openMap(district, 170L);
        set("objectiveUntil", 0L);
        assertFalse("Live District tracking must not slow down", idleWorldCaptureWait(180L, district));
    }

    private boolean idleWorldCaptureWait(long now, int mode) throws Exception {
        return (boolean) call("waitForIdleWorldCapture", new Class<?>[]{long.class, int.class}, now, mode);
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void staleMapCancelsAnInFlightPinchUntilTheNextTouch() throws Exception {
        CancelDragRecorder.calls = 0;
        int district = 32 | 64 | 2048;
        View map = openMap(district, 100L);
        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 90, 100));
        assertTrue(twoFingers(map, MotionEvent.ACTION_POINTER_DOWN |
                (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT), 90, 140, 10));
        assertTrue(twoFingers(map, MotionEvent.ACTION_MOVE, 40, 190, 20));
        Field detector = map.getClass().getDeclaredField("zoom");
        detector.setAccessible(true);
        ScaleGestureDetector zoom = (ScaleGestureDetector) detector.get(map);
        var simulated = Shadows.shadowOf(zoom);
        assertEquals(MotionEvent.ACTION_MOVE, simulated.getOnTouchEventMotionEvent().getActionMasked());
        assertTrue(simulated.getListener().onScaleBegin(zoom));

        call("updateMapInput", new Class<?>[]{long.class}, 600L);
        assertEquals("The stale map must cancel the pinch detector", MotionEvent.ACTION_CANCEL,
                simulated.getOnTouchEventMotionEvent().getActionMasked());
        assertEquals("Cancellation must also discard queued native pan motion", 1, CancelDragRecorder.calls);
        assertSame(map, openMap(district, 610L));
        // Reset the shadow's stored MotionEvent reference before Android reuses its object.
        simulated.reset();
        assertTrue(twoFingers(map, MotionEvent.ACTION_MOVE, 20, 210, 30));
        assertNull("Old fingers cannot reach the detector on the new frame",
                simulated.getOnTouchEventMotionEvent());
        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 90, 100));
        assertEquals("A fresh gesture still reaches the detector", MotionEvent.ACTION_DOWN,
                simulated.getOnTouchEventMotionEvent().getActionMasked());
    }

    @Implements(CompanionPresentation.class)
    public static class CancelDragRecorder extends ShadowDialog {
        static int calls;
        static int normalReleases;
        static int mapPreviewCancellations, cameraPreviewCancellations;
        static int waypointResult;
        static long objectiveResult, requestedObjectivePage, requestedObjectiveView, cancelledObjective;
        @Implementation protected static long nativeRequestMapObjective(long page, long view) {
            requestedObjectivePage = page;
            requestedObjectiveView = view;
            return 51L;
        }
        @Implementation protected static long nativeMapObjectiveResult(long id) {
            return id == 51L ? objectiveResult : -2L;
        }
        @Implementation protected static void nativeCancelMapObjective(long id) { cancelledObjective = id; }
        static String missionWaypointResult;
        static long canceledMissionWaypoint;
        static final java.util.List<String> missionWaypointActions = new java.util.ArrayList<>();
        static long mapPage, mapView, tappedProjection;
        static long clearPage, clearView, clearProjection;
        @Implementation protected static long nativeClearMapWaypoint(long page, long view, long projection) {
            clearPage = page;
            clearView = view;
            clearProjection = projection;
            return 79L;
        }
        static long transitionId, cancelledTransition;
        static long[] transitionReply;

        @Implementation protected static long nativeRequestMapTransition(int action, long page,
                long view, long projection, float x, float y) {
            if (page != mapPage || view != mapView || projection == 0) return 0;
            actions.add(action);
            return ++transitionId;
        }
        @Implementation protected static long[] nativeMapTransitionResult(long id) {
            if (id != transitionId) return null;
            long[] reply = transitionReply;
            transitionReply = null;
            return reply;
        }
        @Implementation protected static void nativeCancelMapTransition(long id) {
            cancelledTransition = id;
        }
        static boolean dragAccepted = true;
        static final java.util.List<Integer> actions = new java.util.ArrayList<>();
        @Implementation protected static boolean nativeAction(int action) {
            actions.add(action);
            return true;
        }
        @Implementation protected static void nativeCancelMapDrag() { calls++; }
        @Implementation protected static void nativeCancelMapPreviews() { mapPreviewCancellations++; }
        @Implementation protected static void nativeCancelCameraPreviews() { cameraPreviewCancellations++; }
        @Implementation protected static int nativeMapWaypointResult(long request) {
            return waypointResult;
        }
        @Implementation protected static boolean nativeMapFrameIsCurrent(long page, long view) {
            return page == mapPage && view == mapView;
        }
        @Implementation protected static long nativeMapTap(long projection, float x, float y, float radius) {
            tappedProjection = projection;
            return 90L;
        }
        @Implementation protected static long nativeRequestMissionWaypoint(String mission, boolean clear) {
            missionWaypointActions.add((clear ? "clear:" : "set:") + mission);
            return 77L;
        }
        @Implementation protected static String nativeMissionWaypointResult(long request) {
            return missionWaypointResult;
        }
        @Implementation protected static void nativeCancelMissionWaypoint(long request) {
            canceledMissionWaypoint = request;
        }
        @Implementation protected static boolean nativeMapDrag(float x, float y, boolean active) {
            if (!active) normalReleases++;
            return dragAccepted;
        }
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void switchingPagesRetiresOnlyTheDepartingPreviewOwner() throws Exception {
        int district = 32 | 64 | 2048;
        openMap(district, 100L);
        CancelDragRecorder.mapPreviewCancellations = 0;
        CancelDragRecorder.cameraPreviewCancellations = 0;
        set("nativeMapRequest", 31L);
        page(3);
        assertEquals(1, CancelDragRecorder.mapPreviewCancellations);
        assertEquals(0, CancelDragRecorder.cameraPreviewCancellations);
        assertEquals(0L, get("nativeMapRequest"));

        set("cameraRequest", 32L);
        page(0);
        assertEquals(1, CancelDragRecorder.mapPreviewCancellations);
        assertEquals(1, CancelDragRecorder.cameraPreviewCancellations);
        assertEquals(0L, get("cameraRequest"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void sameModeMapFrameCannotSurviveANewPageOrView() throws Exception {
        int district = 32 | 64 | 2048;
        ImageView map = openMap(district, 100L);
        Bitmap bitmap = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
        CancelDragRecorder.mapPage = 1;
        CancelDragRecorder.mapView = 5;
        set("nativeMapRequest", 61L);
        publishStampedMap(61L, district, bitmap, 120L, 1L, 5L, 11L, 140L);
        assertTrue((boolean) get("mapInputReady"));
        var accepted = map.getDrawable();

        CancelDragRecorder.mapView = 7; // World and back during a pending Android callback.
        set("nativeMapRequest", 62L);
        publishStampedMap(62L, district, bitmap, 150L, 1L, 5L, 12L, 155L);
        assertSame(accepted, map.getDrawable());
        assertFalse((boolean) get("mapInputReady"));

        CancelDragRecorder.mapPage = 2; // The district was rebuilt without a Java mode change.
        set("nativeMapRequest", 63L);
        publishStampedMap(63L, district, bitmap, 160L, 1L, 7L, 13L, 165L);
        assertSame(accepted, map.getDrawable());
        set("nativeMapRequest", 64L);
        publishStampedMap(64L, district, bitmap, 170L, 2L, 7L, 14L, 175L);
        assertNotSame(accepted, map.getDrawable());
        assertTrue((boolean) get("mapInputReady"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void tapUsesDisplayedProjectionFromWhenFingerWentDown() throws Exception {
        int district = 32 | 64 | 2048;
        long now = android.os.SystemClock.elapsedRealtime();
        ImageView map = openMap(district, now);
        Bitmap bitmap = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
        CancelDragRecorder.mapPage = 1;
        CancelDragRecorder.mapView = 5;
        CancelDragRecorder.tappedProjection = 0;
        set("nativeMapRequest", 61L);
        publishStampedMap(61L, district, bitmap, now, 1L, 5L, 21L, now);
        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 120, 100));
        set("nativeMapRequest", 62L);
        publishStampedMap(62L, district, bitmap, now, 1L, 5L, 22L, now);
        assertTrue(touch(map, MotionEvent.ACTION_UP, 120, 100));
        assertEquals(21L, CancelDragRecorder.tappedProjection);
        assertEquals(90L, get("mapWaypointRequest"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void rejectedPanDoesNotBecomeADirectionInCompanionViews() throws Exception {
        CancelDragRecorder.dragAccepted = false;
        try {
            for (int mode : new int[]{32 | 64 | 2048, 32 | 64 | 256, 32 | 64 | 1024}) {
                CancelDragRecorder.actions.clear();
                View map = openMap(mode, 100L, (mode & 1024) == 0);
                assertTrue(touch(map, MotionEvent.ACTION_DOWN, 90, 100));
                assertTrue(touch(map, MotionEvent.ACTION_MOVE, 145, 100));
                assertTrue(touch(map, MotionEvent.ACTION_UP, 145, 100));
                assertTrue("A rejected Companion pan must not navigate the game", CancelDragRecorder.actions.isEmpty());
            }
            View pauseMap = openMap(32, 160L);
            assertTrue(touch(pauseMap, MotionEvent.ACTION_DOWN, 90, 100));
            assertTrue(touch(pauseMap, MotionEvent.ACTION_MOVE, 145, 100));
            assertTrue(touch(pauseMap, MotionEvent.ACTION_UP, 145, 100));
            assertEquals("The ordinary pause map still needs digital navigation", 1, CancelDragRecorder.actions.size());
        } finally {
            CancelDragRecorder.dragAccepted = true;
        }
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void waypointNoticeDoesNotCarryOverToAnotherMapView() throws Exception {
        int district = 32 | 64 | 2048 | 4096;
        int world = 32 | 64 | 256 | 4096;
        prepareTransitionFrame(30L, 31L, 32L);
        openMap(district, android.os.SystemClock.elapsedRealtime());
        assertEquals(View.VISIBLE, ((View) get("clearMapWaypoint")).getVisibility());
        call("startMapWaypoint", new Class<?>[]{long.class, boolean.class}, 42L, false);
        assertEquals(View.VISIBLE, ((View) get("waypointConfirmation")).getVisibility());
        assertTrue(((Button) get("worldMapButton")).performClick());
        assertEquals(View.GONE, ((View) get("waypointConfirmation")).getVisibility());

        set("nativeMapFrameView", CancelDragRecorder.mapView = 33L);
        set("nativeMapFrameProjection", 34L);
        CancelDragRecorder.transitionReply = new long[]{1L, 30L, 33L, 34L};
        openMap(world, 140L);
        assertEquals(View.GONE, ((View) get("clearMapWaypoint")).getVisibility());
        CancelDragRecorder.waypointResult = 1;
        set("nextJournalSample", 123L);
        call("pollMapWaypoint", new Class<?>[]{long.class}, 150L);
        assertEquals(0L, get("mapWaypointRequest"));
        assertEquals(0L, get("nextJournalSample"));
        assertEquals(View.GONE, ((View) get("waypointConfirmation")).getVisibility());
        openMap(district, 180L);
        assertEquals(View.GONE, ((View) get("waypointConfirmation")).getVisibility());
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void clearWaypointBindsTheFrameThatIsActuallyDisplayed() throws Exception {
        prepareTransitionFrame(11L, 12L, 13L);
        openMap(32 | 64 | 2048 | 4096, android.os.SystemClock.elapsedRealtime());
        View clear = (View) get("clearMapWaypoint");
        assertTrue(clear.isEnabled());
        assertTrue(clear.performClick());
        assertEquals(11L, CancelDragRecorder.clearPage);
        assertEquals(12L, CancelDragRecorder.clearView);
        assertEquals(13L, CancelDragRecorder.clearProjection);
        assertEquals(79L, get("mapWaypointRequest"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void districtWaypointShowsResultUntilGameChangesMapView() throws Exception {
        openMap(32 | 64 | 2048 | 4096, 100L);
        call("startMapWaypoint", new Class<?>[]{long.class, boolean.class}, 42L, true);
        CancelDragRecorder.waypointResult = 1;
        call("pollMapWaypoint", new Class<?>[]{long.class}, 110L);
        assertEquals("Waypoint cleared", text("waypointConfirmation"));
        assertEquals(View.VISIBLE, ((View) get("waypointConfirmation")).getVisibility());
        openMap(32 | 64 | 1024 | 4096, 140L, false);
        assertEquals(View.GONE, ((View) get("clearMapWaypoint")).getVisibility());
        assertEquals(View.GONE, ((View) get("waypointConfirmation")).getVisibility());
    }

    @Test
    @Config(shadows = CancelDragRecorder.class, qualifiers = "en-rUS-w320dp-h360dp-mdpi")
    public void frenchMapClearDistinguishesPendingFailureAndConfirmedSuccess() throws Exception {
        view.onStop();
        Context app = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(app, app.getSystemService(DisplayManager.class).getDisplay(0),
                CompanionViewState.DEFAULT, 2);
        view.onCreate(null);
        prepareTransitionFrame(11L, 12L, 13L);
        long now = android.os.SystemClock.elapsedRealtime();
        openMap(32 | 64 | 2048 | 4096, now);
        Button clear = (Button) get("clearMapWaypoint");
        assertEquals("Effacer", clear.getText().toString());
        assertEquals("Effacer le point de passage", clear.getContentDescription().toString());
        assertTrue(clear.performClick());
        assertEquals("Effacement du point de passage\u2026", text("waypointConfirmation"));
        assertFalse(clear.isEnabled());
        CancelDragRecorder.waypointResult = 0;
        call("pollMapWaypoint", new Class<?>[]{long.class}, now);
        assertEquals("Effacement du point de passage\u2026", text("waypointConfirmation"));
        CancelDragRecorder.waypointResult = -1;
        call("pollMapWaypoint", new Class<?>[]{long.class}, now + 1);
        assertEquals("Impossible d\u2019effacer le point de passage", text("waypointConfirmation"));
        assertTrue(clear.isEnabled());
        assertTrue(clear.performClick());
        CancelDragRecorder.waypointResult = 1;
        call("pollMapWaypoint", new Class<?>[]{long.class}, now + 2);
        assertEquals("Point de passage effac\u00e9", text("waypointConfirmation"));
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE,
                ((View) get("waypointConfirmation")).getAccessibilityLiveRegion());
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void objectiveShortcutWaitsForDistrictAfterClosingWorldAndItsMenu() throws Exception {
        int world = 32 | 64 | 256;
        int menuOverWorld = world | 1024;
        int district = 32 | 64 | 2048;
        CancelDragRecorder.actions.clear();
        CancelDragRecorder.transitionReply = null;
        CancelDragRecorder.objectiveResult = 0;
        set("nativeMapFramePage", CancelDragRecorder.mapPage = 4L);
        set("nativeMapFrameView", CancelDragRecorder.mapView = 8L);
        set("nativeMapFrameProjection", 32L);
        openMap(menuOverWorld, 100L, false);
        call("showObjective", new Class<?>[0]);
        set("objectiveUntil", 3_000L);
        call("pollMapObjective", new Class<?>[]{long.class}, 110L);
        assertEquals(java.util.List.of(17), CancelDragRecorder.actions);
        assertFalse((boolean) get("mapInputReady"));
        assertEquals("Switching map view…", text("nativeMapStatus"));

        set("nativeMapFrameView", CancelDragRecorder.mapView = 9L);
        set("nativeMapFrameProjection", 33L);
        CancelDragRecorder.transitionReply = new long[]{1L, 4L, 9L, 33L};
        openMap(world, 140L);
        call("pollMapObjective", new Class<?>[]{long.class}, 150L);
        assertEquals(java.util.List.of(17, 17), CancelDragRecorder.actions);
        assertFalse((boolean) get("mapInputReady"));

        set("nativeMapFrameView", CancelDragRecorder.mapView = 10L);
        set("nativeMapFrameProjection", 34L);
        CancelDragRecorder.transitionReply = new long[]{1L, 4L, 10L, 34L};
        openMap(district, 180L);
        call("pollMapObjective", new Class<?>[]{long.class}, 190L);
        assertEquals(java.util.List.of(17, 17), CancelDragRecorder.actions);
        assertEquals(4L, CancelDragRecorder.requestedObjectivePage);
        assertEquals(10L, CancelDragRecorder.requestedObjectiveView);
        assertEquals(51L, get("objectiveRequest"));
        openMap(32 | 64 | 1024, 210L, false); // Guest opened its own objective quick menu.
        call("pollMapObjective", new Class<?>[]{long.class}, 219L);
        assertEquals("No competing Back from the shortcut", java.util.List.of(17, 17), CancelDragRecorder.actions);
        openMap(district, 240L);
        CancelDragRecorder.objectiveResult = 42L;
        call("pollMapObjective", new Class<?>[]{long.class}, 250L);
        assertEquals("An older district image is not proof", 51L, get("objectiveRequest"));
        set("nativeMapFrameProjection", 43L);
        call("pollMapObjective", new Class<?>[]{long.class}, 260L);
        assertEquals(0L, get("objectiveUntil"));
        assertEquals("Objective action applied", text("waypointConfirmation"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void objectiveShortcutRequiresAFreshFrameAndReportsUnavailableOrTimeout() throws Exception {
        int district = 32 | 64 | 2048;
        set("nativeMapFramePage", CancelDragRecorder.mapPage = 5L);
        set("nativeMapFrameView", CancelDragRecorder.mapView = 3L);
        CancelDragRecorder.requestedObjectivePage = 0;
        openMap(district, 100L);
        call("showObjective", new Class<?>[0]);
        set("objectiveUntil", 3_000L);
        call("pollMapObjective", new Class<?>[]{long.class}, 800L);
        assertEquals(0L, CancelDragRecorder.requestedObjectivePage);
        call("pollMapObjective", new Class<?>[]{long.class}, 3_000L);
        assertEquals("Objective map timed out", text("waypointConfirmation"));

        openMap(district, 3_010L);
        call("showObjective", new Class<?>[0]);
        set("objectiveUntil", 6_000L);
        call("pollMapObjective", new Class<?>[]{long.class}, 3_020L);
        CancelDragRecorder.objectiveResult = -1;
        call("pollMapObjective", new Class<?>[]{long.class}, 3_030L);
        assertEquals("Objective unavailable here", text("waypointConfirmation"));
        assertEquals(0L, get("objectiveRequest"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void objectiveShortcutRejectsRebuiltPageAndCancelsOnTabExit() throws Exception {
        int district = 32 | 64 | 2048;
        set("nativeMapFramePage", CancelDragRecorder.mapPage = 6L);
        set("nativeMapFrameView", CancelDragRecorder.mapView = 7L);
        openMap(district, 100L);
        call("showObjective", new Class<?>[0]);
        set("objectiveUntil", 3_000L);
        call("pollMapObjective", new Class<?>[]{long.class}, 110L);
        CancelDragRecorder.objectiveResult = 65L;
        set("nativeMapFrameProjection", 66L);
        set("nativeMapFramePage", CancelDragRecorder.mapPage = 8L);
        call("pollMapObjective", new Class<?>[]{long.class}, 120L);
        assertEquals("Objective action interrupted", text("waypointConfirmation"));

        call("showObjective", new Class<?>[0]);
        set("objectiveUntil", 3_000L);
        call("pollMapObjective", new Class<?>[]{long.class}, 130L);
        CancelDragRecorder.cancelledObjective = 0;
        call("showPage", new Class<?>[]{int.class}, 1);
        assertEquals(51L, CancelDragRecorder.cancelledObjective);
        assertEquals(0L, get("objectiveRequest"));
    }

    private void prepareTransitionFrame(long page, long view, long projection) throws Exception {
        CancelDragRecorder.actions.clear();
        CancelDragRecorder.transitionReply = null;
        set("nativeMapFramePage", CancelDragRecorder.mapPage = page);
        set("nativeMapFrameView", CancelDragRecorder.mapView = view);
        set("nativeMapFrameProjection", projection);
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void acceptedViewSwitchWaitsForNativeAckAndMatchingProjection() throws Exception {
        int district = 32 | 64 | 2048;
        int world = 32 | 64 | 256;
        prepareTransitionFrame(61L, 62L, 63L);
        openMap(district, android.os.SystemClock.elapsedRealtime());
        assertTrue(((Button) get("worldMapButton")).performClick());
        assertFalse((boolean) get("mapInputReady"));
        assertEquals("Switching map view…", text("nativeMapStatus"));
        openMap(district, 130L, false);

        set("nativeMapFrameView", CancelDragRecorder.mapView = 65L);
        set("nativeMapFrameProjection", 66L);
        openMap(world, 140L, false); // Matching bits alone must not unlock.
        CancelDragRecorder.transitionReply = new long[]{1L, 61L, 65L, 67L};
        openMap(world, 150L, false);
        set("nativeMapFrameProjection", 67L);
        openMap(world, 160L);
        assertTrue(((Button) get("zoomInButton")).isEnabled());
        assertEquals(java.util.List.of(19), CancelDragRecorder.actions);
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void menuTapRejectsSecondTapAndDragUntilRealSameViewReply() throws Exception {
        int menu = 32 | 64 | 1024;
        prepareTransitionFrame(61L, 62L, 63L);
        ImageView map = openMap(menu, android.os.SystemClock.elapsedRealtime(), false);
        assertTrue((boolean) get("mapInputReady"));
        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 85, 95));
        assertTrue(touch(map, MotionEvent.ACTION_UP, 85, 95));
        assertEquals(java.util.List.of(-1), CancelDragRecorder.actions);
        assertFalse(touch(map, MotionEvent.ACTION_DOWN, 85, 95));
        assertFalse(touch(map, MotionEvent.ACTION_MOVE, 140, 95));
        openMap(menu, 140L, false);
        CancelDragRecorder.transitionReply = new long[]{-4L, 61L, 62L, 64L};
        openMap(menu, 150L, false);
        set("nativeMapFrameProjection", 64L);
        openMap(menu, 160L, false);
        assertTrue((boolean) get("mapInputReady"));
        assertEquals(0L, get("mapTransitionRequest"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void mapSwitchWithoutUsableStampMustDiscardTheOldFrame() throws Exception {
        int district = 32 | 64 | 2048;
        prepareTransitionFrame(61L, 62L, 63L);
        openMap(district, 100L);
        assertTrue((boolean) call("mapAction", new Class<?>[]{int.class, long.class}, 19, 110L));
        CancelDragRecorder.transitionReply = new long[]{-1L, 0L, 0L, 0L};
        openMap(district, 120L, false); // Frame was drawn before the failure was observed.
        set("nativeMapFrameProjection", 64L);
        openMap(district, 130L);
        assertEquals(View.GONE, ((View) get("nativeMapStatus")).getVisibility());
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void liftingFingerReleasesTheDragWithoutDiscardingItsLastMovement() throws Exception {
        CancelDragRecorder.calls = 0;
        CancelDragRecorder.normalReleases = 0;
        View map = openMap(32 | 64 | 2048, 100L);
        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 90, 100));
        assertTrue(touch(map, MotionEvent.ACTION_MOVE, 140, 100));
        assertTrue(touch(map, MotionEvent.ACTION_UP, 140, 100));
        assertEquals(1, CancelDragRecorder.normalReleases);
        assertEquals(0, CancelDragRecorder.calls);
    }

    private static boolean twoFingers(View view, int action, float firstX, float secondX, long time) {
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties(),
                new MotionEvent.PointerProperties()};
        MotionEvent.PointerCoords[] points = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
        for (int i = 0; i < props.length; i++) {
            props[i].id = i;
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            points[i].x = i == 0 ? firstX : secondX;
            points[i].y = 100;
            points[i].pressure = 1;
            points[i].size = 1;
        }
        MotionEvent event = MotionEvent.obtain(1L, time, action, 2, props, points, 0, 0, 1, 1,
                0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            return view.onTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    @Test public void revisitingMapRequiresFreshFrameAndDoesNotCompleteOldTap() throws Exception {
        int district = 32 | 64 | 2048;
        ImageView map = openMap(district, 100L);
        assertTrue(touch(map, MotionEvent.ACTION_DOWN, 120, 90));

        // Suspend native polling while exercising the Android view transitions.
        set("gameState", -1);
        page(1);
        assertNull(map.getDrawable());
        page(0);
        assertFalse(((Button) get("zoomInButton")).isEnabled());
        assertFalse(touch(map, MotionEvent.ACTION_MOVE, 145, 90));

        assertSame(map, openMap(district, 180L));
        assertTrue(touch(map, MotionEvent.ACTION_UP, 120, 90));
    }

    private ImageView openMap(int mode, long time) throws Exception {
        return openMap(mode, time, true);
    }

    private ImageView openMap(int mode, long time, boolean ready) throws Exception {
        set("gameState", mode);
        set("nativeMapVisible", true);
        set("nativeMapFrameMode", mode & (32 | 64 | 256 | 1024 | 2048));
        set("nativeMapFrameTime", time);
        ImageView map = (ImageView) get("nativeMapView");
        map.layout(0, 0, 240, 180);
        Method frame = map.getClass().getDeclaredMethod("showFrame", Bitmap.class);
        frame.setAccessible(true);
        Bitmap bitmap = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
        frame.invoke(map, bitmap);
        call("updateMapInput", new Class<?>[]{long.class}, time + 5);
        call("updateState", new Class<?>[0]);
        assertEquals(ready, ((Button) get("zoomInButton")).isEnabled());
        return map;
    }

    private static boolean touch(View view, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(1L, 2L, action, x, y, 0);
        try {
            return view.onTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    @Test
    @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void largerSystemTextLeavesWorldMapControlsReachable() throws Exception {
        assertWorldMapControlsAtFontScale(1.5f);
    }

    @Test
    @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void maximumSystemTextLeavesWorldMapControlsReachable() throws Exception {
        assertWorldMapControlsAtFontScale(2f);
    }

    private void assertWorldMapControlsAtFontScale(float fontScale) throws Exception {
        view.onStop();
        Context app = RuntimeEnvironment.getApplication();
        DisplayManager manager = app.getSystemService(DisplayManager.class);
        view = new CompanionPresentation(app, manager.getDisplay(0), 0);
        var resources = view.getContext().getResources();
        Configuration original = new Configuration(resources.getConfiguration());
        Configuration largeText = new Configuration(original);
        largeText.fontScale = fontScale;
        try {
            // Give the simulated secondary-display resources the font scale before inflation.
            resources.updateConfiguration(largeText, null);
            view.onCreate(null);
            assertEquals(fontScale, resources.getConfiguration().fontScale, 0.01f);
            set("gameState", 0);
            journal("1{\"CurrentMissionName\":\"ep04\",\"missionObjective\":"
                    + "\"Follow the marker to the other side of the district\"}");
            assertEquals(View.VISIBLE, ((View) get("mapObjective")).getVisibility());
            assertWorldMapControlsFit(480, 420);
            for (Button tab : (Button[]) get("tabs")) {
                assertTrue(tab.getContentDescription() + " tab should remain tappable", tab.getHeight() >= 48);
                assertTrue(tab.getContentDescription() + " tab should not clip its label",
                        tab.getLayout().getHeight() <= tab.getHeight() - tab.getCompoundPaddingTop()
                                - tab.getCompoundPaddingBottom());
            }
            View gauges = (View) get("brand");
            assertEquals(fontScale == 2f ? View.GONE : View.VISIBLE, gauges.getVisibility());
            set("gameState", -1);
            page(1);
            assertEquals("Gauges should still be available on Missions", View.VISIBLE, gauges.getVisibility());
        } finally {
            resources.updateConfiguration(original, null);
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h360dp-mdpi")
    public void worldMapControlsFitOnShortDisplay() throws Exception {
        assertWorldMapControlsFit(320, 360);
    }

    @Test
    @Config(sdk = {33, 35}, qualifiers = "w320dp-h360dp-mdpi")
    public void systemBarsAndCutoutProtectTheLowerDisplayWithoutAccumulatingPadding() throws Exception {
        ViewGroup root = (ViewGroup) get("root");
        openMap(32 | 64 | 256, 100L);
        // Use a physical left cutout; it stays on the left when text direction changes.
        DisplayCutout cutout = new DisplayCutout.Builder().setSafeInsets(Insets.of(18, 0, 0, 0))
                .setBoundingRectLeft(new Rect(0, 120, 18, 170)).build();
        WindowInsets withBars = new WindowInsets.Builder()
                .setDisplayCutout(cutout)
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 12, 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(8, 0, 0, 16)).build();
        root.dispatchApplyWindowInsets(withBars);
        assertSafeMapLayout(root, 18, 12, 0, 16);
        root.dispatchApplyWindowInsets(withBars);
        assertSafeMapLayout(root, 18, 12, 0, 16);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        // Transient bars are gone: keep only the cutout, not old or summed padding.
        WindowInsets withoutBars = new WindowInsets.Builder(withBars)
                .setInsets(WindowInsets.Type.systemBars(), Insets.NONE)
                .setVisible(WindowInsets.Type.systemBars(), false).build();
        root.dispatchApplyWindowInsets(withoutBars);
        assertSafeMapLayout(root, 18, 0, 0, 0);
        root.dispatchApplyWindowInsets(new WindowInsets.Builder().build());
        assertSafeMapLayout(root, 0, 0, 0, 0);
    }

    private void assertSafeMapLayout(ViewGroup root, int left, int top, int right, int bottom)
            throws Exception {
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 360);
        assertEquals(left, root.getPaddingLeft());
        assertEquals(top, root.getPaddingTop());
        assertEquals(right, root.getPaddingRight());
        assertEquals(bottom, root.getPaddingBottom());
        for (String key : new String[]{"quickMenuButton", "worldMapButton", "zoomInButton",
                "zoomOutButton", "centerMapButton", "selectMapButton"}) {
            assertInsideSafeContent(root, (View) get(key), key, left, top, right, bottom);
        }
        for (Button tab : (Button[]) get("tabs")) {
            Rect bounds = assertInsideSafeContent(root, tab, tab.getContentDescription().toString(),
                    left, top, right, bottom);
            assertEquals(360 - bottom, bounds.bottom);
        }
    }

    private static Rect assertInsideSafeContent(ViewGroup root, View control, String name,
            int left, int top, int right, int bottom) {
        Rect bounds = new Rect(0, 0, control.getWidth(), control.getHeight());
        root.offsetDescendantRectToMyCoords(control, bounds);
        assertTrue(name + " should remain reachable: " + bounds, control.getVisibility() == View.VISIBLE
                && bounds.width() >= 48 && bounds.height() >= 48 && bounds.left >= left
                && bounds.top >= top && bounds.right <= 320 - right && bounds.bottom <= 360 - bottom);
        return bounds;
    }

    private void assertWorldMapControlsFit(int width, int height) throws Exception {
        View map = openMap(32 | 64 | 256, 100L);
        assertMapControlsFit(width, height, map, "selectMapButton");
        openMap(32 | 64 | 2048 | 4096, 140L);
        assertMapControlsFit(width, height, map, "clearMapWaypoint");
    }

    private void assertMapControlsFit(int width, int height, View map, String viewSpecificButton)
            throws Exception {
        View root = (View) get("root");
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        View picture = (View) map.getParent();
        int previousRight = 0;
        for (String name : new String[]{"zoomInButton", "zoomOutButton", "centerMapButton", viewSpecificButton}) {
            View control = (View) get(name);
            View group = (View) control.getParent();
            assertSame(picture, group.getParent());
            assertEquals(View.VISIBLE, control.getVisibility());
            assertTrue(name + " should remain at least 48dp tall (was " + control.getHeight()
                    + ", map height " + picture.getHeight() + ")", control.getHeight() >= 48);
            assertTrue(name + " should fit in the map viewport of height " + picture.getHeight(),
                    group.getTop() + control.getBottom() <= picture.getHeight());
            assertTrue(name + " should not overlap the previous button",
                    group.getLeft() + control.getLeft() >= previousRight);
            previousRight = group.getLeft() + control.getRight();
            assertTrue(name + " should fit horizontally", previousRight <= picture.getWidth());
        }
    }

    @Test public void cachedObjectiveIsNotActionableAndLiveOneStaysOnMap() throws Exception {
        set("gameState", 0);
        String source = "{\"CurrentMissionName\":\"ep04\",\"selectedMission\":\"sm01\","
                + "\"missionObjective\":\"Find the next marker\"}";
        journal("1"+source);
        assertEquals("Mission in progress", text("mapContext"));
        assertEquals("Find the next marker", text("mapObjective"));
        page(1);
        assertTrue(((Button) get("missionObjectiveButton")).isEnabled());
        journal("0"+source);
        assertEquals("Last recorded mission", text("mapContext"));
        assertEquals(View.GONE, ((View) get("mapObjective")).getVisibility());
        assertFalse(((Button) get("missionObjectiveButton")).isEnabled());
    }

    @Test public void failedJournalSamplesKeepRecordedProgressUntilFreshDataArrives() throws Exception {
        set("gameState", 0);
        page(1);
        String live = "1{\"CurrentMissionName\":\"ep04\",\"missionObjective\":\"Follow the marker\","
                + "\"availableMissions\":[\"sm01\"]}";
        for (String failed : new String[]{"1{broken", "1{}", "0{}", "2{\"availableMissions\":[]}", null}) {
            journal(live);
            View root = (View) get("body");
            assertTrue(labeled(root, "Set waypoint Side mission 01").isEnabled());
            assertTrue(((View) get("missionObjectiveButton")).isEnabled());

            call("publishCompanionData", new Class<?>[]{int.class, String.class, String.class},
                    get("gameDataGeneration"), failed, null);
            assertEquals("Showing last recorded progress", text("journalStatus"));
            assertFalse(labeled(root, "Set waypoint Side mission 01").isEnabled());
            assertFalse(((View) get("missionObjectiveButton")).isEnabled());
            assertEquals(View.GONE, ((View) get("mapObjective")).getVisibility());
        }

        // A fresh empty list is not a failed read, but it does not report the active mission.
        journal("1{\"availableMissions\":[]}");
        assertEquals(View.GONE, ((View) get("journalStatus")).getVisibility());
        assertEquals("Waiting for mission data", text("mapMission"));
        assertNull(get("missionObjectiveButton"));
        assertNull(labeled((View) get("body"), "Set waypoint Side mission 01"));
        journal("1{\"CurrentMissionName\":\"unrecognized\",\"availableMissions\":[]}");
        assertEquals("Waiting for mission data", text("mapMission"));
        journal("1{\"CurrentMissionName\":\"\",\"availableMissions\":[]}");
        assertEquals("No active mission", text("mapMission"));
    }

    @Test public void losingLiveGameInvalidatesMissionActionsAndInFlightSamples() throws Exception {
        view.setActivityForeground(true);
        view.onStart();
        String live = "1{\"CurrentMissionName\":\"ep04\",\"ReadyMissionName\":\"sm01\","
                + "\"availableMissions\":[\"sm01\"],\"missionObjective\":\"Find the next marker\"}";
        page(1);
        set("gameState", 0);
        journal(live);
        View root = (View) get("root");
        assertTrue(labeled(root, "Set waypoint Side mission 01").isEnabled());
        assertTrue(((Button) get("missionObjectiveButton")).isEnabled());
        set("objectiveUntil", 1L);
        set("missionWaypointRequest", 7L);
        // Native game data is deliberately unavailable in this local presentation test.
        ((Runnable) get("poll")).run();
        assertEquals("Showing last recorded progress", text("journalStatus"));
        assertEquals(View.GONE, ((View) get("mapObjective")).getVisibility());
        assertFalse(labeled(root, "Set waypoint Side mission 01").isEnabled());
        assertFalse(((Button) get("missionObjectiveButton")).isEnabled());
        assertEquals(0L, get("objectiveUntil"));
        assertEquals(0L, get("missionWaypointRequest"));

        int oldGeneration = (int) get("gameDataGeneration") - 1;
        call("publishCompanionData", new Class<?>[]{int.class, String.class, String.class},
                get("gameDataGeneration"), "", null);
        assertEquals("Showing last recorded progress", text("journalStatus"));
        call("publishCompanionData", new Class<?>[]{int.class, String.class, String.class},
                get("gameDataGeneration"), live, null);
        assertFalse(((Button) get("missionObjectiveButton")).isEnabled());
        set("gameState", 0);
        call("onGameStateChanged", new Class<?>[]{int.class}, -1);
        call("publishCompanionData", new Class<?>[]{int.class, String.class, String.class},
                oldGeneration, live, null);
        assertFalse(((Button) get("missionObjectiveButton")).isEnabled());
        call("publishCompanionData", new Class<?>[]{int.class, String.class, String.class},
                get("gameDataGeneration"), live, null);
        assertTrue(((Button) get("missionObjectiveButton")).isEnabled());
        assertTrue(labeled(root, "Set waypoint Side mission 01").isEnabled());
    }

    private static View labeled(View root, String description) {
        if (description.contentEquals(root.getContentDescription() == null ? "" :
                root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup children = (ViewGroup) root;
            for (int i = 0; i < children.getChildCount(); i++) {
                View found = labeled(children.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void missionFilterKeepsTrackedWaypointWithinReach() throws Exception {
        journal("1{\"CurrentMissionName\":\"ep04\",\"selectedMission\":\"sm01\","
                + "\"availableMissions\":[\"sm01\",\"ep05\",\"cm03\"]}");
        page(1);
        View body = (View) get("body");
        assertNotNull(labeled(body, "Set waypoint Challenge mission 03"));
        View filter = labeled(body, "Filter ready missions: Story");
        assertNotNull(filter);
        assertTrue(filter.performClick());
        assertNull(labeled(body, "Set waypoint Challenge mission 03"));
        assertNotNull(labeled(body, "Set waypoint Episode 05"));
        assertNotNull(labeled(body, "Clear waypoint Side mission 01"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void startingTrackedMissionLeavesOnlyGuestConfirmedClearOnActiveCard() throws Exception {
        page(1);
        set("gameState", 0);
        CancelDragRecorder.missionWaypointActions.clear();
        CancelDragRecorder.missionWaypointResult = null;
        View body = (View) get("body");
        journal("1{\"CurrentMissionName\":\"ep04\",\"availableMissions\":[\"sm01\",\"cm03\"],"
                + "\"waypointRevision\":1,\"selectedMission\":\"\"}");
        assertTrue(labeled(body, "Set waypoint Side mission 01").performClick());
        CancelDragRecorder.missionWaypointResult = "{\"revision\":2,\"selectedMission\":\"sm01\"}";
        call("pollMissionWaypoint", new Class<?>[]{long.class}, 100L);
        String active = "1{\"CurrentMissionName\":\"sm01\",\"availableMissions\":[\"cm03\"],";
        journal(active + "\"waypointRevision\":3,\"selectedMission\":\"sm01\"}");
        View objective = (View) get("missionObjectiveButton");
        View card = (View) objective.getParent();
        View clear = labeled(card, "Clear waypoint Side mission 01");
        View ready = labeled(body, "Set waypoint Challenge mission 03");
        assertNotNull(clear);
        assertNotNull(ready);
        assertTrue(clear.isEnabled());
        assertTrue(clear.performClick());
        assertFalse(clear.isEnabled());
        CancelDragRecorder.missionWaypointResult = "{\"revision\":4,\"selectedMission\":\"\"}";
        call("pollMissionWaypoint", new Class<?>[]{long.class}, 101L);
        assertEquals(View.GONE, clear.getVisibility());
        assertFalse(clear.isEnabled());
        assertNull(labeled(body, "Set waypoint Side mission 01"));
        assertSame(objective, get("missionObjectiveButton"));
        assertSame(ready, labeled(body, "Set waypoint Challenge mission 03"));

        journal(active + "\"waypointRevision\":3,\"selectedMission\":\"sm01\"}");
        assertEquals(View.GONE, clear.getVisibility());
        journal(active + "\"waypointRevision\":5,\"selectedMission\":\"sm01\"}");
        assertSame(clear, labeled(card, "Clear waypoint Side mission 01"));
        assertEquals(View.VISIBLE, clear.getVisibility());
        // The game can also clear a waypoint independently (without an Android request).
        journal(active + "\"waypointRevision\":6,\"selectedMission\":\"\"}");
        assertEquals(View.GONE, clear.getVisibility());
        clear.performClick();
        assertEquals(java.util.List.of("set:sm01", "clear:sm01"), CancelDragRecorder.missionWaypointActions);
    }

    @Test public void sharedEpisodeTitleIsNotAWaypointId() throws Exception {
        page(1);
        set("gameState", 0);
        set("missionText", new org.json.JSONObject("{\"ep04\":\"Same title\"}"));
        String active = "1{\"CurrentMissionName\":\"eps04_a\",\"availableMissions\":[\"ep04\"],";
        journal(active + "\"waypointRevision\":1,\"selectedMission\":\"ep04\"}");
        View card = (View) ((View) get("missionObjectiveButton")).getParent();
        View readyClear = labeled((View) get("body"), "Clear waypoint Same title");
        assertNotNull(readyClear);
        assertNull(labeled(card, "Clear waypoint Same title"));
        journal(active + "\"waypointRevision\":2,\"selectedMission\":\"eps04\"}");
        View activeClear = labeled(card, "Clear waypoint Same title");
        assertNotNull(activeClear);
        assertNotSame(readyClear, activeClear);
        assertEquals("Set waypoint Same title", readyClear.getContentDescription());
    }

    @Test public void objectiveTextRefreshKeepsMissionControlsInPlace() throws Exception {
        set("gameState", 0);
        page(1);
        String prefix = "1{\"CurrentMissionName\":\"ep04\",\"availableMissions\":[\"sm01\",\"cm03\"],"
                + "\"missionObjective\":";
        journal(prefix + "\"Follow the marker\"}");
        View body = (View) get("body");
        View filter = labeled(body, "Filter ready missions: All");
        View track = labeled(body, "Set waypoint Side mission 01");
        View shortcut = (View) get("missionObjectiveButton");
        assertNotNull(filter);
        assertNotNull(track);
        assertNotNull(shortcut);

        journal(prefix + "\"Meet your contact\"}");
        assertSame(filter, labeled(body, "Filter ready missions: All"));
        assertSame(track, labeled(body, "Set waypoint Side mission 01"));
        assertSame(shortcut, get("missionObjectiveButton"));
        assertEquals("Meet your contact", text("missionObjectiveText"));
        assertEquals(View.VISIBLE, ((View) get("missionObjectiveText")).getVisibility());
        journal(prefix + "\"\"}");
        assertEquals(View.GONE, ((View) get("missionObjectiveText")).getVisibility());
        journal(prefix + "\"Head to the plaza\"}");
        assertEquals("Head to the plaza", text("missionObjectiveText"));
        assertEquals(View.VISIBLE, ((View) get("missionObjectiveText")).getVisibility());
        assertSame(shortcut, get("missionObjectiveButton"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void pendingWaypointAndNoticeExpiryKeepMissionControlsInPlace() throws Exception {
        set("gameState", 0);
        page(1);
        CancelDragRecorder.missionWaypointActions.clear();
        CancelDragRecorder.missionWaypointResult = null;
        journal("1{\"availableMissions\":[\"sm01\",\"cm03\"]}");
        View body = (View) get("body");
        View filter = labeled(body, "Filter ready missions: All");
        View track = labeled(body, "Set waypoint Side mission 01");
        assertTrue(track.isEnabled());
        assertTrue(track.performClick());
        assertSame(filter, labeled(body, "Filter ready missions: All"));
        assertSame(track, labeled(body, "Set waypoint Side mission 01"));
        assertFalse(track.isEnabled());
        assertFalse(labeled(body, "Set waypoint Challenge mission 03").isEnabled());
        assertEquals(77L, get("missionWaypointRequest"));

        call("pollMissionWaypoint", new Class<?>[]{long.class}, 99L);
        assertFalse(track.isEnabled());
        CancelDragRecorder.missionWaypointResult = "{\"revision\":8,\"selectedMission\":\"sm01\"}";
        call("pollMissionWaypoint", new Class<?>[]{long.class}, 100L);
        assertEquals("Waypoint set", text("missionWaypointNotice"));
        assertTrue(track.isEnabled());
        assertSame(track, labeled(body, "Clear waypoint Side mission 01"));
        call("pollMissionWaypoint", new Class<?>[]{long.class}, get("missionWaypointNoticeUntil"));
        assertEquals(View.GONE, ((View) get("missionWaypointNotice")).getVisibility());
        assertSame(filter, labeled(body, "Filter ready missions: All"));
        assertSame(track, labeled(body, "Clear waypoint Side mission 01"));

        // A worker holding the previous empty selection must not revert the confirmed Set.
        journal("1{\"availableMissions\":[\"sm01\",\"cm03\"],\"waypointRevision\":7,\"selectedMission\":\"\"}");
        assertSame(track, labeled(body, "Clear waypoint Side mission 01"));
        track.performClick();
        CancelDragRecorder.missionWaypointResult = "{\"revision\":9,\"selectedMission\":\"\"}";
        call("pollMissionWaypoint", new Class<?>[]{long.class}, 102L);
        assertSame(track, labeled(body, "Set waypoint Side mission 01"));
        journal("1{\"availableMissions\":[\"sm01\",\"cm03\"],\"waypointRevision\":8,\"selectedMission\":\"sm01\"}");
        track.performClick();
        assertEquals(java.util.List.of("set:sm01", "clear:sm01", "set:sm01"),
                CancelDragRecorder.missionWaypointActions);

        page(0);
        CancelDragRecorder.missionWaypointResult = "{\"revision\":10,\"selectedMission\":\"sm01\"}";
        call("pollMissionWaypoint", new Class<?>[]{long.class}, 103L);
        page(1);
        assertNotNull(labeled(body, "Clear waypoint Side mission 01"));
        journal("1{\"availableMissions\":[\"sm01\",\"cm03\"],\"selectedMission\":\"cm03\"}");
        assertNotNull(labeled(body, "Clear waypoint Side mission 01"));
        journal("1{\"availableMissions\":[\"sm01\",\"cm03\"],\"waypointRevision\":11,\"selectedMission\":\"cm03\"}");
        assertNotNull(labeled(body, "Clear waypoint Challenge mission 03"));
        assertNotNull(labeled(body, "Set waypoint Side mission 01"));
    }

    @Test
    @Config(shadows = CancelDragRecorder.class)
    public void waypointExpiryStillAcceptsACommitAlreadyInProgress() throws Exception {
        set("gameState", 0);
        page(1);
        journal("1{\"availableMissions\":[\"sm01\"]}");
        View track = labeled((View) get("body"), "Set waypoint Side mission 01");
        CancelDragRecorder.missionWaypointResult = null;
        CancelDragRecorder.canceledMissionWaypoint = 0;
        assertTrue(track.performClick());
        set("missionWaypointUntil", 100L);
        call("pollMissionWaypoint", new Class<?>[]{long.class}, 100L);
        assertEquals(77L, CancelDragRecorder.canceledMissionWaypoint);
        assertEquals(77L, get("missionWaypointRequest"));
        assertFalse(track.isEnabled());

        CancelDragRecorder.missionWaypointResult = "{\"revision\":1,\"selectedMission\":\"sm01\"}";
        call("pollMissionWaypoint", new Class<?>[]{long.class}, 110L);
        assertEquals(0L, get("missionWaypointRequest"));
        assertEquals("Clear waypoint Side mission 01", track.getContentDescription());
        assertTrue(track.isEnabled());
    }

    @Test public void replayLabelNeedsTheSameLiveMissionIdentity() throws Exception {
        set("gameState", 0);
        page(1);
        String mission = "{\"CurrentMissionName\":\"eps04\",\"MissionReplay\":";
        View root = (View) get("body");
        journal("1" + mission + "\"ep04\"}");
        assertFalse(hasTextContaining(root, "Replay in progress"));
        journal("1" + mission + "\"eps04\"}");
        assertTrue(hasTextContaining(root, "Replay in progress"));
        journal("0" + mission + "\"eps04\"}");
        assertFalse(hasTextContaining(root, "Replay in progress"));
        journal("1" + mission + "\"sm08\"}");
        assertFalse(hasTextContaining(root, "Replay in progress"));
    }

    private static boolean hasTextContaining(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(text))
            return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                if (hasTextContaining(group.getChildAt(i), text)) return true;
        }
        return false;
    }

    @Test public void aPartialMissionSectionCannotAuthorizeAnUnverifiedWaypoint() throws Exception {
        set("gameState", 0);
        page(1);
        String reported = "1{\"CurrentMissionName\":\"ep04\",\"ReadyMissionName\":\"sm01\"";
        journal(reported + "}");
        View body = (View) get("body");
        View setButton = labeled(body, "Set waypoint Side mission 01");
        assertNotNull(setButton);
        assertFalse(setButton.isEnabled());
        journal(reported + ",\"availableMissions\":[\"sm01\"]}");
        assertTrue(labeled(body, "Set waypoint Side mission 01").isEnabled());
        journal(reported + ",\"availableMissions\":[\"sm01\"],\"selectedMission\":\"sm01\"}");
        assertTrue(labeled(body, "Clear waypoint Side mission 01").isEnabled());
        journal(reported + ",\"selectedMission\":\"sm01\"}");
        assertTrue(labeled(body, "Clear waypoint Side mission 01").isEnabled());
    }

    @Test public void titleBoundaryRetiresRecordedGearAndRejectsOldJournalCallbacks() throws Exception {
        page(2);
        set("gameState", 0);
        call("observeJournalGeneration", new Class<?>[]{long.class}, 3L);
        int before = (int) get("gameDataGeneration");
        Class<?>[] publish = {int.class, String.class, String.class};
        call("publishCompanionData", publish, before, "1:3:{\"gems\":17}", null);
        assertEquals("17", text("gemsValue"));
        assertTrue((boolean) get("journalLive"));
        call("observeJournalGeneration", new Class<?>[]{long.class}, 4L);
        assertFalse((boolean) get("journalLive"));
        assertEquals("{}", get("journalPayload"));
        assertNotEquals("17", text("gemsValue"));

        int after = (int) get("gameDataGeneration");
        call("publishCompanionData", publish, before, "1:3:{\"gems\":33}", null);
        call("publishCompanionData", publish, after, "1:3:{\"gems\":37}", null);
        assertFalse((boolean) get("journalLive"));
        assertEquals("{}", get("journalPayload"));
        call("publishCompanionData", publish, after, "1:4:{\"gems\":41}", null);
        assertTrue((boolean) get("journalLive"));
        assertEquals("41", text("gemsValue"));
        call("publishCompanionData", publish, after, null, null);
        assertFalse((boolean) get("journalLive"));
    }

    @Test public void unknownAreaDoesNotReuseOldLocation() throws Exception {
        metrics("{\"area\":\"cc_a_root\",\"values\":[70,100,100,50,100,100]}");
        assertEquals("Auldnoir", text("areaStatus"));
        metrics("{\"area\":\"\",\"values\":[]}");
        assertEquals("Map", text("areaStatus"));
    }

    @Test public void cameraDropsOldPictureAndAcceptsDirectBitmap() throws Exception {
        page(3);
        set("gameState", 0);
        ByteBuffer pixels = ByteBuffer.allocateDirect(16);
        pixels.put(new byte[]{(byte)255, 0, 0, (byte)255, 0, (byte)255, 0, (byte)255,
                               0, 0, (byte)255, (byte)255, 0, 0, 0, (byte)255});
        pixels.rewind();
        Bitmap b = (Bitmap) call("makePreviewBitmap",
                new Class<?>[]{int.class, int.class, ByteBuffer.class}, 2, 2, pixels);
        assertEquals(2, b.getWidth());
        assertEquals(2, b.getHeight());
        ImageView preview = (ImageView) get("cameraPreview");
        preview.setImageBitmap(b);
        set("cameraFrameTime", 100L);
        call("updateCameraPreview", new Class<?>[]{long.class}, 3100L);
        assertNull(preview.getDrawable());
        assertEquals("Waiting for game view", text("cameraPreviewStatus"));
    }

    @Test public void reenteringCameraRequestsFreshPreviewAndRejectsOldResult() throws Exception {
        page(3);
        set("cameraRequest", 10L);
        set("cameraLoading", true);
        set("nextCameraFrame", 8_000L);
        ImageView oldView = (ImageView) get("cameraPreview");
        page(0);
        page(3);
        ImageView currentView = (ImageView) get("cameraPreview");
        assertNotSame(oldView, currentView);
        assertEquals(0L, get("nextCameraFrame"));

        set("gameState", 0);
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        publishCamera(10L, bitmap, 5_000L);
        assertNull(currentView.getDrawable());
        assertEquals(false, get("cameraLoading"));
        set("cameraRequest", 11L);
        publishCamera(11L, bitmap, 5_100L);
        assertNotNull(currentView.getDrawable());
        assertEquals(5_100L, get("cameraFrameTime"));
        assertEquals(View.GONE, ((View) get("cameraPreviewStatus")).getVisibility());
    }

    @Test public void dismissedCameraIgnoresLateFrame() throws Exception {
        page(3);
        set("gameState", 0);
        set("cameraRequest", 10L);
        ImageView preview = (ImageView) get("cameraPreview");
        view.onStop();
        publishCamera(10L, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888), 5_000L);
        assertNull(preview.getDrawable());
    }

    @Test public void cameraDisconnectClearsStatusAndRequestsFreshFrameOnReconnect() throws Exception {
        view.setActivityForeground(true);
        view.onStart();
        page(3);
        set("gameState", 4);
        call("updateCameraControls", new Class<?>[0]);
        assertTrue(((Button) get("rollButton")).isEnabled());
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        set("cameraRequest", 10L);
        publishCamera(10L, bitmap, 5_000L);
        set("cameraRequest", 11L);
        set("cameraLoading", true);
        ((TextView) get("cameraStatus")).setText("Screenshot requested");
        ImageView preview = (ImageView) get("cameraPreview");
        assertNotNull(preview.getDrawable());

        ((Runnable) get("poll")).run();
        assertNull(preview.getDrawable());
        assertEquals("Game view unavailable", text("cameraPreviewStatus"));
        assertEquals("", text("cameraStatus"));
        assertFalse(((Button) get("captureButton")).isEnabled());
        assertFalse(((Button) get("rollButton")).isEnabled());
        assertEquals(0L, get("nextCameraFrame"));

        set("gameState", 4);
        call("updateCameraPictureEpoch", new Class<?>[]{long.class}, 2L);
        call("onGameStateChanged", new Class<?>[]{int.class}, -1);
        call("updateCameraPreview", new Class<?>[]{long.class}, 5_100L);
        assertEquals("Waiting for game view", text("cameraPreviewStatus"));
        assertTrue(((Button) get("captureButton")).isEnabled());
        publishCamera(11L, bitmap, 5_100L);
        assertNull(preview.getDrawable());
        set("cameraRequest", 12L);
        publishCamera(12L, bitmap, 5_200L);
        assertNotNull(preview.getDrawable());
    }

    @Test public void titlePictureWorksWithoutPlayerStyleAndOldEpochCannotReplaceIt() throws Exception {
        view.setActivityForeground(true);
        view.onStart();
        page(3);
        set("gameState", -1);
        call("updateCameraControls", new Class<?>[0]);
        assertTrue(((Button) get("captureButton")).isEnabled());
        assertFalse(((Button) get("cameraButton")).isEnabled());
        Bitmap image = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        ImageView preview = (ImageView) get("cameraPreview");
        set("cameraRequest", 31L);
        call("updateCameraPictureEpoch", new Class<?>[]{long.class}, 2L);
        set("cameraRequest", 32L);
        publishCameraEpoch(32L, image, 1000L, 1L, 1001L);
        assertNull(preview.getDrawable());
        publishCameraEpoch(32L, image, 1003L, 2L, 1004L);
        assertNotNull(preview.getDrawable());
        assertEquals(1003L, get("cameraFrameTime"));
        view.setActivityForeground(false);
        assertNull(preview.getDrawable());
        assertFalse(((Button) get("captureButton")).isEnabled());
    }

    @Test public void cameraOpeningNeedsLiveGameplayButScreenshotDoesNot() throws Exception {
        view.setActivityForeground(true);
        view.onStart();
        page(3);
        set("gameState", 0);
        call("updateCameraControls", new Class<?>[0]);
        assertFalse(((Button) get("cameraButton")).isEnabled());
        assertTrue(((Button) get("captureButton")).isEnabled());
        set("gameState", 128);
        call("updateCameraControls", new Class<?>[0]);
        assertTrue(((Button) get("cameraButton")).isEnabled());
        view.setActivityForeground(false);
        assertFalse(((Button) get("cameraButton")).isEnabled());
        view.setActivityForeground(true);
        assertFalse(((Button) get("cameraButton")).isEnabled());
        set("gameState", 4);
        call("updateCameraControls", new Class<?>[0]);
        assertTrue(((Button) get("cameraButton")).isEnabled());
        assertEquals("Put away camera", text("cameraButton"));
    }

    @Test public void cameraActionsStayDisabledWhileTheGameIsBusy() throws Exception {
        view.setActivityForeground(true);
        view.onStart();
        page(3);
        set("gameState", 4 | 8 | 16);
        call("updateCameraControls", new Class<?>[0]);
        assertEquals("Show viewfinder", text("hideButton"));
        for (String name : new String[]{"cameraButton", "hideButton", "captureButton", "rollButton"}) {
            assertFalse(name + " should be disabled", ((Button) get(name)).isEnabled());
        }
        set("gameState", 4 | 8);
        call("updateCameraControls", new Class<?>[0]);
        assertTrue(((Button) get("captureButton")).isEnabled());
        assertEquals("Show viewfinder", text("hideButton"));
    }

    @Implements(CompanionPresentation.class)
    public static class ViewfinderCommands extends ShadowDialog {
        static boolean active, hide;
        static int result, requested, polled;
        @Implementation protected static void nativeSetViewfinderCommandsActive(boolean enabled) {
            active = enabled;
        }
        @Implementation protected static long nativeRequestViewfinder(boolean desired) {
            hide = desired;
            return active ? ++requested : 0;
        }
        @Implementation protected static int nativeTakeViewfinderResult(long request) {
            polled++;
            return result;
        }
    }

    @Implements(CompanionPresentation.class)
    public static class ScreenshotWriter extends ShadowDialog {
        static long id;
        static String result;
        @Implementation protected static long nativeRequestScreenshot() { return ++id; }
        @Implementation protected static long nativeLatestScreenshot() { return id; }
        @Implementation protected static String nativeScreenshotResult(long request) {
            return request == id ? result : "";
        }
    }

    @Test
    @Config(shadows = ScreenshotWriter.class)
    public void saveAcknowledgesOnlyWrittenPngAndReattachesAcrossCameraPages() throws Exception {
        ScreenshotWriter.id = 0;
        ScreenshotWriter.result = null;
        view.setActivityForeground(true);
        view.onStart();
        page(3);
        set("gameState", 0);
        call("updateCameraControls", new Class<?>[0]);
        Button save = (Button) get("captureButton");
        assertTrue(save.performClick());
        assertFalse(save.isEnabled());
        assertEquals("Saving PNG…", text("screenshotStatus"));
        call("requestScreenshot", new Class<?>[0]);
        assertEquals(1L, ScreenshotWriter.id);
        page(1);
        page(3);
        assertEquals("Saving PNG…", text("screenshotStatus"));
        ScreenshotWriter.result = "CUSA03694_20261205_231000_123_game_000001.png";
        call("pollScreenshot", new Class<?>[0]);
        assertEquals("Saved to GR2port screenshots: " + ScreenshotWriter.result, text("screenshotStatus"));
        save = (Button) get("captureButton");
        assertTrue(save.isEnabled());
        ScreenshotWriter.result = null;
        assertTrue(save.performClick());
        assertEquals(2L, ScreenshotWriter.id);
        ScreenshotWriter.result = "";
        call("pollScreenshot", new Class<?>[0]);
        assertEquals("Screenshot not saved. Try again.", text("screenshotStatus"));
        assertTrue(save.isEnabled());
    }

    @Test
    @Config(shadows = ViewfinderCommands.class)
    public void viewfinderWaitsForNativeConfirmationAndReportsFailure() throws Exception {
        view.setActivityForeground(true);
        view.onStart();
        page(3);
        set("gameState", 4);
        call("updateCameraControls", new Class<?>[0]);
        Button control = (Button) get("hideButton");
        ViewfinderCommands.result = 0;
        int before = ViewfinderCommands.requested;
        assertTrue(control.performClick());
        assertTrue(ViewfinderCommands.hide);
        assertEquals("Hiding viewfinder…", text("cameraStatus"));
        assertFalse(control.isEnabled());
        control.performClick();
        assertEquals(before + 1, ViewfinderCommands.requested);
        call("pollViewfinderCommand", new Class<?>[0]);
        assertEquals("Hiding viewfinder…", text("cameraStatus"));
        set("gameState", 4 | 8);
        ViewfinderCommands.result = 1;
        call("pollViewfinderCommand", new Class<?>[0]);
        assertEquals("Viewfinder hidden", text("cameraStatus"));
        assertEquals("Show viewfinder", text("hideButton"));
        assertTrue(control.isEnabled());
        assertTrue(control.performClick());
        assertFalse(ViewfinderCommands.hide);
        ViewfinderCommands.result = -2;
        call("pollViewfinderCommand", new Class<?>[0]);
        assertEquals("Viewfinder request timed out. Try again.", text("cameraStatus"));
        assertTrue(control.isEnabled());
    }

    @Test
    @Config(shadows = ViewfinderCommands.class)
    public void leavingCameraRetiresTheViewfinderRequest() throws Exception {
        view.setActivityForeground(true);
        view.onStart();
        page(3);
        set("gameState", 4);
        call("updateCameraControls", new Class<?>[0]);
        assertTrue(((Button) get("hideButton")).performClick());
        assertTrue(ViewfinderCommands.active);
        page(0);
        assertFalse(ViewfinderCommands.active);
        assertEquals(0L, get("viewfinderRequest"));
        ViewfinderCommands.result = 1;
        int before = ViewfinderCommands.polled;
        page(3);
        call("pollViewfinderCommand", new Class<?>[0]);
        assertEquals(before, ViewfinderCommands.polled);
        assertEquals("", text("cameraStatus"));
        view.onStop();
        assertFalse(ViewfinderCommands.active);
        view = null;
    }

    @Test
    @Config(shadows = ViewfinderCommands.class)
    public void activityPauseDisarmsViewfinderWithoutStoppingThePresentation() throws Exception {
        view.onStop();
        create(3);
        view.onStart();
        set("gameState", 4);
        call("updateCameraControls", new Class<?>[0]);
        Button control = (Button) get("hideButton");
        assertFalse("Presentation created while Activity is paused must not arm commands",
                ViewfinderCommands.active);
        assertFalse(control.isEnabled());

        view.setActivityForeground(true);
        assertTrue(ViewfinderCommands.active);
        assertSame(control, get("hideButton"));
        assertTrue(control.isEnabled());
        assertTrue(control.performClick());
        assertNotEquals(0L, get("viewfinderRequest"));
        view.setActivityForeground(false);
        assertFalse(ViewfinderCommands.active);
        assertEquals(0L, get("viewfinderRequest"));
        assertEquals("", text("cameraStatus"));
        assertFalse(control.isEnabled());

        int before = ViewfinderCommands.polled;
        ViewfinderCommands.result = 1;
        view.setActivityForeground(true);
        call("pollViewfinderCommand", new Class<?>[0]);
        assertEquals("Late result from before pause must not reach the view",
                before, ViewfinderCommands.polled);
        assertSame(control, get("hideButton"));
        assertTrue(control.isEnabled());
    }

    @Test public void delayedCameraFrameExpiresInTheUiQueueAndDoesNotSlowTheRetry() throws Exception {
        page(3);
        set("gameState", 4);
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        ImageView preview = (ImageView) get("cameraPreview");
        set("cameraRequest", 11L);
        publishCamera(11L, bitmap, 1_000L);
        assertNotNull(preview.getDrawable());
        set("cameraRequest", 12L);
        publishCamera(12L, bitmap, 2_000L, 5_000L);
        assertNull(preview.getDrawable());
        assertEquals("Game view interrupted. Waiting for a fresh frame.", text("cameraPreviewStatus"));
        assertEquals(0L, get("nextCameraFrame"));
        set("cameraRequest", 13L);
        publishCamera(13L, bitmap, 5_010L, 5_025L);
        assertNotNull(preview.getDrawable());
        assertEquals(5_010L, get("cameraFrameTime"));
    }

    private void publishCamera(long request, Bitmap bitmap, long now) throws Exception {
        publishCamera(request, bitmap, now, now);
    }

    private void publishCamera(long request, Bitmap bitmap, long availableAt, long now) throws Exception {
        publishCameraEpoch(request, bitmap, availableAt, (long) get("cameraPictureEpoch"), now);
    }

    private void publishCameraEpoch(long request, Bitmap bitmap, long producedAt, long epoch,
                                    long now) throws Exception {
        call("publishCameraFrame", new Class<?>[]{long.class, Bitmap.class, long.class, long.class,
                long.class}, request, bitmap, producedAt, epoch, now);
    }
}
