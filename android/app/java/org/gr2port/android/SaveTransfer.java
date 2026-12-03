// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

// Save directories are shared with the guest. Only call while the game is closed.
final class SaveTransfer {
    private static final long MAX_BYTES = 256L << 20;
    private static final long MAX_FILE = 64L << 20;
    private static final int MAX_ENTRIES = 1024;
    private static final String PREVIOUS = ".save-transfer-previous";
    private static final String STAGED = ".save-transfer-staged";
    private static final String PARAM = "sce_sys/param.sfo";

    static final class Slot {
        final String title;
        final String name;
        final Path folder;

        Slot(String title, String name, Path folder) {
            this.title = title;
            this.name = name;
            this.folder = folder;
        }
    }

    static final class Pending implements AutoCloseable {
        final Path scratch;
        final List<Slot> slots;

        Pending(Path scratch, List<Slot> slots) {
            this.scratch = scratch;
            this.slots = slots;
        }

        @Override public void close() throws IOException {
            deleteTree(scratch);
        }
    }

    private SaveTransfer() {}

    static Path root(Path files) {
        return files.resolve("GR2port/savedata");
    }

    static Path previous(Path root) {
        return root.resolveSibling(PREVIOUS);
    }

    static void recover(Path root) throws IOException {
        Path old = previous(root);
        if (!Files.exists(root, NOFOLLOW_LINKS) && Files.isDirectory(old, NOFOLLOW_LINKS)) {
            Files.move(old, root, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    static boolean titleId(String value) {
        return value != null && value.matches("CUSA[0-9]{5}");
    }

    private static boolean slotName(String value) {
        return value != null && value.matches("data[0-9]{4}");
    }

    static void exportZip(Path from, OutputStream output) throws IOException {
        List<Slot> slots = collect(from, false);
        if (slots.isEmpty()) throw new IOException("There are no saves to export.");
        long total = 0;
        int count = 0;
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            for (Slot slot : slots) {
                validateSlot(slot.folder, slot.title, slot.name);
                try (Stream<Path> stream = Files.walk(slot.folder)) {
                    for (Path item : (Iterable<Path>) stream::iterator) {
                        if (Files.isDirectory(item, NOFOLLOW_LINKS)) continue;
                        if (!Files.isRegularFile(item, NOFOLLOW_LINKS)) throw invalid();
                        String name = slot.title + "/" + slot.name + "/" +
                                slot.folder.relativize(item).toString().replace('\\', '/');
                        checkPath(name);
                        long size = Files.size(item);
                        if (++count > MAX_ENTRIES || size > MAX_FILE || (total += size) > MAX_BYTES) {
                            throw tooLarge();
                        }
                        zip.putNextEntry(new ZipEntry(name));
                        Files.copy(item, zip);
                        zip.closeEntry();
                    }
                }
            }
        }
    }

    static Pending inspect(Path cache, InputStream input) throws IOException {
        Path scratch = Files.createTempDirectory(cache, "gr2-saves-");
        try {
            Path archive = scratch.resolve("import.zip");
            try (OutputStream output = Files.newOutputStream(archive)) {
                copy(input, output, MAX_BYTES + (2L << 20), null);
            }
            Path contents = Files.createDirectory(scratch.resolve("items"));
            unpack(archive, contents);
            Files.delete(archive);
            List<Slot> slots = collect(contents, true);
            if (slots.isEmpty()) {
                // A decrypted PS4 slot ZIP has the payload and original sce_sys folder,
                // optionally inside one or two enclosing directories.
                Path folder = contents;
                for (int i = 0; i < 2 && !Files.isRegularFile(folder.resolve(PARAM)); ++i) {
                    List<Path> children = children(folder);
                    if (children.size() != 1 || !Files.isDirectory(children.get(0))) break;
                    folder = children.get(0);
                }
                String[] metadata = readSfo(folder.resolve(PARAM), true);
                slots.add(new Slot(metadata[0], metadata[1], folder));
            }
            Set<String> seen = new HashSet<>();
            for (Slot slot : slots) {
                if (!seen.add(slot.title + "/" + slot.name)) throw invalid();
                readSfo(slot.folder.resolve(PARAM), true);
                validateSlot(slot.folder, slot.title, slot.name);
            }
            return new Pending(scratch, slots);
        } catch (IOException | RuntimeException error) {
            try {
                deleteTree(scratch);
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    static int conflicts(Path root, Pending pending) {
        int replaced = 0;
        for (Slot slot : pending.slots) {
            if (Files.exists(root.resolve(slot.title).resolve(slot.name), NOFOLLOW_LINKS)) ++replaced;
        }
        return replaced;
    }

    // Keep the previous complete tree alongside the active one (same filesystem).
    // If killed between renames, recover() puts the original back before Play.
    static void commit(Path root, Pending pending, boolean replace) throws IOException {
        recover(root);
        if (!replace && conflicts(root, pending) != 0) {
            throw new IOException("A slot already exists. Confirm replacement to continue.");
        }
        Files.createDirectories(root.getParent());
        Path stage = root.resolveSibling(STAGED);
        Path old = previous(root);
        deleteTree(stage);
        try {
            Files.createDirectory(stage);
            if (Files.exists(root, NOFOLLOW_LINKS)) copyTree(root, stage);
            for (Slot slot : pending.slots) {
                Path target = stage.resolve(slot.title).resolve(slot.name);
                deleteTree(target);
                copyTree(slot.folder, target);
            }
            if (Files.exists(root, NOFOLLOW_LINKS)) {
                deleteTree(old);
                Files.move(root, old, StandardCopyOption.ATOMIC_MOVE);
            }
            try {
                Files.move(stage, root, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException failure) {
                try {
                    recover(root);
                } catch (IOException rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
        } finally {
            deleteTree(stage);
        }
    }

    private static void unpack(Path archive, Path contents) throws IOException {
        Set<String> seen = new HashSet<>();
        long total = 0;
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            if (zip.size() == 0 || zip.size() > MAX_ENTRIES) throw invalid();
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements();) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) name = name.substring(0, name.length() - 1);
                checkPath(name);
                if (!seen.add(name.toLowerCase(Locale.ROOT))) throw invalid();
                Path output = contents.resolve(name);
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                    continue;
                }
                long size = entry.getSize();
                if (size < 0 || size > MAX_FILE || (total += size) > MAX_BYTES) throw tooLarge();
                Files.createDirectories(output.getParent());
                CRC32 crc = new CRC32();
                try (InputStream in = zip.getInputStream(entry);
                        OutputStream out = Files.newOutputStream(output, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    if (copy(in, out, size, crc) != size || crc.getValue() != entry.getCrc()) throw invalid();
                }
            }
        }
    }

    private static void checkPath(String path) throws IOException {
        if (path.length() > 240) throw invalid();
        String[] parts = path.split("/", -1);
        if (parts.length > 8) throw invalid();
        for (String part : parts) {
            if (!part.matches("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,79}") || part.endsWith(".")) throw invalid();
        }
    }

    private static List<Slot> collect(Path from, boolean strict) throws IOException {
        List<Slot> result = new ArrayList<>();
        List<Path> titles = children(from);
        // No title folders means the caller may inspect a PS4 single-slot ZIP.
        boolean byTitle = titles.stream().anyMatch(path -> titleId(path.getFileName().toString()));
        if (!byTitle) return result;
        for (Path title : titles) {
            String id = title.getFileName().toString();
            if (!titleId(id) || !Files.isDirectory(title, NOFOLLOW_LINKS)) {
                if (strict) throw invalid();
                continue;
            }
            for (Path dir : children(title)) {
                String name = dir.getFileName().toString();
                if (!slotName(name) || !Files.isDirectory(dir, NOFOLLOW_LINKS)) {
                    if (strict) throw invalid();
                    continue;
                }
                result.add(new Slot(id, name, dir));
            }
        }
        return result;
    }

    private static void validateSlot(Path folder, String title, String slot) throws IOException {
        String[] metadata = readSfo(folder.resolve(PARAM), false);
        if (!titleId(title) || !slotName(slot) || !title.equals(metadata[0]) || !slot.equals(metadata[1])) {
            throw new IOException("The save's title ID or slot does not match its metadata.");
        }
        Path payload = folder.resolve(slot + ".bin");
        if (!Files.isRegularFile(payload, NOFOLLOW_LINKS) || Files.size(payload) > MAX_FILE) throw invalid();
        try (DataInputStream in = new DataInputStream(Files.newInputStream(payload))) {
            byte[] header = new byte[16];
            in.readFully(header);
            ByteBuffer data = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            if (data.getInt() != 0x4c646767 || data.getInt() != 20121225) {
                throw new IOException("This is not a supported decrypted Gravity Rush 2 save.");
            }
            long size = Integer.toUnsignedLong(data.getInt());
            long records = Integer.toUnsignedLong(data.getInt());
            if (size != Files.size(payload) || records == 0 || records > 100000 || 16 + 16 * records >= size) {
                throw invalid();
            }
            // Check record-name bounds without interpreting or changing game state.
            for (int i = 0; i < records; ++i) {
                long offset = Integer.toUnsignedLong(Integer.reverseBytes(in.readInt()));
                in.readInt();
                in.readInt();
                in.readInt();
                if (offset < 16 + 16 * records || offset >= size) throw invalid();
            }
        }
    }

    private static String[] readSfo(Path path, boolean normalize) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > 65536) throw invalid();
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length < 20) throw invalid();
        ByteBuffer sfo = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (sfo.getInt() != 0x46535000) throw invalid();
        int version = sfo.getInt();
        if (version != 0x100 && version != 0x101) throw invalid();
        int keys = sfo.getInt(), data = sfo.getInt(), count = sfo.getInt();
        if (count < 1 || count > 128 || keys < 20 + 16 * count || data < keys || data > bytes.length) throw invalid();
        String title = null, slot = null;
        Set<String> seen = new HashSet<>();
        boolean changed = false;
        for (int i = 0; i < count; ++i) {
            int key = keys + Short.toUnsignedInt(sfo.getShort());
            int format = Short.toUnsignedInt(sfo.getShort());
            int length = sfo.getInt(), capacity = sfo.getInt(), offset = sfo.getInt();
            if (key >= data || offset < 0 || length < 0 || capacity < length ||
                    (long) data + offset + capacity > bytes.length) throw invalid();
            String name = terminated(bytes, key, data);
            if (!seen.add(name)) throw invalid();
            if (format == 0x0204) {
                int start = data + offset;
                // Sony's FORMAT field can omit the terminator from its byte count.
                // GR2port's SFO reader expects the count to include it.
                if (normalize && name.equals("FORMAT") && length == 3 && capacity >= 4 &&
                        bytes[start] == 'o' && bytes[start + 1] == 'b' &&
                        bytes[start + 2] == 's' && bytes[start + 3] == 0) {
                    sfo.putInt(24 + 16 * i, ++length);
                    changed = true;
                }
                terminated(bytes, start, start + length);
            } else if (format == 0x0404) {
                if (length != 4) throw invalid();
            } else if (format != 0x0004) {
                throw invalid();
            }
            if (name.equals("SAVEDATA_BLOCKS") && (format != 0x0004 || length != 8)) throw invalid();
            if (name.equals("TITLE_ID") || name.equals("SAVEDATA_DIRECTORY")) {
                if (format != 0x0204 || length < 2) throw invalid();
                String value = terminated(bytes, data + offset, data + offset + length);
                if (name.equals("TITLE_ID")) {
                    if (title != null) throw invalid();
                    title = value;
                } else {
                    if (slot != null) throw invalid();
                    slot = value;
                }
            }
        }
        if (!titleId(title) || !slotName(slot)) throw invalid();
        if (changed) Files.write(path, bytes);
        return new String[]{title, slot};
    }

    private static String terminated(byte[] bytes, int start, int limit) throws IOException {
        int end = start;
        while (end < limit && bytes[end] != 0) ++end;
        if (end == limit) throw invalid();
        return new String(bytes, start, end - start, StandardCharsets.US_ASCII);
    }

    private static List<Path> children(Path path) throws IOException {
        if (!Files.exists(path, NOFOLLOW_LINKS)) return List.of();
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) throw invalid();
        try (Stream<Path> files = Files.list(path)) {
            return files.sorted().collect(Collectors.toList());
        }
    }

