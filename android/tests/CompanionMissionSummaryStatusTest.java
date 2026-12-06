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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp-mdpi")
public class CompanionMissionSummaryStatusTest {
    private static final String COLD = "Waiting for save data";
    private static final String RECORDED = "Showing last recorded progress";
    private static final String UNKNOWN_ACTIVE = "Active mission unavailable";
    private static final String UNKNOWN_READY = "Ready missions unavailable";
    private static final String EMPTY_READY = "No missions ready to start";
    private static final String EMPTY_ALL = "No missions in progress or ready to start";

    private CompanionPresentation ui;
    private View root;
    private Method update;

    @Before public void start() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ui = new CompanionPresentation(context, context.getSystemService(DisplayManager.class).getDisplay(0), 1);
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

    @Test public void coldPartialEmptyAndActiveReadsAreDifferentInOneVisit() throws Exception {
        assertTrue(has(COLD));
        publish("0{}");
        assertTrue(has(COLD));
        assertFalse(has(EMPTY_ALL));

        publish("1{\"availableMissions\":[]}");
        assertFalse(has(COLD));
        assertTrue(has(UNKNOWN_ACTIVE));
        assertTrue(has(EMPTY_READY));
        assertFalse(has(UNKNOWN_READY));
        assertFalse(has(EMPTY_ALL));

        // No other field changed; missing-key optString and present empty string used to agree.
        publish("1{\"availableMissions\":[],\"CurrentMissionName\":\"\"}");
        assertTrue(has(EMPTY_ALL));
        assertFalse(has(UNKNOWN_ACTIVE));
        assertFalse(has(EMPTY_READY));

        publish("1{\"availableMissions\":[],\"CurrentMissionName\":\"eps04_a\",\"missionObjective\":\"Find the marker\"}");
        assertTrue(has("Find the marker"));
        assertTrue(has("Show objective on map"));
        assertFalse(has(EMPTY_ALL));

        publish("1{\"availableMissions\":[]}");
        publish("0{}"); // A failed/empty read leaves a labelled last record, not a live claim.
        assertTrue(has(RECORDED));
        assertTrue(has(UNKNOWN_ACTIVE));
        assertTrue(has(EMPTY_READY));
        assertFalse(has(EMPTY_ALL));
    }

    @Test public void malformedActiveValuesNeverBecomeAnExplicitEmptyValue() throws Exception {
        for (String value : new String[]{"null", "false", "0", "\"unrecognized\"", "\" \""}) {
            publish("1{\"availableMissions\":[],\"CurrentMissionName\":" + value + "}");
            assertTrue("unknown active value " + value, has(UNKNOWN_ACTIVE));
            assertFalse("falsely empty with " + value, has(EMPTY_ALL));
        }
        publish("1{\"availableMissions\":[\"sm01\"]}");
        assertTrue(has(UNKNOWN_ACTIVE));
        assertTrue(has("Ready to start"));
        assertTrue(has("Side mission 01"));
        assertFalse(has(EMPTY_ALL));
    }

    @Test public void omittedWrongTypeAndMalformedReadyListsAreNotVerifiedEmpty() throws Exception {
        publish("1{\"CurrentMissionName\":\"\"}");
        assertTrue(has(UNKNOWN_READY));
        assertFalse(has(EMPTY_ALL));

        publish("1{\"CurrentMissionName\":\"\",\"availableMissions\":\"[]\"}");
        assertTrue(has(UNKNOWN_READY));
        assertFalse(has(EMPTY_ALL));

        publish("1{\"CurrentMissionName\":\"\",\"availableMissions\":[]}");
        assertTrue(has(EMPTY_ALL));
        assertFalse(has(UNKNOWN_READY));

        publish("1{\"CurrentMissionName\":\"\",\"availableMissions\":\"[]\"}");
        assertTrue(has(UNKNOWN_READY));
        assertFalse(has(EMPTY_ALL));

        publish("1{\"CurrentMissionName\":\"\",\"availableMissions\":[null,\"n/a\"]}");
        assertTrue(has(UNKNOWN_READY));
        assertFalse(has(EMPTY_READY));
        assertFalse(has(EMPTY_ALL));

        publish("1{\"CurrentMissionName\":\"\",\"availableMissions\":[\"sm01\",\"n/a\"]}");
        assertTrue(has("Reported mission"));
        assertTrue(has("Side mission 01"));
        assertFalse(has("Ready to start"));
    }

    private void publish(String payload) throws Exception { update.invoke(ui, payload); }

    private boolean has(String label) { return has(root, label); }

    private static boolean has(View view, String label) {
        if (view.getVisibility() != View.VISIBLE) return false;
        if (view instanceof TextView text && label.contentEquals(text.getText())) return true;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); ++i) {
                if (has(group.getChildAt(i), label)) return true;
            }
        }
        return false;
    }
}
