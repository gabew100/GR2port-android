// SPDX-FileCopyrightText: 2026 GR2port contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w620dp-h540dp-mdpi",
        shadows = CompanionInspectorWaypointTest.Native.class)
public class CompanionInspectorWaypointTest {
    @Implements(CompanionPresentation.class)
    public static class Native extends ShadowDialog {
        static int reads, sets, retired, directTaps, result;
        static long ticket, setTicket, projection, first, second;
        static String current;
        static boolean noSnapshot;
        @Implementation protected static boolean nativeMapFrameIsCurrent(long page, long view) {
            return page == 1 && (view == 2 || view == 4);
        }
        @Implementation protected static String nativeProjectedMarkers(long page, long view, long proj,
                                                                      boolean retainTicket) {
            ++reads;
            if (retainTicket && noSnapshot) return null;
            return "{\"producedAt\":" + SystemClock.elapsedRealtime() +
                    ",\"ticket\":" + (retainTicket ? ++ticket : 0) +
                    ",\"ambiguous\":false,\"truncated\":false,\"entries\":[" +
                    (retainTicket ? "[1,4294967295,0,0]" : current) + "]}";
        }
        @Implementation protected static long nativeSetInspectorWaypoint(long t, long page, long view,
                                                                         long proj, long a, long b) {
            ++sets;
            setTicket = t;
            projection = proj;
            first = a;
            second = b;
            return 99;
        }
        @Implementation protected static long nativeMapTap(long proj, float x, float y, float radius) {
            ++directTaps;
            return 0;
        }
        @Implementation protected static int nativeMapWaypointResult(long request) {
            assertEquals(99, request);
            return result;
        }
        @Implementation protected static void nativeRetireInspector(long t) {
            assertTrue(t > 0);
            ++retired;
        }
    }

    private CompanionPresentation presentation;

    @Before public void create() throws Exception {
        Native.reads = Native.sets = Native.retired = Native.directTaps = Native.result = 0;
        Native.ticket = 500;
        Native.noSnapshot = false;
        Native.current = "[1,4294967295,0,0]";
        createPresentation(1);
    }

