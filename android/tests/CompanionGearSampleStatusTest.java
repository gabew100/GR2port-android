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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp-mdpi")
public class CompanionGearSampleStatusTest {
    private static final String COLD = "Waiting for save data";
    private static final String RECORDED = "Showing last recorded progress";
    private static final String EQUIPPED_MISSING_LIVE = "Equipped talisman data unavailable in this update";
    private static final String EQUIPPED_MISSING_RECORDED = "Equipped talisman data missing from last recorded data";
    private static final String UPGRADES_MISSING_LIVE = "Upgrade data unavailable in this update";
    private static final String UPGRADES_MISSING_RECORDED = "Upgrade data missing from last recorded data";

    private CompanionPresentation ui;
    private View root;
    private Method update;

    @Before public void start() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ui = new CompanionPresentation(context, context.getSystemService(DisplayManager.class).getDisplay(0), 2);
        ui.onCreate(null);
        Field state = CompanionPresentation.class.getDeclaredField("gameState");
        state.setAccessible(true);
        state.setInt(ui, 0);
        ui.setActivityForeground(true);
        Field container = CompanionPresentation.class.getDeclaredField("root");
        container.setAccessible(true);
        root = (View) container.get(ui);
        update = CompanionPresentation.class.getDeclaredMethod("updateJournal", String.class);
        update.setAccessible(true);
    }

    @After public void stop() { ui.onStop(); }

    @Test public void equippedStatusDistinguishesColdPartialCachedAndObservedEmpty() throws Exception {
        assertTrue(has(COLD));
        assertFalse(has(EQUIPPED_MISSING_LIVE));
        JSONObject journal = new JSONObject().put("Level", 5);
        publish(true, journal);
        assertFalse(has(COLD));
        assertTrue(has(EQUIPPED_MISSING_LIVE));
        assertFalse(has("Empty"));
        assertTrue(has("Browse inventory")); // Status never closes the independently readable inventory.

        publish(false, journal);
        assertTrue(has(RECORDED));
        assertTrue(has(EQUIPPED_MISSING_RECORDED));
        assertFalse(has(EQUIPPED_MISSING_LIVE));

        JSONArray emptySlots = new JSONArray().put(0).put(0).put(0);
        journal.put("equipped", emptySlots.toString());
        publish(true, journal);
        assertTrue(has(EQUIPPED_MISSING_LIVE));
        assertFalse(has("Empty"));

        journal.put("equipped", emptySlots);
        publish(true, journal); // Same optString() value, but now an actual complete slot array.
        assertTrue(has("Equipped"));
        assertTrue(has("Empty"));
        assertFalse(has(EQUIPPED_MISSING_LIVE));
        publish(false, journal);
        assertTrue(has(RECORDED));
        assertTrue(has("Empty"));
        assertFalse(has(EQUIPPED_MISSING_RECORDED));
    }

    @Test public void missingOrUntypedSlotCannotReadAsZeroWhileKnownNeighborCan() throws Exception {
        JSONObject journal = new JSONObject().put("equipped", new JSONArray());
        publish(true, journal);
        assertTrue(has("Unavailable"));
        assertFalse(has("Empty"));

        journal.put("equipped", new JSONArray().put("0").put(0).put(-1));
        publish(true, journal);
        assertTrue(has("Unavailable")); // Slot one did not give a typed zero.
        assertFalse(has("Empty"));
        assertEquals(1, countDescriptionPrefix(root, "Empty,")); // Slot two is explicitly empty.

        journal.put("equipped", new JSONArray().put(0));
        publish(true, journal);
        assertFalse(has("Empty")); // Native never reports an authoritative one-slot equipment list.
        assertEquals(0, countDescriptionPrefix(root, "Empty,"));
    }

    @Test public void upgradesDistinguishMissingWrongTypeAndKnownZeroWithoutChangingPlanControls() throws Exception {
        JSONObject journal = new JSONObject().put("Level", "0");
        publish(true, journal);
        Button powerUp = (Button) find(root, "Power Up");
        assertNotNull(powerUp);
        assertTrue(powerUp.performClick());
        assertTrue(has(UPGRADES_MISSING_LIVE));
        assertFalse(has("Base level 0"));
        assertFalse(has("Mark next upgrade"));

        publish(false, journal);
        assertTrue(has(RECORDED));
        assertTrue(has(UPGRADES_MISSING_RECORDED));
        assertFalse(has(UPGRADES_MISSING_LIVE));

        JSONObject upgrades = new JSONObject().put("Combat", new JSONObject().put("level", 0).put("cap", 0));
        journal.put("upgrades", upgrades.toString());
        publish(true, journal);
        assertTrue(has(UPGRADES_MISSING_LIVE));
        assertFalse(has("Level 0 / 0"));

        journal.put("upgrades", upgrades);
        publish(true, journal); // Unlike text containing JSON, the object is an actual sample.
        assertFalse(has(UPGRADES_MISSING_LIVE));
        assertTrue(has("Level 0 / 0"));
        assertTrue(has("At current cap"));
        assertFalse(has("Base level 0"));
        assertFalse(has("Mark next upgrade"));

        journal.put("Level", 0);
        publish(true, journal);
        assertTrue(has("Base level 0"));
        publish(false, journal);
        assertTrue(has(RECORDED));
        assertTrue(has("Level 0 / 0"));
        assertFalse(has(UPGRADES_MISSING_RECORDED));
        assertFalse(has("Mark next upgrade"));
    }

    private void publish(boolean live, JSONObject journal) throws Exception {
        update.invoke(ui, (live ? "1" : "0") + journal);
    }

    private boolean has(String label) { return find(root, label) != null; }

    private static TextView find(View view, String label) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView && label.contentEquals(((TextView) view).getText())) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int countDescriptionPrefix(View view, String label) {
        if (view.getVisibility() != View.VISIBLE) return 0;
        CharSequence description = view.getContentDescription();
        int matches = description != null && description.toString().startsWith(label) ? 1 : 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                matches += countDescriptionPrefix(group.getChildAt(i), label);
        }
        return matches;
    }
}