    private static long copy(InputStream in, OutputStream out, long limit, CRC32 crc) throws IOException {
        byte[] buffer = new byte[32768];
        long bytes = 0;
        for (int n; (n = in.read(buffer)) != -1;) {
            if ((bytes += n) > limit) throw tooLarge();
            out.write(buffer, 0, n);
            if (crc != null) crc.update(buffer, 0, n);
        }
        return bytes;
    }

    private static void copyTree(Path source, Path destination) throws IOException {
        try (Stream<Path> stream = Files.walk(source)) {
            for (Path item : (Iterable<Path>) stream::iterator) {
                Path output = destination.resolve(source.relativize(item));
                if (Files.isDirectory(item, NOFOLLOW_LINKS)) {
                    Files.createDirectories(output);
                } else if (Files.isRegularFile(item, NOFOLLOW_LINKS)) {
                    Files.copy(item, output);
                } else {
                    throw invalid();
                }
            }
        }
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path, NOFOLLOW_LINKS)) return;
        if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
            for (Path child : children(path)) deleteTree(child);
        }
        Files.delete(path);
    }

    private static IOException invalid() {
        return new IOException("The ZIP does not contain a valid Gravity Rush 2 save and its slot metadata.");
    }

    private static IOException tooLarge() {
        return new IOException("The save archive is too large.");
    }
}
