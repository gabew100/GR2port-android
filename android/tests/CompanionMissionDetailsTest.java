// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp-mdpi")
public class CompanionMissionDetailsTest {
    private CompanionPresentation ui;

    @Before public void start() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ui = new CompanionPresentation(context, context.getSystemService(DisplayManager.class).getDisplay(0));
        ui.onCreate(null);
        field("gameState").setInt(ui, 0);
        ui.setActivityForeground(true);
    }

    @After public void finish() { ui.onStop(); }

    private static Field field(String name) throws Exception {
        Field field = CompanionPresentation.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private Object get(String name) throws Exception { return field(name).get(ui); }

    private void call(String name, Class<?> type, Object argument) throws Exception {
        Method method = CompanionPresentation.class.getDeclaredMethod(name, type);
        method.setAccessible(true);
        method.invoke(ui, argument);
    }

    private void page(int index) throws Exception { call("showPage", int.class, index); }

    private void journal(JSONObject data) throws Exception { call("updateJournal", String.class, "1" + data); }

    private JSONObject active(long revision, String selected) throws Exception {
        return new JSONObject().put("CurrentMissionName", "eps04_a").put("missionObjective", "Find the marker")
                .put("availableMissions", new JSONArray().put("sm01").put("ep05"))
                .put("waypointRevision", revision).put("selectedMission", selected);
    }

    private TextView find(View view, String text) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView && text.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private TextView find(String text) throws Exception { return find((View)get("root"), text); }

    private void click(String text) throws Exception {
        TextView button = find(text);
        assertTrue(text + " is a visible button", button instanceof Button);
        assertTrue(button.performClick());
    }

    private void preDraw() throws Exception {
        View root = (View)get("root");
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 360);
        scroll().getViewTreeObserver().dispatchOnPreDraw();
    }

    private ScrollView scroll() throws Exception { return (ScrollView)get("scroll"); }

    private void assertVisibleInViewport(View target) throws Exception {
        assertNotNull(target);
        Rect bounds = new Rect();
        target.getDrawingRect(bounds);
        scroll().offsetDescendantRectToMyCoords(target, bounds);
        int top = scroll().getScrollY();
        assertTrue("visible view bounds " + bounds + " at " + top,
                bounds.top >= top && bounds.top < top + scroll().getHeight());
    }

    private void assertNoGameplayActionOrFocus() throws Exception {
        assertTrue((ui.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
        assertEquals(0L, get("missionWaypointRequest"));
        assertEquals(0L, get("objectiveRequest"));
    }

    @Test public void objectiveAndReadyTrackedWaypointHaveIndependentObservedStates() throws Exception {
        journal(active(7, "sm01"));
        page(1);
        TextView summary = find("Tracked waypoint: Side mission 01");
        TextView objective = find("Find the marker");
        assertNotNull(summary);
        assertNotNull(objective);
        journal(active(6, "ep05")); // An older observation cannot replace the newer waypoint.
        assertSame(summary, find("Tracked waypoint: Side mission 01"));
        assertSame(objective, find("Find the marker"));
        JSONObject partial = active(8, "");
        partial.remove("selectedMission");
        partial.remove("waypointRevision");
        journal(partial);
        assertEquals(View.GONE, summary.getVisibility());
        assertEquals("", summary.getText().toString()); // Incomplete is not reported as clear.
        journal(active(8, "ep05"));
        assertSame(summary, find("Tracked waypoint: Episode 05"));
        journal(active(9, ""));
        assertEquals(View.GONE, summary.getVisibility());
        assertSame(objective, find("Find the marker"));
        assertNoGameplayActionOrFocus();
    }

    @Test public void mapOpeningFocusesExactActiveIdWhenVisibleNamesCollide() throws Exception {
        field("missionText").set(ui, new JSONObject().put("eps04", "Same label").put("sm01", "Same label"));
        journal(active(1, "sm01"));
        assertNotNull(find("Mission in progress"));
        click("Mission details");
        preDraw();
        assertTrue("scrolled to the active objective instead of the list header", scroll().getScrollY() > 0);
        assertVisibleInViewport(find("Same label")); // First occurrence is on the active card.
        assertVisibleInViewport(find("Find the marker"));
        assertFalse(find("Find the marker").hasFocus());
        assertNoGameplayActionOrFocus();
    }

    @Test public void mapOpeningRevealsTrackedRowEvenLateInReadyList() throws Exception {
        JSONArray ready = new JSONArray();
        for (int i = 10; i <= 40; i++) ready.put("sm" + i);
        journal(new JSONObject().put("availableMissions", ready).put("waypointRevision", 1)
                .put("selectedMission", "sm39"));
        assertNotNull(find("Tracked mission"));
        click("Mission details");
        preDraw();
        assertTrue("did not stop at the header", scroll().getScrollY() > 500);
        assertVisibleInViewport(find("Side mission 39"));
        assertNoGameplayActionOrFocus();
    }

    @Test public void mapOpeningShowsExactFilteredReadyRowWithoutResettingFilter() throws Exception {
        journal(new JSONObject().put("availableMissions", new JSONArray().put("sm01").put("ep05").put("sm02")));
        page(1);
        click("Story");
        assertNull(find("Side mission 01"));
        page(0);
        assertNotNull(find("Side mission 01"));
        click("Mission details");
        preDraw();
        assertNotNull(find("From the map"));
        assertVisibleInViewport(find("Side mission 01"));
        assertNull(find("Side mission 02"));
        assertEquals(CompanionUiState.MissionFilter.STORY, ui.viewState().filter);
        page(0);
        page(1); // A normal tab visit has no map-specific override.
        assertNull(find("From the map"));
        assertNull(find("Side mission 01"));
        assertNoGameplayActionOrFocus();
    }

    @Test public void preDrawCannotRevealCancelledOrReboundIdentity() throws Exception {
        call("observeJournalGeneration", long.class, 1L);
        journal(active(1, "sm01"));
        click("Mission details");
        ViewTreeObserver.OnPreDrawListener old = (ViewTreeObserver.OnPreDrawListener)get("missionDetailsPreDraw");
        assertNotNull(old);
        journal(active(2, "sm01").put("CurrentMissionName", "ep02"));
        assertNull(get("missionDetailsPreDraw"));
        old.onPreDraw(); // Simulate an in-flight traversal callback after removal.
        preDraw();
        assertEquals(0, scroll().getScrollY());

        page(0);
        click("Mission details");
        assertNotNull(get("missionDetailsPreDraw"));
        ui.setActivityForeground(false);
        assertNull(get("missionDetailsPreDraw"));
        assertNull(find("Tracked waypoint: Side mission 01"));
        preDraw();
        assertEquals(0, scroll().getScrollY());
        ui.setActivityForeground(true);
        page(0);
        click("Mission details");
        assertNull(get("missionDetailsPreDraw")); // Resume alone is not a fresh guest read.
        journal(active(3, "sm01").put("CurrentMissionName", "ep02"));
        page(0);
        click("Mission details");
        assertNotNull(get("missionDetailsPreDraw"));
        call("observeJournalGeneration", long.class, 2L);
        assertNull(get("missionDetailsPreDraw"));
        preDraw();
        assertEquals(0, scroll().getScrollY());
    }

    @Test public void recordedWaypointDoesNotBecomeALiveMapDeepLink() throws Exception {
        JSONObject selected = new JSONObject().put("availableMissions", new JSONArray().put("sm01"))
                .put("waypointRevision", 1).put("selectedMission", "sm01");
        journal(selected);
        selected.remove("waypointRevision");
        selected.remove("selectedMission");
        journal(selected);
        assertNotNull(find("Last recorded waypoint"));
        click("Mission details");
        assertNull(get("missionDetailsPreDraw"));
        preDraw();
        assertEquals(0, scroll().getScrollY());
        assertNoGameplayActionOrFocus();
    }
}