    private void createPresentation(int language) throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        presentation = new CompanionPresentation(ctx,
                ctx.getSystemService(DisplayManager.class).getDisplay(0), CompanionViewState.DEFAULT, language);
        presentation.onCreate(null);
        presentation.setActivityForeground(true);
        ((ImageView) get("nativeMapView")).layout(0,0,240,180);
        publish(2, 3);
    }

    @After public void stop() {
        if (presentation != null) presentation.onStop();
    }

    @Test public void humanPacedSetUsesOriginalTicketAndFreshDisplayedFrame() throws Exception {
        Button row = open();
        assertTrue(row.getText().toString().startsWith("Set waypoint for Marker 1:"));
        assertFalse(row.getText().toString().contains("4294967295"));
        assertEquals(0, Native.sets);
        ShadowSystemClock.advanceBy(Duration.ofMillis(800));
        publish(2, 11);
        assertTrue(row.performClick());
        assertEquals(2, Native.reads);
        assertEquals(1, Native.sets);
        assertEquals(501, Native.setTicket);
        assertEquals(11, Native.projection);
        assertEquals(1, Native.first);
        assertEquals(4294967295L, Native.second);
        assertEquals(0, Native.directTaps);
        assertFalse(row.isEnabled());
        assertEquals("Setting waypoint.", status());
        poll();
        assertEquals("Setting waypoint.", status());
        Native.result = 1;
        poll();
        assertEquals("Waypoint set.", status());
        assertTrue(row.isEnabled());
    }

    @Test public void doesNotSubstituteMarkerOrUseAnOffCropOrDuplicatePair() throws Exception {
        Button row = open();
        for (String unsafe : new String[]{
                "[2,88,0,0]", "[1,4294967295,0.9,0]", "[1,4294967295,0,0],[1,4294967295,0.2,0]"}) {
            Native.current = unsafe;
            assertTrue(row.performClick());
            assertTrue(status().contains("not confirmed in view"));
        }
        assertEquals(0, Native.sets);
        assertEquals(0, Native.directTaps);
    }

    @Test public void refreshRetiresOldRowsAndFailureIsNotReportedAsSet() throws Exception {
        Button old = open();
        invoke("refreshMarkerSnapshot", new Class<?>[0]);
        assertEquals(1, Native.retired);
        assertEquals(0, Native.sets);
        old.performClick();
        assertEquals(0, Native.sets);
        row().performClick();
        assertEquals(502, Native.setTicket);
        Native.result = -1;
        poll();
        assertTrue(status().contains("not confirmed"));
    }

    @Test public void foregroundAndViewChangesRetirePendingInspectorTicket() throws Exception {
        Button old = open();
        publish(4, 6);
        assertEquals(1, Native.retired);
        assertEquals(View.GONE, ((View) get("markerPanel")).getVisibility());
        old.performClick();
        assertEquals(0, Native.sets);
        Button current = open();
        current.performClick();
        assertEquals(1, Native.sets);
        presentation.setActivityForeground(false);
        assertEquals(2, Native.retired);
        assertEquals(View.GONE, ((View) get("markerPanel")).getVisibility());
        assertEquals("", status());
        current.performClick();
        assertEquals(1, Native.sets);
    }

    @Test public void frenchInspectorFeedbackRequiresAnAcknowledgement() throws Exception {
        presentation.onStop();
        createPresentation(2);
        Button row = open();
        Native.current = "[2,88,0,0]";
        assertTrue(row.performClick());
        assertEquals("Impossible de confirmer que le rep\u00e8re est visible. Essayez d\u2019actualiser.", status());
        assertEquals(0, Native.sets);
        Native.current = "[1,4294967295,0,0]";
        assertTrue(row.performClick());
        assertEquals("D\u00e9finition du point de passage.", status());
        assertFalse(row.isEnabled());
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, ((View) get("markerActionStatus")).getAccessibilityLiveRegion());
        poll();
        assertEquals("D\u00e9finition du point de passage.", status());
        Native.result = -1;
        poll();
        assertEquals("Point de passage non confirm\u00e9. Essayez d\u2019actualiser.", status());
        Native.result = 0;
        assertTrue(row.performClick());
        Native.result = 1;
        poll();
        assertEquals("Point de passage d\u00e9fini.", status());
    }

    @Test public void frenchMarkerActionRetainsTheExactNativeIdentity() throws Exception {
        presentation.onStop();
        createPresentation(2);
        Button row = open();
        assertEquals("Définir un point de passage pour le repère 1 : au centre", row.getText().toString());
        assertEquals(0, Native.sets);
        assertTrue(row.performClick());
        assertEquals(1, Native.sets);
        assertEquals(1L, Native.first);
        assertEquals(4294967295L, Native.second);
    }

    @Test public void frenchInspectorAnnouncesItsVerifiedMarkerCount() throws Exception {
        presentation.onStop();
        createPresentation(2);
        assertNotNull(open());
        TextView summary = (TextView) get("markerSummary");
        assertEquals("Vue de la carte. 1 repère visible.", summary.getText().toString());
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, summary.getAccessibilityLiveRegion());
        assertEquals(0, Native.sets);
    }

    @Test public void frenchInspectorAnnouncesMissingSnapshotWithoutASelectableRow() throws Exception {
        presentation.onStop();
        createPresentation(2);
        Native.noSnapshot = true;
        assertTrue(((Button) get("mapMarkers")).performClick());
        TextView summary = (TextView) get("markerSummary");
        assertEquals("Les rep\u00e8res de cette image sont indisponibles. Essayez d\u2019actualiser.",
                summary.getText().toString());
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, summary.getAccessibilityLiveRegion());
        assertEquals(1, ((LinearLayout) get("markerRows")).getChildCount());
        assertEquals(0, Native.sets);
    }

    private Button open() throws Exception {
        Button button = (Button) get("mapMarkers");
        assertEquals(View.VISIBLE, button.getVisibility());
        assertTrue(button.performClick());
        return row();
    }

    private Button row() throws Exception {
        return (Button) ((LinearLayout) get("markerRows")).getChildAt(1);
    }

    private String status() throws Exception {
        return ((TextView) get("markerActionStatus")).getText().toString();
    }

    private void poll() throws Exception {
        invoke("pollMapWaypoint", new Class<?>[]{long.class}, SystemClock.elapsedRealtime());
    }

    private void publish(long view, long projection) throws Exception {
        int district = 32 | 64 | 2048;
        long now = SystemClock.elapsedRealtime();
        field("gameState").set(presentation, district);
        field("nativeMapVisible").set(presentation, true);
        field("nativeMapRequest").set(presentation, 100L);
        invoke("publishMapFrame", new Class<?>[]{long.class, int.class, Bitmap.class, long.class,
                long.class, long.class, long.class, int.class, long.class},
                100L, district, Bitmap.createBitmap(200,120,Bitmap.Config.ARGB_8888),
                now, 1L, view, projection, 2048, now);
    }

    private Object get(String key) throws Exception { return field(key).get(presentation); }
    private static Field field(String key) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(key);
        f.setAccessible(true);
        return f;
    }
    private void invoke(String key, Class<?>[] types, Object... args) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(key, types);
        m.setAccessible(true);
        m.invoke(presentation, args);
    }
}
