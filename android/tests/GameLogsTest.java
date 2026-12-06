// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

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
                + "GR2port: fault address 0xdeadbeef; private buffer name\n"
                + "[Render.Vulkan] <Error> (private-thread) device_lost.cpp:504 ReportFault: "
                + "GR2port: fault \"Exception type 0xc3: TRANSLATION_FAULT at level 3. VA: 0xdeadbeef. "
                + "Access type 0x2: Read. Source id 0x100: Shader core 0. Group 0.\", "
                + "1 addresses, 1 vendor records, a vendor binary of 0 bytes\n";
        Files.writeString(latest, source);
        GameLogs.keepPrevious(root);
        check(Files.readString(latest).equals(source), "startup still has the original device-loss marker");
        check(Files.readString(previous).equals(source), "the original failing session was archived");

        Path shareDir = root.resolve("public-share");
        Files.writeString(latest, catcher + "GR2port catcher: settings {\"upscaler\":\"off\"}\n");
        Path bundle = publicBundle(root, shareDir);
        Map<String, String> entries = readBundle(bundle);
        check(bundle.getFileName().toString().matches("gr2port-diagnostics-[0-9]+\\.zip"),
                "public bundles use their own filename namespace");
        check(entries.keySet().equals(Set.of("device.txt", "latest-game-log.txt", "previous-game-log.txt")),
                "the bundle contains only device details and both public reports");
        check(entries.get("device.txt").equals("Device: Test Phone\nAndroid: 13 (API 33)\n"
                + "GR2port build: 0.2.0-test (42)\n"), "the bundle includes device and app details");
        String latestReport = entries.get("latest-game-log.txt");
        check(latestReport.contains("upscaler: off") && !latestReport.contains("Vulkan device loss"),
                "the restarted session is labeled separately from the crash");
        String report = entries.get("previous-game-log.txt");
        for (String expected : new String[] {"GPU: Mali-G615 MC6", "Vulkan: 1.3.246",
                "Driver version: 0x1234", "Driver: ArmProprietary", "upscaler: gsr2",
                "shadow_quality: medium", "frame_generation: true", "GPU frame stalled: 460 ms",
                "Render thread blocked (the present): 1200 ms", "No new game frame: 2040 ms",
                "Vulkan device loss recorded: yes", "GR2port: no Vulkan loader",
                "Reported by: the wait for an earlier frame", "Time since last GPU submission: 182 ms",
                "Last submitted renderer frame: 2011", "Last recorded renderer frame: 2012",
                "Frame 2011 (game frame 2537, world): 1600 draws, 127 casters, 5470665 indices, 31 passes",
                "GPU memory: 1585 / 4096 MiB (1585 MiB renderer)", "GPU buffers: 1515 live, 7815 freed",
                "GPU checkpoints: unavailable", "GPU fault: TRANSLATION_FAULT (level 3, Read)"}) {
            check(report.contains(expected), "missing permitted diagnostic: " + expected);
        }
        for (String secret : new String[] {"private-", "private.zip", "private/path", "@",
                "0xa867", "0xdeadbeef", "0x00112233", "TOKEN=", "secret", "frame 88",
                "no GPU has what the renderer needs", "777 ms", "Frame 77", "900 / 900", "fault address",
                "Source id", "Shader core", "0xc3"}) {
            check(!report.contains(secret), "unexpected material in public report: " + secret);
        }

        Files.writeString(latest, "");
        GameLogs.keepPrevious(root);
        check(Files.readString(previous).equals(source), "an empty run preserves the original archived log");
        check(readBundle(publicBundle(root, shareDir)).keySet().equals(Set.of("device.txt", "previous-game-log.txt")),
                "an empty latest log still allows the previous report to be shared");
        Files.writeString(latest, "next session\n");
        GameLogs.keepPrevious(root);
        check(Files.readString(previous).equals("next session\n"), "the latest session replaces the archive");
        check(readBundle(bundle).equals(entries), "the shared ZIP stays independent of subsequent sessions");
        Files.delete(previous);
        check(readBundle(publicBundle(root, shareDir)).keySet().equals(Set.of("device.txt", "latest-game-log.txt")),
                "the first session can be shared before a previous log exists");

        Files.writeString(latest, "[Render.Vulkan] <Info> (custom thread) device.cpp:457 Create: "
                + "GR2port: renderer device Adreno (TM) 740 (queue family 0), checkpoints false, "
                + "fault information false, dynamic blend true, driver /private/driver\n");
        String rendererReport = render(latest);
        check(rendererReport.contains("GPU: Adreno (TM) 740"), "renderer GPU works without Crash Catcher");
        check(!rendererReport.contains("private/driver"), "renderer driver string is not copied");

        Files.writeString(latest, "[Config] <Info> (GR2port:Main) start_report.cpp:126 LogStart: "
                + "GR2port: settings GR2port: {\"extras\":{\"frame_generation\":true},"
                + "\"upscaler\":\"gsr2\",\"render_size\":\"720p (480p internal)\","
                + "\"shadow_distance\":50,\"gpu_crash_catcher\":false}\n"
                + "[Render.Vulkan] <Info> (Thread-5) device.cpp:461 CreateDevice: "
                + "GR2port: renderer device Mali-G615 MC2 (queue family 0), checkpoints false, "
                + "fault information true, dynamic blend false, driver Mali-G615 MC2 "
                + "v1.r44p1-01eac0.private-build-id\n");
        String startupReport = render(latest);
        for (String expected : new String[] {"GPU: Mali-G615 MC2", "Driver: ArmProprietary",
                "Driver release: r44p1", "upscaler: gsr2", "render_size: 720p (480p internal)",
                "shadow_distance: 50", "gpu_crash_catcher: false"}) {
            check(startupReport.contains(expected), "missing startup diagnostic: " + expected);
        }
        check(!startupReport.contains("private-build-id") && !startupReport.contains("frame_generation"),
                "public startup report excludes driver build IDs and nested settings");

        Files.writeString(latest, "[Render.Vulkan] <Info> (Thread-5) device.cpp:461 CreateDevice: "
                + "GR2port: renderer device Turnip Adreno (TM) 740 (queue family 0), checkpoints false, "
                + "fault information false, dynamic blend true, driver turnip Mesa driver "
                + "Mesa 26.2.5 (git-private-build-id)\n");
        String mesaReport = render(latest);
        check(mesaReport.contains("GPU: Turnip Adreno (TM) 740")
                && mesaReport.contains("Driver: MesaTurnip") && mesaReport.contains("Driver release: 26.2.5"),
                "Turnip exports its GPU name and Mesa release");
        check(!mesaReport.contains("private-build-id"), "Mesa build IDs stay out of public reports");

        Files.writeString(latest, "raw-only secret\n" + "a".repeat(25_000) + "\n");
        Files.write(latest, new byte[] {(byte) 0xc3}, StandardOpenOption.APPEND);
        String emptyReport = render(latest);
        check(emptyReport.contains("No recognized public diagnostics"), "empty allowlist has a safe fallback");
        check(!emptyReport.contains("raw-only") && !emptyReport.contains("\uFFFD"),
                "oversized and invalid text is not copied");

        Files.writeString(latest, failure + (warning + "GR2port catcher: [0.000 s] "
                + "the GPU has not finished a frame for 20 ms. private data\n").repeat(110));
        String boundedReport = render(latest);
        check(boundedReport.contains("Vulkan device loss recorded: yes"), "device-loss summary survives event clipping");
        check(boundedReport.lines().filter(s -> s.startsWith("GPU frame stalled: ")).count() == 96L,
                "event list is bounded");

        Files.delete(latest);
        Path failedShare = Files.createDirectory(root.resolve("failed-share"));
        try {
            publicBundle(root, failedShare);
            throw new AssertionError("a ZIP was created without any logs");
        } catch (IOException expected) {
            try (var paths = Files.list(failedShare)) {
                check(paths.findAny().isEmpty(), "failed exports leave no partial ZIP");
            }
        }
    }

    private static Path publicBundle(Path files, Path shareDir) throws IOException {
        return GameLogs.publicBundle(files, shareDir, "Test Phone", "13 (API 33)", "0.2.0-test (42)");
    }

    private static Map<String, String> readBundle(Path bundle) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(bundle.toFile())) {
            var allEntries = zip.entries();
            while (allEntries.hasMoreElements()) {
                var entry = allEntries.nextElement();
                try (var input = zip.getInputStream(entry)) {
                    entries.put(entry.getName(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            check(entries.size() == zip.size(), "ZIP entry names are unique");
        }
        return entries;
    }

    private static String render(Path log) throws IOException {
        StringWriter output = new StringWriter();
        PublicGameLog.write(log, output);
        return output.toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
