// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE)
public class CompanionPhotoCatalogTest {
    private Context app;
    private Path index, originals;
    private static String name(int i) {
        return String.format(Locale.ROOT, "CUSA03694_20261205_231000_123_game_%06d.png", i);
    }
    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        index = app.getNoBackupFilesDir().toPath().resolve("companion-photo-receipts-v1");
        originals = Files.createDirectories(app.getFilesDir().toPath().resolve("GR2port/screenshots"));
    }

    @Test public void onlyObservedNativeReceiptsEnterIndex() throws Exception {
        // Neither private directories nor external storage are enumerated, even for plausible names.
        Files.write(originals.resolve(name(1)), new byte[]{1});
        Files.write(originals.resolve("export.jpeg"), new byte[]{2});
        Files.write(app.getFilesDir().toPath().resolve(name(2)), new byte[]{3});
        assertTrue(CompanionPhotoCatalog.read(app).isEmpty());
        assertFalse(Files.exists(index));
        for (String wrong : new String[]{null, "", "../" + name(1), "folder/" + name(2),
                originals.resolve(name(1)).toString(), name(9) + ".jpg", name(4) + "\n" + name(5)}) {
            assertThrows(IOException.class, () -> CompanionPhotoCatalog.record(app, wrong));
        }
        CompanionPhotoCatalog.record(app, name(2)); // Native receipt, original absent/moved.
        assertEquals(Collections.singletonList(name(2)), CompanionPhotoCatalog.read(app));
        assertNull(CompanionSavedPhotos.review(app, name(2), 80, 80));
    }

    @Test public void capAndDuplicateAffectOnlyIndexNeverOriginals() throws Exception {
        Files.write(originals.resolve(name(0)), new byte[]{77});
        for (int i = 0; i <= CompanionPhotoCatalog.LIMIT; ++i) CompanionPhotoCatalog.record(app, name(i));
        byte[] snapshot = Files.readAllBytes(index);
        CompanionPhotoCatalog.record(app, name(1));
        List<String> saved = CompanionPhotoCatalog.read(app);
        assertArrayEquals(snapshot, Files.readAllBytes(index));
        assertEquals(CompanionPhotoCatalog.LIMIT, saved.size());
        assertEquals(name(CompanionPhotoCatalog.LIMIT), saved.get(0));
        assertEquals(name(1), saved.get(saved.size() - 1));
        assertArrayEquals(new byte[]{77}, Files.readAllBytes(originals.resolve(name(0))));
    }

    @Test public void incompleteOversizedOrMalformedIndexFailsClosed() throws Exception {
        for (String invalid : new String[]{"", name(3), "../" + name(1) + "\n",
                name(4) + "\n" + name(4) + "\n", "/sdcard/DCIM/photo.jpg\n"}) {
            Files.write(index, invalid.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            assertThrows(IOException.class, () -> CompanionPhotoCatalog.read(app));
            assertThrows(IOException.class, () -> CompanionPhotoCatalog.record(app, name(1)));
            assertEquals(invalid, new String(Files.readAllBytes(index), java.nio.charset.StandardCharsets.US_ASCII));
        }
        Files.write(index, new byte[64 * 1024]);
        assertThrows(IOException.class, () -> CompanionPhotoCatalog.read(app));
    }

    @Test public void linkedIndexIsNeverFollowedOrReplaced() throws Exception {
        Path outside = Files.createTempFile(app.getCacheDir().toPath(), "gallery-other", ".list");
        byte[] bytes = (name(3) + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        Files.write(outside, bytes);
        Files.createSymbolicLink(index, outside);
        assertThrows(IOException.class, () -> CompanionPhotoCatalog.read(app));
        assertThrows(IOException.class, () -> CompanionPhotoCatalog.record(app, name(33)));
        assertTrue(Files.isSymbolicLink(index));
        assertArrayEquals(bytes, Files.readAllBytes(outside));
    }
}
