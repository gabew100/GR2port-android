// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** Gear overview uses only synthetic live journal data; no game, accounts, saves, or JNI. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp")
public class CompanionGearProgressTest {
    private CompanionPresentation gear;
    private Method update;
    private Field gameState;

    @Before public void start() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        gear = new CompanionPresentation(context,
                context.getSystemService(DisplayManager.class).getDisplay(0),
                new CompanionViewState(2, null, CompanionViewState.GearSection.EQUIPPED, 0, 0));
        gear.onCreate(null);
        gameState = CompanionPresentation.class.getDeclaredField("gameState");
        gameState.setAccessible(true);
        gameState.setInt(gear, 0);
        update = CompanionPresentation.class.getDeclaredMethod("updateJournal", String.class);
        update.setAccessible(true);
    }

    @After public void stop() { gear.onStop(); }

    private TextView find(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText()))
            return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView match = find(group.getChildAt(i), text);
                if (match != null) return match;
            }
        }
        return null;
    }
    private TextView find(String text) { return find(gear.getWindow().getDecorView(), text); }
    private void send(String payload) throws Exception { update.invoke(gear, payload); }

    @Test public void rawCountersUpdateWithoutGearChangesAndDoNotSpoilOrInventTotals() throws Exception {
        send("1{\"ClearEpisodeNum\":0,\"ClearSideNum\":3}");
        assertNotNull(find("Episode clears: 0   ·   Side mission clears: 3"));
        send("1{\"ClearEpisodeNum\":2,\"ClearSideNum\":3}");
        assertNotNull(find("Episode clears: 2   ·   Side mission clears: 3"));
        // Same string representation as 2, but incorrect type; only the independent valid count remains.
        send("1{\"ClearEpisodeNum\":\"2\",\"ClearSideNum\":3}");
        assertNotNull(find("Side mission clears: 3"));
        for (String invalid : new String[]{"false", "null", "-1", "2.5", "100000001"}) {
            send("1{\"ClearEpisodeNum\":" + invalid + ",\"CurrentEpisodeNum\":4,\"availableMissions\":[\"ep08\"]}");
            assertNull(find("Current progress"));
        }
    }

    @Test public void heldItemsNeedValidatedInventoryAndDoNotReplaceTheBrowser() throws Exception {
        send("1{\"talismans\":[]}");
        assertNotNull(find("Talismans held: 0"));
        send("1{\"talismans\":\"[]\"}");
        assertNull(find("Current progress"));
        send("1{\"talismans\":[{\"slot\":1,\"shape\":1,\"skills\":[0,0,0],\"protected\":false}]}");
        assertNotNull(find("Talismans held: 1"));
        assertTrue(find("Browse inventory").performClick());
        assertNull(find("Current progress"));
        assertNotNull(find("Back to equipped"));
        assertTrue(find("Back to equipped").performClick());
        assertNotNull(find("Talismans held: 1"));
        send("1{\"talismans\":[{\"slot\":1}],\"ClearSideNum\":0}");
        assertNotNull(find("Side mission clears: 0"));
        assertNull(find("Talismans held: 0"));
    }

    @Test public void cachedDisconnectedOrRetiredDataCannotShowCurrentProgress() throws Exception {
        String data = "{\"ClearEpisodeNum\":7}";
        for (String stale : new String[]{"0" + data, "1{}", "1{", null}) {
            send("1" + data);
            assertNotNull(find("Episode clears: 7"));
            send(stale);
            assertNull(find("Current progress"));
        }
        gameState.setInt(gear, -1);
        send("1" + data);
        assertNull(find("Current progress"));
        gameState.setInt(gear, 0);
        send("1{\"ClearEpisodeNum\":8}");
        assertNotNull(find("Episode clears: 8"));
        Method generation = CompanionPresentation.class.getDeclaredMethod("observeJournalGeneration", long.class);
        generation.setAccessible(true);
        generation.invoke(gear, 1L);
        generation.invoke(gear, 2L);
        assertNull(find("Current progress"));
        send("1{\"ClearSideNum\":0}");
        assertNotNull(find("Side mission clears: 0"));
        assertNull(find("Episode clears: 8"));
    }
}
