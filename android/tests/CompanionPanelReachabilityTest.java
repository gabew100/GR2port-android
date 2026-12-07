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
import android.widget.ScrollView;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CompanionPanelReachabilityTest {
    @Test @Config(qualifiers = "w320dp-h360dp-mdpi")
    public void compactLowerPanel() throws Exception { exercise(320, 360, 1f); }

    @Test @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void largeTextLowerPanel() throws Exception { exercise(480, 420, 2f); }

    @Test @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void moderatelyLargeTextLowerPanel() throws Exception { exercise(480, 420, 1.5f); }

    @Test @Config(qualifiers = "w800dp-h480dp-mdpi")
    public void wideExternalPanel() throws Exception { exercise(800, 480, 1f); }

    @Test @Config(qualifiers = "en-rUS-w320dp-h360dp-mdpi")
    public void localizedCameraActionsRemainReachableAtTwoHundredPercent() throws Exception {
        width = 320;
        height = 360;
        Context ctx = RuntimeEnvironment.getApplication();
        p = new CompanionPresentation(ctx, ctx.getSystemService(DisplayManager.class).getDisplay(0),
                new CompanionViewState(0, CompanionUiState.MissionFilter.ALL,
                        CompanionViewState.GearSection.EQUIPPED, 0, 0), 2);
        Resources resources = p.getContext().getResources();
        Configuration prior = new Configuration(resources.getConfiguration());
        Configuration cfg = new Configuration(prior);
        cfg.fontScale = 2f;
        try {
            resources.updateConfiguration(cfg, null);
            p.onCreate(null);
            p.onStart();
            p.setActivityForeground(true);
            root = (ViewGroup) get("root");
            scroll = (ScrollView) get("scroll");
            field("gameState").setInt(p, 4);
            page(3);
            Method picture = CompanionPresentation.class.getDeclaredMethod("updateCameraPictureEpoch", long.class);
            picture.setAccessible(true);
            picture.invoke(p, 1L);
            for (String label : new String[] {"Ranger l\u2019appareil photo",
                    "Agrandir la vue en direct", "Enregistrer la capture"}) {
                TextView target = (TextView) required(label);
                reachable(target);
                android.text.Layout layout = target.getLayout();
                assertNotNull(label, layout);
                for (int line = 0; line < layout.getLineCount(); line++)
                    assertEquals(label, 0, layout.getEllipsisCount(line));
                assertEquals(label, label.length(), layout.getLineEnd(layout.getLineCount() - 1));
            }
        } finally {
            p.onStop();
            resources.updateConfiguration(prior, null);
        }
    }

    private static final String LONG_NAME = "Look for the lost pendant near the entrance to the clock tower";
    private static final String LONG_SKILL = "Extended gravity recovery while exploring the upper districts";
    private static final String OBJECTIVE = "Follow the signal and find the marked person at the eastern end of the plaza";

    private CompanionPresentation p;
    private ViewGroup root;
    private ScrollView scroll;
    private int width, height;

    private void exercise(int w, int h, float scale) throws Exception {
        width = w;
        height = h;
        Context ctx = RuntimeEnvironment.getApplication();
        p = new CompanionPresentation(ctx, ctx.getSystemService(DisplayManager.class).getDisplay(0), 0);
        Resources resources = p.getContext().getResources();
        Configuration prior = new Configuration(resources.getConfiguration());
        Configuration cfg = new Configuration(prior);
        cfg.fontScale = scale;
        try {
            resources.updateConfiguration(cfg, null);
            p.onCreate(null);
            p.onStart();
            p.setActivityForeground(true);
            root = (ViewGroup) get("root");
            scroll = (ScrollView) get("scroll");
            field("gameState").setInt(p, 0);
            field("missionText").set(p, new JSONObject().put("ep04", LONG_NAME).put("sm01", LONG_NAME + " (side)"));
            field("skillText").set(p, new JSONObject().put("skills", new JSONObject().put("17", new JSONObject()
                    .put("name", LONG_SKILL).put("detail", LONG_NAME))).put("names", new JSONObject().put("33", LONG_NAME)));
            JSONArray items = new JSONArray();
            for (int i = 1; i <= 17; ++i)
                items.put(new JSONObject().put("slot", i).put("shape", 1).put("nameId", 33).put("color", 0).put("protected", false)
                        .put("skills", new JSONArray().put(17).put(0).put(0)));
            JSONObject journal = new JSONObject().put("CurrentMissionName", "ep04").put("missionObjective", OBJECTIVE)
                    .put("availableMissions", new JSONArray().put("sm01").put("ep05")).put("waypointRevision", 1)
                    .put("selectedMission", "sm01").put("talismans", items).put("equipped", new JSONArray().put(1).put(0).put(0));
            Method update = CompanionPresentation.class.getDeclaredMethod("updateJournal", String.class);
            update.setAccessible(true);
            update.invoke(p, "1" + journal);

            page(1);
            assertNotNull(find(root, OBJECTIVE));
            assertNotNull(find(root, "Tracked waypoint: " + LONG_NAME + " (side)"));
            activate("Show objective history");
            assertNotNull(find(root, "Hide objective history"));
            activate("Search live missions");
            activate("Back to missions");

            page(2);
            activate("Browse inventory");
            activate("Next"); // Beyond 16 long inventory rows, not just attached to the hierarchy.
            assertTrue("fixture actually scrolled", lastScroll > 0);
            View stone = root.findViewWithTag("inventory-slot-17");
            assertNotNull(stone);
            reachable(stone);
            assertTrue(stone.performClick());
            activate("Back to inventory");
            activate("Skill: All");
            View option = root.findViewWithTag("inventory-option-17");
            assertNotNull(option);
            reachable(option);
            assertTrue(option.performClick());
            reachable(required("Skill: " + LONG_SKILL));

            page(3);
            field("gameState").setInt(p, 4); // Actual in-game Camera open in the synthetic sample.
            Method picture = CompanionPresentation.class.getDeclaredMethod("updateCameraPictureEpoch", long.class);
            picture.setAccessible(true);
            picture.invoke(p, 1L);
            reachable(required("Save screenshot")); // Layout only; never issue a native capture.
            activate("Guides: Off");
            assertNotNull(find(root, "Guides: Thirds"));
            activate("Saved gallery");
            activate("Back to session photos");
        } finally {
            p.onStop();
            resources.updateConfiguration(prior, null);
        }
    }

    private int lastScroll;

    private void page(int which) throws Exception {
        Button[] tabs = (Button[]) get("tabs");
        assertTrue(tabs[which].performClick());
        assertEquals(which, p.selectedTab());
        measure();
    }

    private void activate(String name) {
        View target = required(name);
        reachable(target);
        assertTrue(name, target.performClick());
    }

    private View required(String name) {
        View result = find(root, name);
        assertNotNull(name, result);
        return result;
    }

    private static View find(View v, String text) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup children = (ViewGroup) v;
            for (int i = 0; i < children.getChildCount(); ++i) {
                View found = find(children.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void reachable(View target) {
        measure();
        assertTrue("action enabled", target.isEnabled() && target.isClickable());
        Rect box = new Rect(0, 0, target.getWidth(), target.getHeight());
        scroll.offsetDescendantRectToMyCoords(target, box);
        scroll.scrollTo(0, box.centerY() - scroll.getHeight() / 2);
        lastScroll = scroll.getScrollY(); // ScrollView itself clamps the request to its actual range.
        box.offset(0, -lastScroll);
        Rect viewport = new Rect(scroll.getPaddingLeft(), scroll.getPaddingTop(),
                scroll.getWidth() - scroll.getPaddingRight(), scroll.getHeight() - scroll.getPaddingBottom());
        String name = target instanceof TextView ? ((TextView) target).getText().toString() : "item";
        assertTrue(name + " off-screen or clipped " + box + " in " + viewport, viewport.contains(box));
        assertTrue(name + " below 48dp " + box, box.width() >= 48 && box.height() >= 48);
        Rect screenViewport = new Rect();
        scroll.getDrawingRect(screenViewport); // Drawing coordinates include the current scroll offset.
        root.offsetDescendantRectToMyCoords(scroll, screenViewport);
        assertTrue("viewport outside display: " + screenViewport, new Rect(0, 0, width, height).contains(screenViewport));
    }

    private void measure() {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private Object get(String name) throws Exception { return field(name).get(p); }
}
