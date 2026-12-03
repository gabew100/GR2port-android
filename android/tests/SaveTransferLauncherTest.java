// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE)
public class SaveTransferLauncherTest {
    private static final String SLOT = "data0001";
    private static final String TITLE = "CUSA03694";

    @Test public void setupRequiresBothPackages() {
        try (var controller = Robolectric.buildActivity(SetupActivity.class).setup()) {
            SetupActivity launch = controller.get();
            View content = launch.findViewById(android.R.id.content);
            Button install = find(content, "Install game");
            assertFalse(install.isEnabled());

            Button base = find(content, "Choose base game PKG");
            Button update = find(content, "Choose v1.11 update PKG");
            var activity = Shadows.shadowOf(launch);
            base.performClick();
            var basePick = activity.getNextStartedActivityForResult();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, basePick.intent.getAction());
            launch.onActivityResult(basePick.requestCode, Activity.RESULT_OK,
                    new Intent().setData(Uri.parse("content://gr2.fixture/base.pkg")));
            assertFalse(install.isEnabled());

            update.performClick();
            var updatePick = activity.getNextStartedActivityForResult();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, updatePick.intent.getAction());
            assertNotEquals(basePick.requestCode, updatePick.requestCode);
            launch.onActivityResult(updatePick.requestCode, Activity.RESULT_OK,
                    new Intent().setData(Uri.parse("content://gr2.fixture/update.pkg")));
            assertTrue(install.isEnabled());
        }
    }

    @Test public void pickerImportsOnlyAfterConfirmationAndExportsBackup() throws Exception {
        try (var controller = Robolectric.buildActivity(SetupActivity.class).setup()) {
            SetupActivity launch = controller.get();
            Uri document = Uri.parse("content://gr2.fixture/save.zip");
            Path cache = launch.getCacheDir().toPath();
            var resolver = Shadows.shadowOf(launch.getContentResolver());

            Path root = SaveTransfer.root(launch.getFilesDir().toPath());
            Path folder = root.resolve(TITLE).resolve(SLOT);
            Path payload = folder.resolve(SLOT + ".bin");
            Files.createDirectories(folder.resolve("sce_sys"));
            Files.write(payload, SaveTransferTest.payload((byte) 1));
            Files.write(folder.resolve("sce_sys/param.sfo"), SaveTransferTest.sfo(TITLE, SLOT));
            byte[] incoming = SaveTransferTest.zip(Map.of(SLOT + ".bin", SaveTransferTest.payload((byte) 2),
                    "sce_sys/param.sfo", SaveTransferTest.sfo(TITLE, SLOT)));

            for (boolean confirm : new boolean[]{false, true}) {
                resolver.registerInputStreamSupplier(document, () -> new ByteArrayInputStream(incoming));
                AlertDialog menu = choose(launch, 1);
                var pick = Shadows.shadowOf(launch).getNextStartedActivityForResult();
                assertEquals(Intent.ACTION_OPEN_DOCUMENT, pick.intent.getAction());
                launch.onActivityResult(pick.requestCode, Activity.RESULT_OK, new Intent().setData(document));
                waitFor(() -> ShadowAlertDialog.getLatestAlertDialog() != menu);
                AlertDialog change = ShadowAlertDialog.getLatestAlertDialog();
                assertEquals("Back up and replace", change.getButton(DialogInterface.BUTTON_POSITIVE).getText());
                assertArrayEquals(SaveTransferTest.payload((byte) 1), Files.readAllBytes(payload));
                change.getButton(confirm ? DialogInterface.BUTTON_POSITIVE : DialogInterface.BUTTON_NEGATIVE)
                        .performClick();
                idle();
            }
            waitFor(() -> {
                try { return Files.readAllBytes(payload)[34] == 2; } catch (Exception ignored) { return false; }
            });
            waitFor(() -> {
                AlertDialog last = ShadowAlertDialog.getLatestAlertDialog();
                Button b = find(launch.findViewById(android.R.id.content), "Save Data");
                b.performClick();
                return ShadowAlertDialog.getLatestAlertDialog() != last;
            });
            AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
            menu.getListView().performItemClick(null, 2, 2);
            var export = Shadows.shadowOf(launch).getNextStartedActivityForResult();
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, export.intent.getAction());
            assertEquals("application/zip", export.intent.getType());
            assertEquals("GR2port-previous-saves.zip", export.intent.getStringExtra(Intent.EXTRA_TITLE));
            ByteArrayOutputStream exported = new ByteArrayOutputStream();
            resolver.registerOutputStream(document, exported);
            launch.onActivityResult(export.requestCode, Activity.RESULT_OK, new Intent().setData(document));
            waitFor(() -> exported.size() > 0);
            idle();
            try (var stream = new ByteArrayInputStream(exported.toByteArray());
                    var pending = SaveTransfer.inspect(cache, stream)) {
                assertArrayEquals(SaveTransferTest.payload((byte) 1),
                        Files.readAllBytes(pending.slots.get(0).folder.resolve(SLOT + ".bin")));
            }
        }
    }

    private static AlertDialog choose(SetupActivity launch, int index) {
        Button button = find(launch.findViewById(android.R.id.content), "Save Data");
        assertNotNull(button);
        button.performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        dialog.getListView().performItemClick(null, index, index);
        idle();
        return dialog;
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 400; ++i) {
            idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Save transfer did not finish");
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static Button find(View view, String label) {
        if (view instanceof Button && label.contentEquals(((Button) view).getText())) return (Button) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); ++i) {
                Button result = find(group.getChildAt(i), label);
                if (result != null) return result;
            }
        }
        return null;
    }
}
