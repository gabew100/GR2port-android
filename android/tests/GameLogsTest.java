// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.nio.file.Files;
import java.nio.file.Path;

public final class GameLogsTest {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path latest = GameLogs.path(root, false);
        Path previous = GameLogs.path(root, true);
        GameLogs.keepPrevious(root);
        check(!GameLogs.available(previous), "a fresh install has no previous log");

        Files.createDirectories(latest.getParent());
        String failure = "GR2port: the device is lost\n";
        Files.writeString(latest, failure);
        GameLogs.keepPrevious(root);
        check(Files.readString(latest).equals(failure), "startup can still detect prior device loss");
        check(Files.readString(previous).equals(failure), "the failing session was archived");

        Path snapshot = GameLogs.snapshot(previous, root.resolve("share"));
        Files.writeString(latest, "");
        GameLogs.keepPrevious(root);
        check(Files.readString(previous).equals(failure), "an empty run keeps the last good log");

        Files.writeString(latest, "next session\n");
        GameLogs.keepPrevious(root);
        check(Files.readString(previous).equals("next session\n"), "the latest session replaces the archive");
        check(Files.readString(snapshot).equals(failure), "a selected share stays independent of the archive");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
