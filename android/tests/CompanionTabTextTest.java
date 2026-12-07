// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, qualifiers = "en-rUS-w320dp-h360dp-mdpi")
public class CompanionTabTextTest {
    private static final String[] EN = {"Map", "Missions", "Gear", "Camera"};
    private static final String[] ES = {"Mapa", "Misiones", "Equipo", "Cámara"};
    private static final String[] DE = {"Karte", "Missionen", "Ausrüstung", "Kamera"};

    @Test public void selectedGameLanguageBeatsEnglishSystemAndMatchesPageHeadings() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        select(app, "es-419");
        assertEquals(20, LauncherLanguage.gameLanguage(app));
        CompanionPresentation p = new CompanionPresentation(app, display(app), 0);
        try {
            p.onCreate(null);
            assertNavigation(p, ES);
            assertEquals("es-419", preferences(app).getString("selection", null));
        } finally { p.onStop(); }
    }

    @Test @Config(qualifiers = "de-w320dp-h360dp-mdpi")
    public void followsAndroidOnlyWhenSelected() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        select(app, "");
        assertEquals(4, LauncherLanguage.gameLanguage(app));
        CompanionPresentation first = new CompanionPresentation(app, display(app), 0);
        try {
            first.onCreate(null);
            assertNavigation(first, DE);
        } finally { first.onStop(); }

        select(app, "en-GB");
        assertEquals(18, LauncherLanguage.gameLanguage(app));
        CompanionPresentation next = new CompanionPresentation(app, display(app), 0);
        try {
            next.onCreate(null);
            assertNavigation(next, EN);
        } finally { next.onStop(); }
    }

    @Test public void reopeningTheDisplayHonorsTheRunningGameAndRestoresTheSelectedTab() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        select(app, "es-ES");
        int runningGameLanguage = LauncherLanguage.gameLanguage(app);
        select(app, "fr-FR");
        assertEquals(2, LauncherLanguage.gameLanguage(app));
        CompanionViewState state = new CompanionViewState(2, CompanionUiState.MissionFilter.CHALLENGE,
                CompanionViewState.GearSection.INVENTORY, 1, 2);
        CompanionPresentation p = new CompanionPresentation(app, display(app), state, runningGameLanguage);
        try {
            p.onCreate(null);
            assertEquals(2, p.selectedTab());
            assertEquals(CompanionUiState.MissionFilter.CHALLENGE, p.viewState().filter);
            assertEquals(CompanionViewState.GearSection.INVENTORY, p.viewState().gear);
            assertNavigation(p, ES);
        } finally { p.onStop(); }
    }

    @Test public void regionalCataloguesStayTogetherAndUnsupportedLanguagesRemainEnglish() throws Exception {
        assertSame(CompanionTabText.forConsoleLanguage(2), CompanionTabText.forConsoleLanguage(22));
        assertSame(CompanionTabText.forConsoleLanguage(3), CompanionTabText.forConsoleLanguage(20));
        assertEquals("Equipamento", CompanionTabText.forConsoleLanguage(17).label(2));
        assertEquals("Equipaggiamento", CompanionTabText.forConsoleLanguage(5).label(2));
        assertEquals("カメラ", CompanionTabText.forConsoleLanguage(0).label(3));
        assertSame(CompanionTabText.ENGLISH, CompanionTabText.forConsoleLanguage(-1));
        Context app = RuntimeEnvironment.getApplication();
        select(app, "zh-Hans");
        assertEquals(11, LauncherLanguage.gameLanguage(app));
        CompanionPresentation p = new CompanionPresentation(app, display(app), 0);
        try {
            p.onCreate(null);
            assertNavigation(p, EN);
        } finally { p.onStop(); }
    }

    @Test public void cameraPrimaryActionsFollowTheRunningGameLanguage() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        select(app, "fr-FR");
        CompanionPresentation p = new CompanionPresentation(app, display(app), 0);
        try {
            p.onCreate(null);
            assertTrue(((Button[]) read(p, "tabs"))[3].performClick());
            assertEquals("Sortir l\u2019appareil photo", ((Button) read(p, "cameraButton")).getText().toString());
            assertEquals("Album du jeu", ((Button) read(p, "rollButton")).getText().toString());
            assertEquals("Voir la derni\u00e8re capture", ((Button) read(p, "reviewLatest")).getText().toString());
            assertTrue(((TextView) read(p, "screenshotStatus")).getText().toString().contains("l\u2019album du jeu"));
            assertEquals("Masquer le viseur", ((Button) read(p, "hideButton")).getText().toString());
            assertEquals("Enregistrer la capture", ((Button) read(p, "captureButton")).getText().toString());
            assertEquals("Revenir \u00e0 la vue en direct", ((Button) read(p, "backToLive")).getText().toString());
        } finally { p.onStop(); }
    }

    @Test public void cameraCadenceLabelsAndActionsAreLocalizedInBothStates() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        select(app, "fr-FR");
        CompanionPresentation p = new CompanionPresentation(app, display(app), 0);
        try {
            p.onCreate(null);
            p.onStart();
            p.setActivityForeground(true);
            assertTrue(((Button[]) read(p, "tabs"))[3].performClick());
            write(p, "gameState", 4);
            write(p, "cameraPictureEpoch", 1L);
            java.lang.reflect.Method update = CompanionPresentation.class.getDeclaredMethod("updateCameraControls");
            update.setAccessible(true);
            update.invoke(p);
            Button rate = (Button) read(p, "framingButton");
            assertTrue(rate.isEnabled());
            assertEquals("Aper\u00e7u : 1 i/s", rate.getText().toString());
            assertTrue(rate.getContentDescription().toString().contains("1 image par seconde"));
            assertTrue(rate.performClick());
            assertEquals("Aper\u00e7u : jusqu\u2019\u00e0 4 i/s", rate.getText().toString());
            assertTrue(rate.getContentDescription().toString().contains("jusqu\u2019\u00e0 4 images par seconde"));
            assertTrue(rate.performClick());
            assertEquals("Aper\u00e7u : 1 i/s", rate.getText().toString());
        } finally { p.onStop(); }
    }

    private static void write(CompanionPresentation presentation, String name, Object value) throws Exception {
        Field field = CompanionPresentation.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(presentation, value);
    }

    @Test public void cameraFeedAnnouncementsUseTheGameLanguageAcrossPause() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        select(app, "fr-FR");
        CompanionPresentation p = new CompanionPresentation(app, display(app), 0);
        try {
            p.onCreate(null);
            assertTrue(((Button[]) read(p, "tabs"))[3].performClick());
            View preview = (View) read(p, "cameraPreview");
            TextView status = (TextView) read(p, "cameraPreviewStatus");
            assertEquals("Vue du jeu", preview.getContentDescription());
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, status.getAccessibilityLiveRegion());
            p.setActivityForeground(false);
            assertEquals("Vue du jeu en pause", status.getText().toString());
        } finally { p.onStop(); }
    }

    @Test public void longLabelsRetainTapTargetsAndFullAccessibleNamesWithLargeText() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        select(app, "it");
        CompanionPresentation p = new CompanionPresentation(app, display(app), 0);
        Resources resources = p.getContext().getResources();
        Configuration prior = new Configuration(resources.getConfiguration());
        Configuration enlarged = new Configuration(prior);
        enlarged.fontScale = 2f;
        try {
            resources.updateConfiguration(enlarged, null);
            p.onCreate(null);
            ViewGroup root = (ViewGroup) read(p, "root");
            root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 320, 360);
            for (Button tab : (Button[]) read(p, "tabs")) {
                assertTrue(tab.getWidth() >= 48);
                assertTrue(tab.getHeight() >= 48);
                assertEquals(tab.getContentDescription().toString(), tab.getText().toString());
            }
            assertNavigation(p, new String[] {"Mappa", "Missioni", "Equipaggiamento", "Fotocamera"});
        } finally {
            p.onStop();
            resources.updateConfiguration(prior, null);
        }
    }

    private static Display display(Context app) {
        return app.getSystemService(DisplayManager.class).getDisplay(0);
    }

    private static SharedPreferences preferences(Context app) {
        return app.getSharedPreferences("language", Context.MODE_PRIVATE);
    }

    private static void select(Context app, String tag) {
        preferences(app).edit().putString("selection", tag).commit();
    }

    private static void assertNavigation(CompanionPresentation p, String[] labels) throws Exception {
        Button[] tabs = (Button[]) read(p, "tabs");
        assertEquals(labels.length, tabs.length);
        for (int i = 0; i < labels.length; i++) {
            assertEquals(labels[i], tabs[i].getContentDescription().toString());
            assertTrue(tabs[i].getText().toString().endsWith(labels[i]));
            assertTrue(tabs[i].performClick());
            assertEquals(i, p.selectedTab());
            TextView heading = i == 0 ? (TextView) read(p, "areaStatus")
                    : (TextView) ((ViewGroup) read(p, "body")).getChildAt(0);
            assertEquals(labels[i], heading.getText().toString());
        }
    }

    private static Object read(CompanionPresentation p, String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(p);
    }
}
