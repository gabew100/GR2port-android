// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class GameLogsTest {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path latest = GameLogs.path(root, false);
        Path previous = GameLogs.path(root, true);
        GameLogs.keepPrevious(root);
        check(!GameLogs.available(previous), "a fresh install has no previous log");

        Files.createDirectories(latest.getParent());
        String catcher = "[Render.Vulkan] <Info> (private-thread) catcher.cpp:825 LogDevice: ";
        String warning = "[Render.Vulkan] <Warning> (private-thread) catcher.cpp:461 LogWatch: ";
        String failure = "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:758 Report: "
                + "GR2port: the device is lost\n";
        String source = catcher + "GR2port catcher: the picked GPU: \"Mali-G615 MC6\", eIntegratedGpu, "
                + "vendor 0x13b5 device 0xa867, Vulkan 1.3.246, driver version 0x1234, "
                + "driver ArmProprietary \"private-driver\" \"driver-private@home.example\", "
                + "conformance 1.3.0.0\n"
                + catcher + "GR2port catcher: settings {\"upscaler\":\"gsr2\","
                + "\"shadow_quality\":\"medium\",\"frame_generation\":true,\"extras\":"
                + "{\"full-name-secret\":true},\"unknown\":\"player@example.invalid\"}\n"
                + warning + "GR2port catcher: [31.200 s] the GPU has not finished a frame for 460 ms. "
                + "private-user-data /storage/emulated/0/Documents/private.zip 0xdeadbeef\n"
                + warning + "GR2port catcher: [32.200 s] the render thread has been in the present for 1200 ms\n"
                + warning + "GR2port catcher: [33.200 s] the game has started no frame for 2040 ms (frame 88)\n"
                + "[Render.Vulkan] <Error> (private-thread) device.cpp:144 Create: "
                + "GR2port: no Vulkan loader: /data/user/0/private/path\n"
                + "[Render.Vulkan] <Error> (private-thread) another.cpp:144 Create: "
                + "GR2port: no GPU has what the renderer needs\n"
                + catcher + "GR2port catcher: environment variables set: TOKEN=secret-credential\n"
                + catcher + "GR2port catcher: deviceUUID: abcdef-private-id, raw: 0x00112233\n"
                + catcher + "GR2port catcher: settings {\"upscaler\":\"not a public value secret\","
                + "\"shadow_quality\":\"max\\\"private\",\"gpu_crash_catcher\":\"secret\"}\n"
                + failure
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:765 Check: "
                + "GR2port: the wait for an earlier frame reported it, 182 ms after frame 2011 "
                + "went to the GPU; the frame recorded last is 2012\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:354 ReportFrames: "
                + "GR2port: frame 2011 drew game frame 2537: the world, 1600 draws, 127 casters, 5470665 indices, 31 passes\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:432 ReportMemory: "
                + "GR2port: GPU memory at the last frame: 1585 MB in use of a budget of 4096 MB, "
                + "1585 MB of it the renderer's; 1515 buffers live, 7815 freed so far\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:446 ReportCheckpoints: "
                + "GR2port: no checkpoints on this GPU\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:765 Check: "
                + "GR2port: user@example.invalid reported it, 777 ms after frame 1 "
                + "went to the GPU; the frame recorded last is 1\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:354 ReportFrames: "
                + "GR2port: frame 77 drew game frame 1: the screen alone, 1 draws, 1 casters, 1 indices, 1 passes /private/path\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:432 ReportMemory: "
                + "GR2port: GPU memory at the last frame: 900 MB in use of a budget of 900 MB, "
                + "900 MB of it the renderer's; 0 buffers live, 0 freed so far TOKEN=secret\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:526 ReportFault: "
                + "GR2port: fault address 0xdeadbeef; private buffer name\n";
        Files.writeString(latest, source);
        GameLogs.keepPrevious(root);
        check(Files.readString(latest).equals(source), "startup still has the original device-loss marker");
        check(Files.readString(previous).equals(source), "the original failing session was archived");

        Path shareDir = root.resolve("public-share");
        Path snapshot = GameLogs.publicSnapshot(previous, shareDir);
        String report = Files.readString(snapshot);
        check(snapshot.getFileName().toString().matches("gr2port-public-log-[0-9]+\\.txt"),
                "public snapshots use their own filename namespace");
        for (String expected : new String[] {"GPU: Mali-G615 MC6", "Vulkan: 1.3.246",
                "Driver version: 0x1234", "Driver: ArmProprietary", "upscaler: gsr2",
                "shadow_quality: medium", "frame_generation: true", "GPU frame stalled: 460 ms",
                "Render thread blocked (the present): 1200 ms", "No new game frame: 2040 ms",
                "Vulkan device loss recorded: yes", "GR2port: no Vulkan loader",
                "Reported by: the wait for an earlier frame", "Time since last GPU submission: 182 ms",
                "Last submitted renderer frame: 2011", "Last recorded renderer frame: 2012",
                "Frame 2011 (game frame 2537, world): 1600 draws, 127 casters, 5470665 indices, 31 passes",
                "GPU memory: 1585 / 4096 MiB (1585 MiB renderer)", "GPU buffers: 1515 live, 7815 freed",
                "GPU checkpoints: unavailable"}) {
            check(report.contains(expected), "missing permitted diagnostic: " + expected);
        }
        for (String secret : new String[] {"private-", "private.zip", "private/path", "@",
                "0xa867", "0xdeadbeef", "0x00112233", "TOKEN=", "secret", "frame 88",
                "no GPU has what the renderer needs", "777 ms", "Frame 77", "900 / 900", "fault address"}) {
            check(!report.contains(secret), "unexpected material in public report: " + secret);
        }

        Files.writeString(latest, "");
        GameLogs.keepPrevious(root);
        check(Files.readString(previous).equals(source), "an empty run preserves the original archived log");
        Files.writeString(latest, "next session\n");
        GameLogs.keepPrevious(root);
        check(Files.readString(previous).equals("next session\n"), "the latest session replaces the archive");
        check(Files.readString(snapshot).equals(report), "the shared report stays independent of the archive");

        Files.writeString(latest, "[Render.Vulkan] <Info> (custom thread) device.cpp:457 Create: "
                + "GR2port: renderer device Adreno (TM) 740 (queue family 0), checkpoints false, "
                + "fault information false, dynamic blend true, driver /private/driver\n");
        String rendererReport = Files.readString(GameLogs.publicSnapshot(latest, shareDir));
        check(rendererReport.contains("GPU: Adreno (TM) 740"), "renderer GPU works without Crash Catcher");
        check(!rendererReport.contains("private/driver"), "renderer driver string is not copied");

        Files.writeString(latest, "raw-only secret\n" + "a".repeat(25_000) + "\n");
        Files.write(latest, new byte[] {(byte) 0xc3}, StandardOpenOption.APPEND);
        String emptyReport = Files.readString(GameLogs.publicSnapshot(latest, shareDir));
        check(emptyReport.contains("No recognized public diagnostics"), "empty allowlist has a safe fallback");
        check(!emptyReport.contains("raw-only") && !emptyReport.contains("\uFFFD"),
                "oversized and invalid text is not copied");

        Files.writeString(latest, failure + (warning + "GR2port catcher: [0.000 s] "
                + "the GPU has not finished a frame for 20 ms. private data\n").repeat(110));
        String boundedReport = Files.readString(GameLogs.publicSnapshot(latest, shareDir));
        check(boundedReport.contains("Vulkan device loss recorded: yes"), "device-loss summary survives event clipping");
        check(boundedReport.lines().filter(s -> s.startsWith("GPU frame stalled: ")).count() == 96L,
                "event list is bounded");

        try {
            GameLogs.publicSnapshot(root.resolve("missing.txt"), root.resolve("failed-share"));
            throw new AssertionError("missing source unexpectedly shared");
        } catch (IOException expected) {
            try (var paths = Files.list(root.resolve("failed-share"))) {
                check(paths.findAny().isEmpty(), "failed exports leave no partial snapshot");
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
