// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Map;
import java.util.Comparator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class SaveTransferTest {
    private static final String TITLE = "CUSA03694";
    private static final String SLOT = "data0001";
    private static int checks;

    public static void main(String[] args) throws IOException {
        Path temp = Files.createTempDirectory("gr2-save-test-");
        try {
            Path root = SaveTransfer.root(temp.resolve("files"));
            Path cache = Files.createDirectory(temp.resolve("cache"));
            Path active = root.resolve(TITLE).resolve(SLOT);
            Files.createDirectories(active.resolve("sce_sys"));
            Files.write(active.resolve(SLOT + ".bin"), payload((byte) 1));
            Files.write(active.resolve("sce_sys/param.sfo"), sfo(TITLE, SLOT));
            ByteArrayOutputStream nativeZip = new ByteArrayOutputStream();
            SaveTransfer.exportZip(root, nativeZip);
            Path target = SaveTransfer.root(temp.resolve("other"));
            try (SaveTransfer.Pending pending = SaveTransfer.inspect(cache,
                    new ByteArrayInputStream(nativeZip.toByteArray()))) {
                check(pending.slots.size() == 1 && SaveTransfer.conflicts(target, pending) == 0,
                        "Android archive round trip parses");
                SaveTransfer.commit(target, pending, false);
            }
            Path loaded = target.resolve(TITLE).resolve(SLOT);
            check(Arrays.equals(Files.readAllBytes(loaded.resolve(SLOT + ".bin")), payload((byte) 1)),
                    "Android restore kept payload bytes");
            check(Arrays.equals(Files.readAllBytes(loaded.resolve("sce_sys/param.sfo")), sfo(TITLE, SLOT)),
                    "Android restore kept original metadata");

            Path unrelated = target.resolve(TITLE).resolve("data0002");
            Files.createDirectories(unrelated);
            Files.writeString(unrelated.resolve("sentinel"), "keep");
            byte[] ps4 = zip(Map.of(
                    "apollo_1/" + SLOT + ".bin", payload((byte) 2),
                    "apollo_1/sce_sys/param.sfo", sfo(TITLE, SLOT),
                    "apollo_1/sce_sys/keystone", new byte[]{4}));
            try (SaveTransfer.Pending pending = SaveTransfer.inspect(cache, new ByteArrayInputStream(ps4))) {
                check(SaveTransfer.conflicts(target, pending) == 1, "existing slot prompts");
                reject(() -> SaveTransfer.commit(target, pending, false), "overwrite denied before confirmation");
                check(Arrays.equals(Files.readAllBytes(loaded.resolve(SLOT + ".bin")), payload((byte) 1)),
                        "cancel leaves existing payload alone");
                SaveTransfer.commit(target, pending, true);
            }
            check(Arrays.equals(Files.readAllBytes(loaded.resolve(SLOT + ".bin")), payload((byte) 2)),
                    "confirmed PS4 import copied payload");
            check(Files.readAllBytes(loaded.resolve("sce_sys/keystone"))[0] == 4,
                    "confirmed import preserved PS4 slot metadata");
            check(Files.readString(unrelated.resolve("sentinel")).equals("keep"), "unrelated slot survived");
            Path previous = SaveTransfer.previous(target);
            check(Arrays.equals(Files.readAllBytes(previous.resolve(TITLE).resolve(SLOT + "/" + SLOT + ".bin")),
                    payload((byte) 1)), "automatic backup preserved old payload");

            byte[] wrongTitle = zip(Map.of(TITLE + "/" + SLOT + "/" + SLOT + ".bin", payload((byte) 1),
                    TITLE + "/" + SLOT + "/sce_sys/param.sfo", sfo("CUSA04943", SLOT)));
            reject(() -> SaveTransfer.inspect(cache, new ByteArrayInputStream(wrongTitle)),
                    "mismatched metadata rejected");
            byte[] incomplete = zip(Map.of(SLOT + ".bin", payload((byte) 2)));
            reject(() -> SaveTransfer.inspect(cache, new ByteArrayInputStream(incomplete)), "missing metadata rejected");
            byte[] invalidPath = zip(Map.of("../outside.bin", new byte[]{0}));
            reject(() -> SaveTransfer.inspect(cache, new ByteArrayInputStream(invalidPath)), "invalid archive path rejected");
            byte[] malformed = zip(Map.of(SLOT + ".bin", new byte[32], "sce_sys/param.sfo", sfo(TITLE, SLOT)));
            reject(() -> SaveTransfer.inspect(cache, new ByteArrayInputStream(malformed)), "non-game payload rejected");
            byte[] cut = Arrays.copyOf(ps4, ps4.length - 12);
            reject(() -> SaveTransfer.inspect(cache, new ByteArrayInputStream(cut)), "incomplete ZIP rejected");
            check(Arrays.equals(Files.readAllBytes(loaded.resolve(SLOT + ".bin")), payload((byte) 2)),
                    "invalid archives leave live data alone");

            // Model a process stop between moving the current saves aside and installing the staged copy.
            Files.move(root, SaveTransfer.previous(root), StandardCopyOption.ATOMIC_MOVE);
            SaveTransfer.recover(root);
            check(Files.exists(active.resolve(SLOT + ".bin")), "interrupted swap restored previous active tree");

            if (args.length == 1) {
                try (var input = Files.newInputStream(Path.of(args[0]));
                        var pending = SaveTransfer.inspect(cache, input)) {
                    check(pending.slots.size() == 1 && pending.slots.get(0).title.equals("CUSA04943"),
                            "public Apollo decrypted PS4 fixture accepted with its own title ID");
                }
            }
            System.out.println(checks + " save-transfer checks passed");
        } finally {
            try (var paths = Files.walk(temp)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.delete(path);
            }
        }
    }

    static byte[] payload(byte value) {
        return ByteBuffer.allocate(35).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x4c646767).putInt(20121225).putInt(35).putInt(1)
                .putInt(32).putInt(9).putInt(0).putInt(0)
                .put((byte) 'f').put((byte) 0).put(value).array();
    }

    static byte[] sfo(String title, String slot) {
        byte[] key = "TITLE_ID\0SAVEDATA_DIRECTORY\0".getBytes(StandardCharsets.US_ASCII);
        byte[] v1 = (title + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] v2 = (slot + "\0").getBytes(StandardCharsets.US_ASCII);
        int keys = 20 + 32, values = keys + key.length;
        return ByteBuffer.allocate(values + v1.length + v2.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46535000).putInt(0x0101).putInt(keys).putInt(values).putInt(2)
                .putShort((short) 0).putShort((short) 0x0204).putInt(v1.length).putInt(v1.length).putInt(0)
                .putShort((short) 9).putShort((short) 0x0204).putInt(v2.length).putInt(v2.length).putInt(v1.length)
                .put(key).put(v1).put(v2).array();
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return output.toByteArray();
    }

    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
        ++checks;
    }

    private interface Checked { void run() throws IOException; }

    private static void reject(Checked action, String reason) {
        try {
            action.run();
        } catch (IOException expected) {
            ++checks;
            return;
        }
        throw new AssertionError(reason);
    }
}
