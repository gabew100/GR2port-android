// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class CompanionCleanMapTest {
    @Test @Config(qualifiers = "w320dp-h360dp-mdpi")
    public void shortDisplayRestoresTheOriginalMapInOneTap() throws Exception {
        exercise(320, 360, 1f);
    }

    @Test @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void largeFontAndPinnedWaypointStayUsableInBothModes() throws Exception {
        exercise(480, 420, 2f);
    }

    @Test @Config(qualifiers = "w620dp-h540dp-mdpi")
    public void spaciousMapRestoresGaugesAndInspectedDistrictControls() throws Exception {
        exercise(620, 540, 1f);
    }

    private void exercise(int w, int h, float scale) throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        CompanionPresentation p = new CompanionPresentation(ctx,
                ctx.getSystemService(DisplayManager.class).getDisplay(0), 0);
        Resources resources = p.getContext().getResources();
        Configuration old = new Configuration(resources.getConfiguration());
        Configuration config = new Configuration(old);
        config.fontScale = scale;
        try {
            resources.updateConfiguration(config, null);
            p.onCreate(null);
            p.setActivityForeground(true);
            field("gameState").set(p, 32 | 64 | 512 | 2048 | 4096);
            field("nativeMapVisible").set(p, true);
            field("mapInputReady").set(p, true);
            field("nativeMapFramePage").set(p, 1L);
            field("nativeMapFrameView").set(p, 2L);
            field("nativeMapFrameTime").set(p, 100L);
            field("nativeMapFrameProjection").set(p, 3L);
            field("nativeMapFrameDisplay").set(p, 2048); // The displayed District draw is ready.
            invoke(p, "updateState", new Class<?>[0]);
            TextView objective = (TextView) view(p, "mapObjective");
            objective.setVisibility(View.VISIBLE);
            objective.setText("Follow the signal across the entire district");
            Button toggle = (Button) view(p, "mapLayoutToggle");
            View strip = view(p, "mapInfoStrip"), brand = view(p, "brand"), map = view(p, "nativeMapView");
            ViewGroup root = (ViewGroup) view(p, "root");
            layout(root, w, h);
            assertEquals(View.VISIBLE, strip.getVisibility());
            assertFalse(toggle.isSelected());
            assertTrue(toggle.getContentDescription().toString().contains("Clean map"));
            int fullHeight = map.getHeight(), fullGauges = brand.getVisibility();
            controls(p, root);
            int initialState = (int) field("gameState").get(p);
            toggle.performClick();
            layout(root, w, h);
            assertTrue(toggle.isSelected());
            assertTrue(toggle.getText().toString().startsWith("Restore"));
            assertEquals("Restore map information", toggle.getContentDescription().toString());
            assertEquals(View.GONE, strip.getVisibility());
            assertEquals(View.GONE, brand.getVisibility());
            assertTrue("more room for the map", map.getHeight() > fullHeight);
            assertEquals(initialState, field("gameState").get(p));
            assertEquals("No marker/action request as a side effect", 0L, field("mapWaypointRequest").get(p));
            assertEquals(View.GONE, view(p, "markerPanel").getVisibility());
            controls(p, root);
            toggle.performClick();
            layout(root, w, h);
            assertFalse(toggle.isSelected());
            assertEquals(View.VISIBLE, strip.getVisibility());
            assertEquals("restored gauges; map heights " + fullHeight + " / " + map.getHeight() +
                    ", zoom height " + view(p, "zoomInButton").getHeight(), fullGauges, brand.getVisibility());
            assertEquals(fullHeight, map.getHeight());
            assertEquals("Follow the signal across the entire district", objective.getText().toString());
            controls(p, root);
            toggle.performClick();
            invoke(p, "showPage", new Class<?>[]{int.class}, 1);
            layout(root, w, h);
            assertEquals("Other tabs keep their gauges", View.VISIBLE, brand.getVisibility());
            assertEquals(View.GONE, view(p, "mapPanel").getVisibility());
            invoke(p, "showPage", new Class<?>[]{int.class}, 0);
            layout(root, w, h);
            assertEquals(View.GONE, brand.getVisibility());
            assertEquals(View.GONE, strip.getVisibility());
            assertTrue(toggle.isEnabled());
            toggle.performClick(); // Presentation preference can be restored without a live map.
            layout(root, w, h);
            assertEquals(View.VISIBLE, strip.getVisibility());
            assertFalse(toggle.isSelected());
        } finally {
            resources.updateConfiguration(old, null);
            p.onStop();
        }
    }

    private static void controls(CompanionPresentation p, ViewGroup root) throws Exception {
        ArrayList<Rect> seen = new ArrayList<>();
        for (String name : new String[]{"mapLayoutToggle", "mapMarkers", "worldMapButton", "quickMenuButton",
                "zoomInButton", "zoomOutButton", "centerMapButton", "clearMapWaypoint"}) {
            View v = view(p, name);
            assertEquals(name, View.VISIBLE, v.getVisibility());
            assertTrue(name, v.isEnabled());
            Rect box = new Rect(0, 0, v.getWidth(), v.getHeight());
            root.offsetDescendantRectToMyCoords(v, box);
            assertTrue(name + ": " + box, box.width() >= 48 && box.height() >= 48 && box.left >= 0 &&
                    box.top >= 0 && box.right <= root.getWidth() && box.bottom <= root.getHeight());
            for (Rect other : seen) assertFalse(name + ": " + box + " overlaps " + other, Rect.intersects(box, other));
            seen.add(box);
        }
    }

    private static Field field(String key) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(key);
        f.setAccessible(true);
        return f;
    }
    private static View view(CompanionPresentation p, String key) throws Exception {
        return (View) field(key).get(p);
    }
    private static void invoke(CompanionPresentation p, String key, Class<?>[] types, Object... args) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(key, types);
        m.setAccessible(true);
        m.invoke(p, args);
    }
    private static void layout(View root, int w, int h) {
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
    }
}
