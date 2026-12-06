// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class GameLogs {
    private GameLogs() {}

    static Path path(Path files, boolean previous) {
        return files.resolve("GR2port/log").resolve(previous ? "previous-log.txt" : "log.txt");
    }

    static boolean available(Path log) {
        try {
            return Files.isRegularFile(log) && Files.size(log) > 0;
        } catch (IOException error) {
            return false;
        }
    }

    static synchronized void keepPrevious(Path files) throws IOException {
        Path latest = path(files, false);
        if (!available(latest)) return;
        Path previous = path(files, true);
        Path temporary = Files.createTempFile(previous.getParent(), "previous-log-", ".tmp");
        try {
            // The native startup checks log.txt for device loss before opening a new game log.
            Files.copy(latest, temporary, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.COPY_ATTRIBUTES);
            Files.move(temporary, previous, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static synchronized Path publicBundle(Path files, Path directory, String device,
                                          String androidVersion, String appBuild) throws IOException {
        Path latest = path(files, false);
        Path previous = path(files, true);
        boolean hasLatest = available(latest);
        boolean hasPrevious = available(previous);
        if (!hasLatest && !hasPrevious) throw new IOException("No game logs are available");

        Files.createDirectories(directory);
        Path bundle = Files.createTempFile(directory, "gr2port-diagnostics-", ".zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(bundle))) {
            writeEntry(zip, "device.txt", "Device: " + singleLine(device) + "\n"
                    + "Android: " + singleLine(androidVersion) + "\n"
                    + "GR2port build: " + singleLine(appBuild) + "\n");
            if (hasLatest) writeReport(zip, "latest-game-log.txt", latest);
            if (hasPrevious) writeReport(zip, "previous-game-log.txt", previous);
        } catch (IOException error) {
            Files.deleteIfExists(bundle);
            throw error;
        }
        return bundle;
    }

    private static String singleLine(String value) {
        return value.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", " ").strip();
    }

    private static void writeReport(ZipOutputStream zip, String name, Path log) throws IOException {
        StringWriter report = new StringWriter();
        PublicGameLog.write(log, report);
        writeEntry(zip, name, report.toString());
    }

    private static void writeEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
