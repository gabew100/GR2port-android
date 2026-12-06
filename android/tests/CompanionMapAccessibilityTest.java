// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.HashSet;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp-mdpi",
        shadows = CompanionMapAccessibilityTest.Source.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class CompanionMapAccessibilityTest {
    private static final int DISTRICT_READY = 2048, WAYPOINT = 4096, WORLD = 256;
    private static final int DEDICATED = 32 | 64;

    @Implements(CompanionPresentation.class)
    public static class Source extends ShadowDialog {
        static int reads, sets, reply;
        static long ticket, projection, first, second;
        static boolean unavailable;
        @Implementation protected static boolean nativeMapFrameIsCurrent(long page, long view) {
            return page == 1L && view == 2L;
        }
        @Implementation protected static String nativeProjectedMarkers(long page, long view, long proj,
                                                                      boolean retainTicket) {
            ++reads;
            return unavailable ? null : "{\"producedAt\":" + SystemClock.elapsedRealtime() +
                    ",\"ticket\":" + (retainTicket ? 19 : 0) + ",\"ambiguous\":false,\"truncated\":false," +
                    "\"entries\":[[4,71900668,0,0],[7,4294967295,0.05,0]]}";
        }
        @Implementation protected static long nativeSetInspectorWaypoint(long t, long page, long view,
                                                                         long proj, long a, long b) {
            ++sets;
            ticket = t;
            projection = proj;
            first = a;
            second = b;
            return 92;
        }
        @Implementation protected static int nativeMapWaypointResult(long request) {
            assertEquals(92L, request);
            return reply;
        }
        @Implementation protected static void nativeRetireInspector(long ticket) { }
        @Implementation protected static long nativeRequestMapFrame(int width, int height, boolean crop) { return 0; }
    }

    private CompanionPresentation ui;
    private ActivityController<Activity> host;
    private long frameCount;

    @Before public void start() throws Exception {
        Source.reads = Source.sets = Source.reply = 0;
        Source.ticket = Source.projection = Source.first = Source.second = 0;
        Source.unavailable = false;
        host = Robolectric.buildActivity(Activity.class).setup();
        Context context = host.get();
        ui = new CompanionPresentation(context, context.getSystemService(DisplayManager.class).getDisplay(0), 0);
        ui.onCreate(null);
        ui.setActivityForeground(true);
        // On a detached view Android omits much of AccessibilityNodeInfo, including liveRegion.
        // Attach the real presentation hierarchy to a synthetic window; no live screen is used.
        View root = view("root");
        ((ViewGroup) root.getParent()).removeView(root);
        host.get().setContentView(root);
        assertTrue(root.isAttachedToWindow());
        ((ImageView) view("nativeMapView")).layout(0, 0, 240, 180);
    }

    @After public void stop() {
        try {
            if (ui != null) ui.onStop();
        } finally {
            if (host != null) host.close();
        }
    }

    @Test public void nodesKeepDistinctLabelsAndOnlyFreshFramesKeepTheControls() throws Exception {
        publish(DISTRICT_READY | WAYPOINT, DISTRICT_READY | WAYPOINT);
        HashSet<String> labels = new HashSet<>();
        String[][] controls = {{"zoomInButton", "Zoom in"}, {"zoomOutButton", "Zoom out"},
                {"centerMapButton", "Center on Kat"}, {"worldMapButton", "World map"},
                {"clearMapWaypoint", "Clear waypoint"}, {"mapMarkers", "Inspect markers in this map view"}};
        for (String[] entry : controls) {
            View button = view(entry[0]);
            assertEquals(entry[0], View.VISIBLE, button.getVisibility());
            AccessibilityNodeInfo node = button.createAccessibilityNodeInfo();
            assertTrue(entry[0] + " node enabled=" + node.isEnabled() + " clickable=" + node.isClickable() +
                    ", view enabled=" + button.isEnabled() + " clickable=" + button.isClickable(),
                    node.isEnabled() && node.isClickable());
            assertEquals(entry[1], accessibleLabel(node));
            assertTrue("duplicate label " + entry[1], labels.add(accessibleLabel(node)));
        }
        TextView status = (TextView) view("nativeMapStatus");
        assertEquals(View.GONE, status.getVisibility());
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, status.createAccessibilityNodeInfo().getLiveRegion());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, view("nativeMapView").getImportantForAccessibility());

        ShadowSystemClock.advanceBy(Duration.ofMillis(CompanionUiState.MAP_INPUT_MS));
        call("updateMapInput", new Class<?>[]{long.class}, SystemClock.elapsedRealtime());
        assertLive(status, "Showing last map frame");
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, view("nativeMapView").getImportantForAccessibility());
        assertNull(view("nativeMapView").createAccessibilityNodeInfo().getContentDescription());
        for (String name : new String[]{"zoomInButton", "zoomOutButton", "centerMapButton", "worldMapButton"})
            assertFalse(name, view(name).createAccessibilityNodeInfo().isEnabled());
        assertEquals(View.GONE, view("clearMapWaypoint").getVisibility());
        assertEquals(View.GONE, view("mapMarkers").getVisibility());

        ShadowSystemClock.advanceBy(Duration.ofMillis(2500));
        call("pollNativeMap", new Class<?>[]{long.class}, SystemClock.elapsedRealtime());
        assertLive(status, "Map interrupted. Waiting for a fresh frame.");
        publish(WORLD, WORLD);
        assertEquals(View.GONE, status.getVisibility());
        assertEquals("Return to district map", accessibleLabel(view("worldMapButton").createAccessibilityNodeInfo()));
        assertEquals("Select district", accessibleLabel(view("selectMapButton").createAccessibilityNodeInfo()));
        assertTrue(view("selectMapButton").createAccessibilityNodeInfo().isEnabled());
        assertEquals(View.GONE, view("mapMarkers").getVisibility());
    }

    @Test public void markerActionsAndDistrictDirectionsRequireTheDisplayedDistrictStamp() throws Exception {
        publish(DISTRICT_READY, DISTRICT_READY);
        String ready = accessibleLabel(view("nativeMapView").createAccessibilityNodeInfo());
        assertTrue(accessibilityClick(view("mapMarkers")));
        View old = rows().getChildAt(1);
        assertEquals(View.VISIBLE, view("markerPanel").getVisibility());
        assertEquals(1, Source.reads);

        // A fresh JNI callback has the current page/view, but its rendered surface disagrees
        // with the optimistic request mode. Never expose a Set action on that picture.
        publish(DISTRICT_READY, WORLD);
        assertEquals(View.GONE, view("mapMarkers").getVisibility());
        assertEquals(View.GONE, view("markerPanel").getVisibility());
        assertEquals("Game map.", accessibleLabel(view("nativeMapView").createAccessibilityNodeInfo()));
        accessibilityClick(old);
        assertEquals(0, Source.sets);

        publish(DISTRICT_READY, DISTRICT_READY);
        assertEquals(View.VISIBLE, view("mapMarkers").getVisibility());
        assertTrue("identify the actionable alternative to coordinate taps", ready.contains("Use Inspect markers"));
        assertTrue(accessibilityClick(view("mapMarkers")));
        assertEquals(2, Source.reads);
    }

    @Test public void accessibleSetBindsExactRowAndRefreshHasItsOwnLiveResult() throws Exception {
        publish(DISTRICT_READY, DISTRICT_READY);
        assertTrue(accessibilityClick(view("mapMarkers")));
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                view("mapPanel").getImportantForAccessibility());
        assertEquals("Set waypoint for Marker 1: middle center", accessibleLabel(rows().getChildAt(1).createAccessibilityNodeInfo()));
        View second = rows().getChildAt(2);
        assertEquals("Set waypoint for Marker 2: middle center", accessibleLabel(second.createAccessibilityNodeInfo()));
        assertTrue(accessibilityClick(second));
        assertEquals(1, Source.sets);
        assertEquals(19L, Source.ticket);
        assertEquals(frameCount, Source.projection);
        assertEquals(7L, Source.first);
        assertEquals(4294967295L, Source.second);
        assertFalse(second.createAccessibilityNodeInfo().isEnabled());
        assertLive(view("markerActionStatus"), "Setting waypoint.");
        Source.reply = 1;
        call("pollMapWaypoint", new Class<?>[]{long.class}, SystemClock.elapsedRealtime());
        assertLive(view("markerActionStatus"), "Waypoint set.");
        assertTrue(second.createAccessibilityNodeInfo().isEnabled());

        TextView summary = (TextView) view("markerSummary");
        final int[] textChanges = {0};
        summary.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) { ++textChanges[0]; }
        });
        Source.unavailable = true;
        call("refreshMarkerSnapshot", new Class<?>[0]);
        assertLive(summary, "Marker data unavailable for this frame. Try Refresh.");
        call("refreshMarkerSnapshot", new Class<?>[0]);
        assertEquals("identical Refresh result must not be reset for speech", 1, textChanges[0]);
        assertEquals(View.GONE, view("markerActionStatus").getVisibility());
        assertEquals(1, rows().getChildCount());
    }

    private static boolean accessibilityClick(View view) {
        return view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null);
    }

    private static String accessibleLabel(AccessibilityNodeInfo node) {
        CharSequence label = node.getContentDescription() != null ? node.getContentDescription() : node.getText();
        return label == null ? "" : label.toString();
    }

    private static void assertLive(View view, String text) {
        assertEquals(View.VISIBLE, view.getVisibility());
        AccessibilityNodeInfo node = view.createAccessibilityNodeInfo();
        assertEquals(text, accessibleLabel(node));
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, node.getLiveRegion());
    }

    private LinearLayout rows() throws Exception { return (LinearLayout) view("markerRows"); }

    private void publish(int currentMode, int capturedDisplay) throws Exception {
        long now = SystemClock.elapsedRealtime();
        int mode = DEDICATED | (currentMode & (DISTRICT_READY | WORLD));
        field("gameState").set(ui, DEDICATED | currentMode);
        field("nativeMapVisible").set(ui, true);
        field("nativeMapRequest").set(ui, 700L + ++frameCount);
        View image = view("nativeMapView");
        field("nativeMapRequestWidth").setInt(ui, image.getWidth());
        field("nativeMapRequestHeight").setInt(ui, image.getHeight());
        field("nativeMapRequestCrop").setBoolean(ui, (currentMode & WORLD) == 0);
        call("publishMapFrame", new Class<?>[]{long.class, int.class, Bitmap.class, long.class, long.class,
                long.class, long.class, int.class, long.class}, 700L + frameCount, mode,
                Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888), now, 1L, 2L, frameCount, capturedDisplay, now);
    }

    private void call(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = CompanionPresentation.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(ui, args);
    }

    private View view(String name) throws Exception { return (View) field(name).get(ui); }

    private static Field field(String name) throws Exception {
        Field field = CompanionPresentation.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
