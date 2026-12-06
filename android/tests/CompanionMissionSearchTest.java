// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp")
public class CompanionMissionSearchTest {
    private CompanionPresentation view;
    @Before public void start() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(c, c.getSystemService(DisplayManager.class).getDisplay(0), 1);
        view.onCreate(null);
        field("gameState").setInt(view, 0);
    }
    @After public void finish() { view.onStop(); }
    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private void call(String name, Class<?> type, Object value) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, type);
        m.setAccessible(true);
        m.invoke(view, value);
    }
    private void live(JSONObject j) throws Exception { call("updateJournal", String.class, "1" + j); }
    private JSONObject data() throws Exception {
        return new JSONObject().put("CurrentMissionName", "eps04_a").put("ReadyMissionName", "sm77")
                .put("availableMissions", new JSONArray().put("sm01").put("sm02").put("sm01"))
                .put("MissionReplay", "ep04").put("waypointRevision", 3).put("selectedMission", "cm07");
    }
    private List<String> ids(CompanionMissionSearch.Results r) {
        List<String> ids = new ArrayList<>();
        for (CompanionMissionSearch.Row row : r.rows) ids.add(row.id);
        return ids;
    }
    private View root() { return view.getWindow().getDecorView(); }
    private TextView find(View v, String text, boolean buttonOnly) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView && (!buttonOnly || v instanceof Button) && text.contentEquals(((TextView)v).getText()))
            return (TextView)v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)v).getChildCount(); i++) {
            TextView hit = find(((ViewGroup)v).getChildAt(i), text, buttonOnly);
            if (hit != null) return hit;
        }
        return null;
    }
    private TextView find(String text) { return find(root(), text, false); }
    private Button button(String text) { return (Button)find(root(), text, true); }
    private void click(String text) {
        Button b = button(text);
        assertNotNull(text, b); assertTrue(text, b.isEnabled()); assertTrue(b.performClick());
    }
    private void assertClean(View v, String secret) {
        if (v.getVisibility() != View.VISIBLE) return; // Other tabs are outside the accessibility tree.
        assertFalse(v instanceof EditText);
        if (v instanceof TextView) assertFalse(((TextView)v).getText().toString().contains(secret));
        assertFalse(String.valueOf(v.getContentDescription()).contains(secret));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)v).getChildCount(); i++)
            assertClean(((ViewGroup)v).getChildAt(i), secret);
    }

    @Test public void onlyExactLiveAllowlistCanEvenRequestTitle() throws Exception {
        JSONObject j = data();
        ArrayList<String> lookedUp = new ArrayList<>();
        CompanionMissionSearch.Titles titles = id -> { lookedUp.add(id); return ""; };
        var all = CompanionMissionSearch.find(true, j, 3, "cm07", titles, "");
        List<String> allowed = Arrays.asList("eps04", "cm07", "sm01", "sm02");
        assertEquals(allowed, lookedUp); assertEquals(allowed, ids(all));
        assertTrue(all.rows.get(0).current); assertTrue(all.rows.get(1).selected);
        assertTrue(all.rows.get(2).ready);
        lookedUp.clear();
        assertTrue(CompanionMissionSearch.find(false, j, 3, "cm07", titles, "").rows.isEmpty());
        assertTrue(lookedUp.isEmpty());
        j.put("availableMissions", new JSONArray().put("sm01").put(99));
        var partial = CompanionMissionSearch.find(true, j, 5, "cm07", titles, "");
        assertFalse(partial.readyKnown); assertEquals(Arrays.asList("eps04"), ids(partial));
        j.remove("availableMissions"); j.put("CurrentMissionName", "sm08_invented");
        assertTrue(CompanionMissionSearch.find(true, j, 3, "cm09", titles, "").rows.isEmpty());
    }

    @Test public void searchFindsLocalizedWordsButNeverAnUnobservedTitleAlias() throws Exception {
        JSONObject j = data();
        CompanionMissionSearch.Titles titles = id -> id.equals("sm01") ? "L'été à la cité" :
                id.equals("sm02") ? "بوابة المدينة" : id.equals("ep04") ? "Secret archive" : "";
        for (String prefix : new String[]{"CITE", "cité", "Cite\u0301", "ét", "ET"})
            assertEquals(prefix, Arrays.asList("sm01"), ids(CompanionMissionSearch.find(true, j, 3, "cm07", titles, prefix)));
        assertEquals(Arrays.asList("sm02"), ids(CompanionMissionSearch.find(true, j, 3, "cm07", titles, "المد")));
        CompanionMissionSearch.Titles kana = id -> id.equals("sm01") ? "ガラス" : id.equals("sm02") ? "カラス" : "";
        assertEquals(Arrays.asList("sm01"), ids(CompanionMissionSearch.find(true, j, 3, "cm07", kana, "ガ")));
        assertEquals(Arrays.asList("sm02"), ids(CompanionMissionSearch.find(true, j, 3, "cm07", kana, "カ")));
        assertTrue(CompanionMissionSearch.find(true, j, 3, "cm07", titles, "secret").rows.isEmpty());
        assertEquals(Arrays.asList("eps04"), ids(CompanionMissionSearch.find(true, j, 3, "cm07", titles, "EPS04")));
        assertFalse(CompanionMissionSearch.find(true, j, 3, "cm07", titles, "").next.contains("z"));
    }

    @Test public void touchSearchDoesNotOwnImeSendWaypointsOrShowHiddenKeys() throws Exception {
        field("missionText").set(view, new JSONObject().put("sm01", "Cité").put("ep04", "ZZZ secret")
                .put("sm77", "ZZZ secret").put("ep99", "ZZZ secret"));
        live(data()); click("Search live missions");
        assertNotNull(find("eps04")); assertNotNull(find("Cité")); assertNull(button("z"));
        assertTrue((view.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
        assertClean(root(), "ZZZ secret");
        click("c"); click("i"); assertNotNull(find("Starts with: ci"));
        assertNotNull(find("Cité")); assertNull(find("eps04")); assertNull(find("Set waypoint"));
        assertEquals(0L, field("missionWaypointRequest").getLong(view));
        click("Undo letter"); assertNotNull(find("Starts with: c"));
        click("Clear search"); assertNotNull(find("eps04"));
        click("Back to missions"); assertNotNull(button("Search live missions"));
    }

    @Test public void closesOnLossTitleAndPageExitAndRejectsDetachedControls() throws Exception {
        JSONObject j = data(); call("observeJournalGeneration", long.class, 1L);
        live(j); click("Search live missions"); click("e"); Button stale = button("p");
        assertNotNull(stale);
        call("updateJournal", String.class, "0" + j);
        assertNull(button("Back to missions")); assertNull(button("Search live missions"));
        live(j); click("Search live missions"); stale.performClick();
        assertNotNull(find("Tap letters from a mission name or ID."));
        click("s"); call("showPage", int.class, 0); call("showPage", int.class, 1);
        assertNotNull(button("Search live missions")); click("Search live missions");
        assertEquals("", field("missionQuery").get(view));
        call("observeJournalGeneration", long.class, 2L);
        assertNull(button("Back to missions")); assertNull(button("Search live missions"));
        live(new JSONObject().put("availableMissions", new JSONArray()));
        click("Search live missions"); assertNotNull(find("No live missions reported"));
        assertNull(find("eps04"));
    }

    @Test public void typeChangesStaleSelectionsAndReadyPagesCannotLeakPriorRows() throws Exception {
        JSONObject j = data(); JSONArray ready = new JSONArray();
        for (int i = 10; i < 32; i++) ready.put("sm" + i);
        j.put("availableMissions", ready); live(j); click("Search live missions");
        assertNotNull(find("Showing 1–8 of 24")); click("Next results");
        assertNotNull(find("Showing 9–16 of 24"));
        // A string with identical JSON spelling is not an observed array. An old revision
        // does not resurrect the old selection, even if that was once a valid ID.
        j.put("availableMissions", ready.toString()).put("waypointRevision", 1);
        live(j);
        assertNotNull(find("Ready list unavailable")); assertNotNull(find("Showing 1–1 of 1"));
        assertNull(find("cm07")); assertNull(find("sm10")); assertNull(button("Next results"));
        j.remove("CurrentMissionName"); live(j); assertNotNull(find("No live missions reported"));
    }

    @Test public void letterPagesOnlyUseCurrentNamesAndBackgroundClearsTheQuery() throws Exception {
        JSONObject j = data(); JSONObject names = new JSONObject();
        JSONArray ready = new JSONArray();
        for (int i = 10; i < 22; i++) {
            String id = "sm" + i;
            ready.put(id); names.put(id, Character.toString((char)('a' + i - 10)));
        }
        names.put("sm93", "Z never observed");
        field("missionText").set(view, names);
        j.put("availableMissions", ready); live(j); click("Search live missions");
        assertNull(button("z")); assertNull(button("k"));
        click("More letters (1/2)"); click("k");
        assertNotNull(find("Starts with: k")); assertNotNull(find("Showing 1–1 of 1"));
        view.setActivityForeground(false);
        assertNull(button("Back to missions")); assertEquals("", field("missionQuery").get(view));
    }
}
