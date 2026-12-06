// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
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

/** The session-only Gear plan never writes to the synthetic journal or calls guest commands. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp")
public class CompanionTalismanLoadoutTest {
    private CompanionPresentation view;

    @Before public void start() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(context, context.getSystemService(DisplayManager.class).getDisplay(0), 2);
        view.onCreate(null);
        Field state = CompanionPresentation.class.getDeclaredField("gameState");
        state.setAccessible(true);
        state.setInt(view, 0);
        invoke("observeJournalGeneration", long.class, 1L);
    }
    @After public void close() { view.onStop(); }

    private void invoke(String method, Class<?> type, Object argument) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(method, type);
        m.setAccessible(true);
        m.invoke(view, argument);
    }
    private void publish(boolean live, JSONObject sample) throws Exception {
        invoke("updateJournal", String.class, (live ? "1" : "0") + sample);
    }
    private JSONObject sample() throws Exception {
        JSONArray rows = new JSONArray();
        int slot = 0;
        for (int shape : new int[]{1, 2, 3, 1, 14})
            rows.put(new JSONObject().put("slot", ++slot).put("shape", shape).put("color", 0)
                    .put("nameId", 22).put("protected", false).put("skills", new JSONArray("[1,0,0]")));
        return new JSONObject().put("talismans", rows).put("equipped", new JSONArray("[0,0,0]"));
    }
    private TextView find(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); ++i) {
                TextView child = find(group.getChildAt(i), text);
                if (child != null) return child;
            }
        }
        return null;
    }
    private TextView find(String text) { return find(view.getWindow().getDecorView(), text); }
    private Button control(String text) {
        TextView v = find(text);
        assertTrue(text, v instanceof Button && v.isEnabled());
        return (Button) v;
    }
    private void click(String text) { assertTrue(control(text).performClick()); }
    private void slot(int slot) {
        Button row = view.getWindow().getDecorView().findViewWithTag("inventory-slot-" + slot);
        assertNotNull("slot " + slot, row);
        assertTrue(row.performClick());
    }
    private void add(int number) { slot(number); click("Add to loadout"); }

    @Test public void threeDistinctShapesExplicitReplacementAndNamedTemporaryPlan() throws Exception {
        JSONObject data = sample();
        publish(true, data);
        click("Browse inventory");
        add(1); add(2); add(3);
        click("View loadout: My loadout (3/3)");
        assertNotNull(find("Session bookmarks only. Nothing is equipped."));
        click("Change plan name");
        assertNotNull(find("Hide loadout: Exploration (3/3)"));
        slot(4);
        assertNull(find("Add to loadout"));
        click("Replace planned Circle (slot 1)");
        slot(1);
        assertNotNull(find("Replace planned Circle (slot 4)"));
        click("Back to inventory");
        slot(4);
        click("Remove from loadout");
        assertNotNull(find("Hide loadout: Exploration (2/3)"));
        assertNotNull(find("Circle: Not planned"));
        click("Clear loadout");
        assertNull(find("Session bookmarks only. Nothing is equipped."));
        Field journal = CompanionPresentation.class.getDeclaredField("journal");
        journal.setAccessible(true);
        assertEquals(data.toString(), journal.get(view).toString());
    }

    @Test public void unknownShapeAndContradictoryEquippedSocketAreNotOffered() throws Exception {
        JSONObject data = sample();
        data.put("equipped", new JSONArray("[0,1,0]"));
        publish(true, data);
        click("Browse inventory");
        slot(1);
        assertNull(find("Add to loadout"));
        click("Back to inventory");
        slot(5);
        assertNull(find("Add to loadout"));
        click("Back to inventory");
        slot(2);
        assertNotNull(find("Add to loadout"));
    }

    @Test public void offscreenChangesRemoveOnlyAffectedSlotsAndNeverResurrectThem() throws Exception {
        JSONObject data = sample();
        publish(true, data);
        click("Browse inventory");
        add(1); add(2); add(3);
        invoke("showPage", int.class, 1);
        JSONArray rows = data.getJSONArray("talismans");
        rows.getJSONObject(1).put("nameId", 44); // same shape, slot, color, skills: replaced.
        rows.getJSONObject(2).put("protected", true); // toggling lock alone preserves identity.
        rows.remove(0); // removed.
        publish(true, data);
        publish(true, sample()); // no stale bookmarks may reappear.
        invoke("showPage", int.class, 2);
        click("View loadout: My loadout (1/3)");
        assertNotNull(find("Circle: Not planned"));
        assertNotNull(find("Crescent: Not planned"));
        slot(3);
        assertNotNull(find("Remove from loadout"));
    }

    @Test public void rejectStaleButtonAndDropEverythingAcrossStaleInvalidAndTitleBoundaries() throws Exception {
        JSONObject data = sample();
        publish(true, data);
        click("Browse inventory");
        slot(1);
        Button stale = control("Add to loadout");
        click("Back to inventory");
        stale.performClick();
        assertNull(find("View loadout: My loadout (1/3)"));
        add(1);
        publish(false, data);
        publish(true, data);
        slot(1);
        assertNotNull(find("Add to loadout"));
        click("Add to loadout");
        publish(true, new JSONObject().put("talismans", "broken"));
        publish(true, data);
        assertNull(find("View loadout: My loadout (1/3)"));
        add(1);
        invoke("observeJournalGeneration", long.class, 2L);
        publish(true, data);
        assertNull(find("View loadout: My loadout (1/3)"));
        slot(1);
        assertNotNull(find("Add to loadout"));
    }
}
