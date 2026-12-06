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
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp")
public class CompanionTalismanComparisonUiTest {
    private CompanionPresentation view;
    private JSONObject data;

    @Before public void setUp() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(context,
                context.getSystemService(DisplayManager.class).getDisplay(0), 2);
        view.onCreate(null);
        Field text = CompanionPresentation.class.getDeclaredField("skillText");
        text.setAccessible(true);
        text.set(view, new JSONObject().put("skills", new JSONObject()
                .put("13", new JSONObject().put("name", "Localized ability"))));
        data = new JSONObject().put("talismans", new JSONArray()
                .put(item(3, 1, 13, 7, 7)).put(item(9, 2, 99, 13, 0)))
                .put("equipped", new JSONArray().put(3).put(0).put(0));
        journal(true);
        click("Browse inventory");
    }

    @After public void stop() { view.onStop(); }

    private static JSONObject item(int slot, int shape, int a, int b, int c) throws Exception {
        return new JSONObject().put("slot", slot).put("shape", shape)
                .put("color", 1).put("nameId", 22).put("protected", false)
                .put("skills", new JSONArray().put(a).put(b).put(c));
    }

    private void journal(boolean live) throws Exception {
        Method update = CompanionPresentation.class.getDeclaredMethod("updateJournal", String.class);
        update.setAccessible(true);
        update.invoke(view, (live ? "1" : "0") + data);
    }

    private View root() { return view.getWindow().getDecorView(); }

    private TextView find(View node, String s) {
        if (node instanceof TextView && s.contentEquals(((TextView) node).getText())) return (TextView) node;
        if (node instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); ++i) {
                TextView v = find(group.getChildAt(i), s);
                if (v != null) return v;
            }
        }
        return null;
    }

    private void click(String text) {
        TextView v = find(root(), text);
        assertTrue(text, v instanceof Button && v.isEnabled() && v.performClick());
    }

    private void slot(int slot) {
        Button row = root().findViewWithTag("inventory-slot-" + slot);
        assertNotNull(row);
        assertTrue(row.performClick());
    }

    private void compare() {
        slot(3);
        click("Compare with another talisman");
        slot(9);
        click("Compare to first talisman");
    }

    private void assertGroup(String header, String expected) {
        TextView heading = find(root(), header);
        assertNotNull(header, heading);
        ViewGroup panel = (ViewGroup) heading.getParent();
        TextView result = (TextView) panel.getChildAt(panel.indexOfChild(heading) + 1);
        assertEquals(expected, result.getText().toString());
    }

    @Test public void actualButtonsCompareTwoSlotsInOrderWithoutChangingInventory() throws Exception {
        String unchanged = data.toString();
        slot(3);
        click("Compare with another talisman");
        slot(3);
        assertNull(find(root(), "Compare to first talisman"));
        click("Back to inventory");
        slot(9);
        click("Compare to first talisman");
        assertNotNull(find(root(), "Different shapes: Circle / Crescent"));
        assertGroup("Shared skills", "Localized ability (Skill 13)");
        assertGroup("Lost (first only)", "Skill 7 \u00d72");
        assertGroup("Gained (second only)", "Skill 99");
        click("Choose another talisman");
        assertNotNull(find(root(), "Cancel comparison"));
        slot(9);
        click("Compare to first talisman");
        click("End comparison");
        assertNotNull(root().findViewWithTag("inventory-slot-3"));
        assertNull(find(root(), "Cancel comparison"));
        assertEquals(unchanged, data.toString());
    }

    @Test public void eitherReplacementOrMissingMemberInvalidatesBothSelections() throws Exception {
        compare();
        data.getJSONArray("talismans").getJSONObject(0).put("color", 3);
        journal(true);
        assertNull(find(root(), "Shared skills"));
        assertNull(find(root(), "Cancel comparison"));
        compare();
        data.getJSONArray("talismans").remove(1);
        journal(true);
        assertNull(find(root(), "Shared skills"));
        assertNotNull(find(root(), "Comparison cleared. Choose two talismans from the live inventory."));
    }

    @Test public void lastRecordedDataKeepsBrowseButCannotReviveSelectionOrQueuedClick() throws Exception {
        slot(3);
        click("Compare with another talisman");
        slot(9);
        TextView oldConfirm = find(root(), "Compare to first talisman");
        assertNotNull(oldConfirm);
        journal(false);
        assertNotNull(find(root(), "Showing last recorded progress"));
        assertNull(find(root(), "Cancel comparison"));
        slot(9);
        assertNull(find(root(), "Compare with another talisman"));
        journal(true);
        oldConfirm.performClick();
        assertNull(find(root(), "Shared skills"));
        assertNull(find(root(), "Cancel comparison"));
        assertNotNull(find(root(), "Compare with another talisman"));
    }

    @Test public void obsoleteStartButtonCannotSelectAnIdenticalItemAfterFreshnessReturns() throws Exception {
        slot(3);
        TextView oldStart = find(root(), "Compare with another talisman");
        assertNotNull(oldStart);
        journal(false);
        journal(true);
        oldStart.performClick();
        assertNull(find(root(), "Cancel comparison"));
        assertNotNull(find(root(), "Compare with another talisman"));
    }

    @Test public void unknownShapeDoesNotInventAResultForIt() throws Exception {
        data.getJSONArray("talismans").getJSONObject(1).put("shape", 15);
        journal(true);
        compare();
        assertNotNull(find(root(), "Shape match unverified"));
        assertGroup("Gained (second only)", "Skill 99");
    }
}
