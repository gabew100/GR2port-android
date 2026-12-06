// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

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

    static synchronized Path publicSnapshot(Path log, Path directory) throws IOException {
        Files.createDirectories(directory);
        Path copy = Files.createTempFile(directory, "gr2port-public-log-", ".txt");
        try (BufferedWriter output = Files.newBufferedWriter(copy)) {
            PublicGameLog.write(log, output);
            return copy;
        } catch (IOException error) {
            Files.deleteIfExists(copy);
            throw error;
        }
    }
}
