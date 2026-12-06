// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Parcel;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp")
public class CompanionViewStateTest {
    private static final String PREFIX = "org.gr2port.android.companion.ui.v1.";

    private static CompanionPresentation create(CompanionViewState state) {
        Context app = RuntimeEnvironment.getApplication();
        CompanionPresentation ui = new CompanionPresentation(app,
                app.getSystemService(DisplayManager.class).getDisplay(0), state);
        ui.onCreate(null);
        return ui;
    }

    private static Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Bundle roundTrip(Bundle saved) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(saved);
            parcel.setDataPosition(0);
            return parcel.readBundle(CompanionViewStateTest.class.getClassLoader());
        } finally { parcel.recycle(); }
    }

    @Test public void recreationKeepsOnlyVisibleNavigationPreferences() throws Exception {
        for (CompanionViewState.GearSection section : CompanionViewState.GearSection.values()) {
            Bundle saved = new Bundle();
            CompanionPresentation first = create(new CompanionViewState(2, null, null, 0, 0));
            try {
                field("missionFilter").set(first, CompanionUiState.MissionFilter.CHALLENGE);
                field("powerUp").setBoolean(first, section == CompanionViewState.GearSection.UPGRADES);
                // Upgrades can temporarily hide an open inventory; save just the visible section.
                field("inventoryOpen").setBoolean(first, section != CompanionViewState.GearSection.EQUIPPED);
                field("selectedTalisman").setInt(first, 2);
                field("selectedUpgrade").setInt(first, 5);
                field("inventorySelected").setLong(first, 105);
                field("nativeMapRequest").setLong(first, 42);
                field("reviewedPhoto").set(first, "old-session.png");
                first.viewState().writeTo(saved);
                assertEquals(5, saved.size());
            } finally { first.onStop(); }

            CompanionPresentation next = create(CompanionViewState.readFrom(roundTrip(saved)));
            try {
                CompanionViewState restored = next.viewState();
                assertEquals(2, next.selectedTab());
                assertEquals(section, restored.gear);
                assertEquals(CompanionUiState.MissionFilter.CHALLENGE, restored.filter);
                assertEquals(2, restored.socket);
                assertEquals(5, restored.upgrade);
                assertEquals(0, field("inventorySelected").getLong(next));
                assertEquals(0, field("nativeMapRequest").getLong(next));
                assertNull(field("reviewedPhoto").get(next));
                assertTrue(((List<?>) field("photoReceipts").get(next)).isEmpty());
            } finally { next.onStop(); }
        }
    }

    @Test public void restoredMissionFilterSurvivesIncompleteAndEmptyJournals() throws Exception {
        CompanionPresentation ui = create(new CompanionViewState(1, CompanionUiState.MissionFilter.SIDE,
                CompanionViewState.GearSection.EQUIPPED, 0, 0));
        try {
            Method update = CompanionPresentation.class.getDeclaredMethod("updateJournal", String.class);
            update.setAccessible(true);
            update.invoke(ui, "0{\"CurrentMissionName\":\"ep04\"}");
            update.invoke(ui, "1{\"availableMissions\":[]}");
            update.invoke(ui, "1{\"availableMissions\":[\"ep05\",\"sm01\"]}");
            assertEquals(CompanionUiState.MissionFilter.SIDE, ui.viewState().filter);
            ArrayList<View> matches = new ArrayList<>();
            View body = (View) field("body").get(ui);
            body.findViewsWithText(matches, "Filter ready missions: Side", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1, matches.size());
            assertTrue(matches.get(0).isSelected());
            matches.clear();
            body.findViewsWithText(matches, "Filter ready missions: All", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1, matches.size());
            assertTrue(matches.get(0).performClick());
            assertEquals(CompanionUiState.MissionFilter.ALL, ui.viewState().filter);
        } finally { ui.onStop(); }
    }

    @Test public void malformedFieldsDefaultWithoutDiscardingGoodFields() {
        Bundle b = new Bundle();
        b.putInt(PREFIX + "tab", 77);
        b.putString(PREFIX + "filter", "SIDE");
        b.putString(PREFIX + "gear", "not-a-section");
        b.putInt(PREFIX + "socket", -1);
        b.putString(PREFIX + "upgrade", "5");
        b.putString("other.app.filter", "STORY");
        CompanionViewState s = CompanionViewState.readFrom(roundTrip(b));
        assertEquals(0, s.tab);
        assertEquals(CompanionUiState.MissionFilter.SIDE, s.filter);
        assertEquals(CompanionViewState.GearSection.EQUIPPED, s.gear);
        assertEquals(0, s.socket);
        assertEquals(0, s.upgrade);

        b.putInt(PREFIX + "socket", 3);
        b.putInt(PREFIX + "upgrade", 6);
        b.putInt(PREFIX + "filter", 1);
        s = CompanionViewState.readFrom(roundTrip(b));
        assertEquals(CompanionUiState.MissionFilter.ALL, s.filter);
        assertEquals(0, s.socket);
        assertEquals(0, s.upgrade);
        assertEquals(0, CompanionViewState.readFrom(null).tab);
    }
}
