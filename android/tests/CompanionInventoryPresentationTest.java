// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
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
public class CompanionInventoryPresentationTest {
    private CompanionPresentation view;

    @Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(context,
                context.getSystemService(DisplayManager.class).getDisplay(0), 2);
        view.onCreate(null);
    }

    @After public void stop() { view.onStop(); }

    private void call(String name, Class<?> type, Object arg) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, type);
        m.setAccessible(true);
        m.invoke(view, arg);
    }

    private void journal(boolean live, JSONObject sample) throws Exception {
        call("updateJournal", String.class, (live ? "1" : "0") + sample);
    }

    private JSONObject sample(int count) throws Exception {
        JSONArray rows = new JSONArray();
        for (int n = 1; n <= count; ++n) {
            int shape = n % 2 == 1 ? 1 : 2;
            rows.put(new JSONObject().put("slot", n).put("shape", shape)
                    .put("color", n % 5).put("nameId", 22)
                    .put("skills", new JSONArray().put(n % 5 + 1).put(0).put(0))
                    .put("protected", n == 17));
        }
        return new JSONObject().put("talismans", rows)
                .put("equipped", new JSONArray().put(0).put(17).put(-1));
    }

    private View root() { return view.getWindow().getDecorView(); }

    private TextView find(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView match = find(group.getChildAt(i), text);
                if (match != null) return match;
            }
        }
        return null;
    }

    private void click(String text) {
        TextView button = find(root(), text);
        assertNotNull(text, button);
        assertTrue(button instanceof Button && button.isEnabled());
        button.performClick();
    }

    private Button slot(int id) { return root().findViewWithTag("inventory-slot-" + id); }

    @Test public void pagesSlotsAndRevalidatesSelectedItemOnNewSample() throws Exception {
        JSONObject data = sample(999);
        journal(true, data);
        click("Browse inventory");
        assertNotNull(slot(1));
        assertNotNull(slot(16));
        assertNull(slot(17));
        click("Next");
        assertNull(slot(16));
        assertNotNull(slot(17));
        assertTrue(slot(17).getContentDescription().toString().contains("Equipped"));
        assertTrue(slot(17).getContentDescription().toString().contains("Protected"));
        assertTrue(slot(18).getContentDescription().toString().contains("Equipment status unknown"));
        call("showPage", int.class, 1);
        call("showPage", int.class, 2);
        assertNotNull(slot(17));
        slot(17).performClick();
        assertNotNull(find(root(), "Item name unavailable"));
        assertNotNull(find(root(), "Skill 3"));
        data.getJSONArray("talismans").getJSONObject(16)
                .put("skills", new JSONArray().put(99).put(0).put(0));
        journal(true, data);
        assertNotNull(find(root(), "The selected talisman changed or is no longer recorded."));
        assertNotNull(slot(17));
        click("Back to equipped");
        assertNotNull(find(root(), "Equipped"));
        click("Power Up");
        assertNotNull(find(root(), "Upgrade data unavailable in this update"));
    }

    @Test public void independentFiltersMatchActualShapeAndSkillEvenWithoutEquipped() throws Exception {
        JSONObject data = sample(35);
        data.remove("equipped");
        journal(true, data);
        click("Browse inventory");
        click("Shape: All");
        root().findViewWithTag("inventory-option-2").performClick();
        click("Skill: All");
        root().findViewWithTag("inventory-option-2").performClick();
        assertNotNull(slot(6));
        assertNotNull(slot(16));
        assertNull(slot(1));
        assertNull(slot(2));
        assertTrue(slot(6).getContentDescription().toString().contains("Equipment status unknown"));
        journal(false, data);
        assertNotNull(find(root(), "Showing last recorded progress"));
        assertNotNull(slot(6));
        data.getJSONArray("talismans").getJSONObject(5).put("shape", 1);
        journal(true, data);
        assertNull(slot(6));
        assertNotNull(slot(16));
    }

    @Test public void distinguishesMissingInvalidAndAuthoritativeEmpty() throws Exception {
        journal(true, new JSONObject().put("Level", 3));
        click("Browse inventory");
        assertNotNull(find(root(), "Waiting for inventory data"));
        journal(true, new JSONObject().put("talismans", "bad"));
        assertNotNull(find(root(), "Inventory sample incomplete or invalid"));
        journal(true, sample(0));
        assertNotNull(find(root(), "No talismans recorded in inventory"));
        click("Back to equipped");
        assertNotNull(find(root(), "Equipped"));
    }
}
