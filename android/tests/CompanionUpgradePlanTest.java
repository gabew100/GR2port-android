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
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic native-style snapshots only. Planning actions must work without guest JNI. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp")
public class CompanionUpgradePlanTest {
    private CompanionPresentation view;

    private CompanionPresentation presentation(CompanionViewState state) {
        Context context = RuntimeEnvironment.getApplication();
        CompanionPresentation result = new CompanionPresentation(context,
                context.getSystemService(DisplayManager.class).getDisplay(0), state);
        result.onCreate(null);
        return result;
    }

    @Before public void start() throws Exception {
        view = presentation(new CompanionViewState(2, null, CompanionViewState.GearSection.UPGRADES, 0, 0));
        gameState(0);
    }
    @After public void stop() { view.onStop(); }

    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private void gameState(int value) throws Exception { field("gameState").setInt(view, value); }

    private JSONObject row(Object level, Object cap) throws Exception {
        return new JSONObject().put("level", level).put("cap", cap);
    }
    private JSONObject data(JSONObject combat, JSONObject dodge) throws Exception {
        return new JSONObject().put("gems", 820).put("upgrades", new JSONObject()
                .put("Combat", combat).put("Dodge", dodge));
    }
    private void publish(String payload) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod("updateJournal", String.class);
        m.setAccessible(true);
        m.invoke(view, payload);
    }
    private TextView find(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); ++i) {
                TextView match = find(group.getChildAt(i), text);
                if (match != null) return match;
            }
        }
        return null;
    }
    private TextView find(String text) { return find(view.getWindow().getDecorView(), text); }
    private Button control(String text) {
        TextView found = find(text);
        assertTrue(text, found instanceof Button && found.isEnabled());
        return (Button) found;
    }
    private void click(String text) { assertTrue(control(text).performClick()); }

    @Test public void planAndCancelAreLocalAndPerCategory() throws Exception {
        JSONObject snapshot = data(row(1, 5), row(3, 6));
        publish("1" + snapshot);
        String before = field("journal").get(view).toString();
        assertNotNull(find("Cost not available"));
        click("Mark next upgrade");
        assertNotNull(find("Fighting Skill: Level 2"));
        click("Evasion\nLv. 3");
        click("Mark next upgrade");
        assertNotNull(find("Evasion: Level 4"));
        click("Remove from plan");
        assertNull(find("Evasion: Level 4"));
        assertNotNull(find("Fighting Skill: Level 2"));
        click("Clear plan");
        assertNull(find("Planned upgrades"));
        assertEquals(before, field("journal").get(view).toString());
    }

    @Test public void cappedAndUnverifiedValuesCannotBeMarked() throws Exception {
        publish("1" + data(row(4, 4), null));
        assertNotNull(find("At current cap"));
        assertNull(find("Mark next upgrade"));
        for (JSONObject invalid : new JSONObject[] {row(3, null), row(null, 3), row("1", 4),
                row(-1, 4), row(1.5, 4), row(4, 3), row(3, 100000001), null}) {
            publish("1" + data(invalid, null));
            assertNull(find("At current cap"));
            assertNull(find("Mark next upgrade"));
        }
        publish("0" + data(row(1, 3), null));
        assertNull(find("Mark next upgrade"));
        assertNotNull(find("Connect to live gameplay to plan"));
        gameState(-1);
        publish("1" + data(row(2, 3), null));
        assertNull(find("Mark next upgrade"));
    }

    @Test public void eachCategoryRevalidatesWhenOffScreenAndStaleButtonsCannotMark() throws Exception {
        JSONObject first = data(row(1, 5), row(3, 6));
        publish("1" + first);
        Button stale = control("Mark next upgrade");
        click("Mark next upgrade");
        click("Evasion\nLv. 3");
        click("Mark next upgrade");
        click("Talismans");
        publish("1" + data(row(1, 6), row(3, 6))); // Only Fighting Skill's cap changed.
        click("Power Up");
        assertNull(find("Fighting Skill: Level 2"));
        assertNotNull(find("Evasion: Level 4"));
        publish("1" + data(row(1, 5), row(4, 6))); // Dodge's baseline level changed.
        assertNull(find("Planned upgrades"));
        stale.performClick();
        assertNull(find("Planned upgrades"));
    }

    @Test public void staleJournalOrNewPresentationDropsPlanEvenWithIdenticalValues() throws Exception {
        String snapshot = data(row(0, 3), null).toString();
        for (String bad : new String[]{"0" + snapshot, "1{}", "1{", "?", null}) {
            publish("1" + snapshot);
            click("Mark next upgrade");
            publish(bad);
            assertNull(find("Planned upgrades"));
            assertNull(find("Mark next upgrade"));
        }
        publish("1" + snapshot);
        click("Mark next upgrade");
        CompanionViewState restored = view.viewState();
        view.onStop();
        view = presentation(restored);
        gameState(0);
        publish("1" + snapshot);
        assertNull(find("Planned upgrades"));
        assertNotNull(find("Mark next upgrade"));
    }
}
