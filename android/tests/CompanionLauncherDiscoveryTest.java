// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionLauncherDiscoveryTest.Settings.class)
public final class CompanionLauncherDiscoveryTest {
    @Implements(value = LauncherGraphics.class, isInAndroidSdk = false)
    public static class Settings {
        static boolean available, enabled;
        static int writes;

        @Implementation
        protected static String loadSettings(String path, String edits, boolean save) throws JSONException {
            assertTrue(path.endsWith("/GR2port/config.json"));
            JSONArray changes = new JSONArray(edits);
            boolean preview = enabled;
            for (int i = 0; i < changes.length(); ++i) {
                JSONArray edit = changes.getJSONArray(i);
                // Deliberately not the current native row ID or choice order.
                assertEquals(73, edit.getInt(0));
                preview = edit.getInt(1) == 1;
            }
            if (save) {
                assertTrue(available);
                ++writes;
                enabled = preview;
            }
            JSONArray rows = new JSONArray().put(new JSONObject().put("id", 15).put("label", "Other")
                    .put("selected", 0).put("value", "Low").put("choices", new JSONArray().put("Low")));
            if (available) {
                rows.put(new JSONObject().put("id", 73).put("label", "Second Screen Companion")
                        .put("selected", preview ? 1 : 0).put("value", preview ? "On" : "Off")
                        .put("choices", new JSONArray().put("Off").put("On")));
            }
            return rows.toString();
        }
    }

    @Before public void resetFixture() {
        Settings.available = true;
        Settings.enabled = true;
        Settings.writes = 0;
    }

    @Test public void setupShortcutShowsOnlyCompanionAndSavesToSameSettingAsGraphics() {
        try (var controller = Robolectric.buildActivity(SetupActivity.class).setup()) {
            SetupActivity activity = controller.get();
            AlertDialog panel = open(activity, "Companion");
            assertNull(label(panel.getWindow().getDecorView(), "Other\nLow"));
            assertTrue(label(panel.getWindow().getDecorView(), "Show the map and mission tracker", true)
                    instanceof TextView);
            chooseOff(panel);
            assertTrue(Settings.enabled);
            panel.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            idle();
            assertFalse(Settings.enabled);
            assertEquals(1, Settings.writes);
            // This manifest-free host fixture has no APK native library directory.
            activity.getApplicationInfo().nativeLibraryDir = activity.getCacheDir().getAbsolutePath();
            AlertDialog graphics = open(activity, "Graphics Settings");
            assertTrue(label(graphics.getWindow().getDecorView(), "Other\nLow") instanceof Button);
            assertTrue(label(graphics.getWindow().getDecorView(), "Second Screen Companion\nOff") instanceof Button);
        }
    }

    @Test public void installedShortcutCanCancelWithoutChangingSavedState() throws Exception {
        var game = GameImport.gameDirectory(RuntimeEnvironment.getApplication()).toPath();
        Files.createDirectories(game);
        var fixture = Files.createTempFile(game, "fixture", ".zar");
        try (var controller = Robolectric.buildActivity(SetupActivity.class).setup()) {
            SetupActivity activity = controller.get();
            assertNotNull(label(activity.findViewById(android.R.id.content), "Play"));
            AlertDialog panel = open(activity, "Companion");
            chooseOff(panel);
            panel.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
            idle();
            assertTrue(Settings.enabled);
            assertEquals(0, Settings.writes);
            assertNotNull(label(open(activity, "Companion").getWindow().getDecorView(), "Second Screen Companion\nOn"));
        } finally {
            Files.deleteIfExists(fixture);
        }
    }

    @Test public void missingNativeRowFailsClosed() {
        Settings.available = false;
        try (var controller = Robolectric.buildActivity(SetupActivity.class).setup()) {
            AlertDialog panel = open(controller.get(), "Companion");
            assertNotNull(label(panel.getWindow().getDecorView(), "Companion setting unavailable."));
            assertFalse(panel.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled());
            assertEquals(0, Settings.writes);
        }
    }

    @Test public void recreationRetainsOnlyPendingCompanionChoice() {
        try (var controller = Robolectric.buildActivity(SetupActivity.class).setup()) {
            chooseOff(open(controller.get(), "Companion"));
            controller.recreate();
            idle();
            AlertDialog restored = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(label(restored.getWindow().getDecorView(), "Second Screen Companion\nOff"));
            assertNull(label(restored.getWindow().getDecorView(), "Other\nLow"));
            assertTrue(Settings.enabled);
            restored.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            idle();
            assertFalse(Settings.enabled);
            assertEquals(1, Settings.writes);
        }
    }

    private static void chooseOff(AlertDialog panel) {
        click(panel.getWindow().getDecorView(), "Second Screen Companion\nOn");
        AlertDialog choices = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(1, choices.getListView().getCheckedItemPosition());
        choices.getListView().performItemClick(null, 0, 0);
        idle();
        assertNotNull(label(panel.getWindow().getDecorView(), "Second Screen Companion\nOff"));
    }

    private static AlertDialog open(SetupActivity activity, String button) {
        click(activity.findViewById(android.R.id.content), button);
        activity.getFragmentManager().executePendingTransactions();
        idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static void click(View root, String text) {
        View view = label(root, text);
        assertTrue(text, view instanceof Button);
        assertTrue(view.performClick());
        idle();
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static View label(View view, String text) {
        return label(view, text, false);
    }

    private static View label(View view, String text, boolean prefix) {
        if (view instanceof TextView) {
            String actual = ((TextView) view).getText().toString();
            if (prefix ? actual.startsWith(text) : actual.equals(text)) return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); ++i) {
                View match = label(group.getChildAt(i), text, prefix);
                if (match != null) return match;
            }
        }
        return null;
    }
}
