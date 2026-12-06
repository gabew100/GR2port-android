// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.View;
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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp")
public class CompanionObjectiveHistoryTest {
    private CompanionPresentation view;
    @Before public void start() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(c, c.getSystemService(DisplayManager.class).getDisplay(0), 1);
        view.onCreate(null);
        field("gameState").setInt(view, 0);
    }
    @After public void stop() { view.onStop(); }
    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private void invoke(String name, Class<?> type, Object value) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, type);
        m.setAccessible(true);
        m.invoke(view, value);
    }
    private void publish(String payload) throws Exception { invoke("updateJournal", String.class, payload); }
    private String snapshot(String mission, Object objective) throws Exception {
        return new JSONObject().put("CurrentMissionName", mission).put("missionObjective", objective)
                .put("ReadyMissionName", "sm08").put("subtitle", "Not an objective").toString();
    }
    private void live(String mission, Object objective) throws Exception { publish("1" + snapshot(mission, objective)); }
    private TextView text(String name) throws Exception { return (TextView)field(name).get(view); }
    private String current() throws Exception { return text("missionObjectiveText").getText().toString(); }
    private String earlier() throws Exception { return text("earlierObjectives").getText().toString(); }
    private void toggle() throws Exception { assertTrue(text("objectiveHistoryToggle").performClick()); }

    @Test public void optInStartsNowAndTurningOffForgetsEverything() throws Exception {
        live("ep02", "A"); live("ep02", "B");
        assertEquals("B", current());
        assertEquals(View.GONE, text("earlierObjectives").getVisibility());
        toggle();
        assertEquals("Current: B", current());
        assertEquals("", earlier());
        live("ep02", "C");
        assertEquals("Earlier objectives\n\u2022 B", earlier());
        toggle();
        assertEquals("C", current());
        assertEquals(View.GONE, text("earlierObjectives").getVisibility());
        live("ep02", "D"); toggle();
        assertEquals("Current: D", current());
        assertEquals("", earlier());
    }

    @Test public void normalizedRepeatsRapidChangesAndRevisitedStepsStayBounded() throws Exception {
        live("ep02_a", "  Find\nthe plaza  "); toggle();
        live("ep02_00010m", "Find\u00a0\tthe plaza");
        assertEquals("Current: Find the plaza", current());
        assertEquals("", earlier());
        for (String step : new String[]{"B","C","D","E","F","E","E"}) live("ep02", step);
        assertEquals("Current: E", current());
        assertEquals("Earlier objectives\n\u2022 F\n\u2022 D\n\u2022 C\n\u2022 B", earlier());
        // Within the same exact native stage, sampling should not recreate focused controls.
        Button focused = (Button)text("objectiveHistoryToggle");
        focused.requestFocus();
        live("ep02", "G");
        assertSame(focused, text("objectiveHistoryToggle"));
    }

    @Test public void missingCutsceneTextOrMalformedTextCannotBecomeCurrent() throws Exception {
        live("ep02", "Save the workers"); toggle();
        for (Object absent : new Object[]{null, JSONObject.NULL, "  \n", 42, new JSONObject()}) {
            live("ep02", absent);
            assertEquals("No current objective reported", current());
            assertEquals("Earlier objectives\n\u2022 Save the workers", earlier());
        }
        live("ep02", "Save the workers");
        assertEquals("Current: Save the workers", current());
        assertEquals("", earlier());
        live("ep02", "42");
        live("ep02", 42);
        assertEquals("No current objective reported", current());
    }

    @Test public void tabSwitchMissionChangeMissingMissionAndNewTitleHaveSeparateHistory() throws Exception {
        invoke("observeJournalGeneration", long.class, 1L);
        live("ep02", "First"); toggle();
        invoke("showPage", int.class, 0);
        live("ep02", "Second");
        invoke("showPage", int.class, 1);
        assertEquals("Earlier objectives\n\u2022 First", earlier());
        live("sm02", "New mission");
        assertEquals("", earlier());
        assertEquals("Current: New mission", current());
        live("unknown-sm02", "Stale HUD text");
        assertNull(text("objectiveHistoryToggle"));
        live("sm02", "Different run");
        assertEquals("", earlier());
        live("sm02", "Last");
        invoke("observeJournalGeneration", long.class, 2L);
        assertNull(text("objectiveHistoryToggle"));
        live("sm02", "Fresh");
        assertEquals("Current: Fresh", current());
        assertEquals("", earlier());
    }

    @Test public void recordedOrUnavailableDataCannotSeedTheNextLiveHistory() throws Exception {
        live("ep02", "A"); toggle();
        for (String invalid : new String[]{"0" + snapshot("ep02", "Recorded"), "1{}", "1{", null}) {
            live("ep02", "Old"); live("ep02", "Older");
            publish(invalid);
            assertNull(text("objectiveHistoryToggle"));
            live("ep02", "New");
            assertEquals("", earlier());
            assertEquals("Current: New", current());
        }
    }
}
