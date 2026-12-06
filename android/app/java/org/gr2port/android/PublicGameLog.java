// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Public diagnostics are reconstructed from a narrow allowlist; no raw line is copied. */
final class PublicGameLog {
    private static final int MAX_LINE_CHARS = 8192;
    private static final int MAX_EVENTS = 96;
    private static final Pattern VULKAN_LINE = Pattern.compile(
            "^\\[Render\\.Vulkan\\] <(?:Trace|Debug|Info|Warning|Error|Critical)> "
                    + "\\([^\\r\\n]{0,96}\\) ([a-z_]+\\.cpp):[0-9]{1,6} [a-zA-Z0-9_]+: (.*)$");
    private static final Pattern GPU = Pattern.compile(
            "^GR2port catcher: the picked GPU: \"([^\"\\r\\n]{1,128})\", [A-Za-z]+, "
                    + "vendor 0x[0-9a-f]{1,8} device 0x[0-9a-f]{1,8}, "
                    + "Vulkan ([0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,4}), driver version "
                    + "(0x[0-9a-f]{1,8}), driver ([A-Za-z0-9]+) .*");
    private static final Pattern GPU_MODEL = Pattern.compile(
            "^(?:Adreno(?: \\(TM\\))? [0-9]{3,4}|(?:Mali|Immortalis)-G[0-9]{2,3}(?: MC[0-9]{1,2})?)$");
    private static final Pattern RENDERER_GPU = Pattern.compile(
            "^GR2port: renderer device ([^\\r\\n]{1,128}) \\(queue family [0-9]{1,3}\\), checkpoints .*");
    private static final Pattern DRIVER = Pattern.compile(
            "^(?:QualcommProprietary|ArmProprietary|MesaTurnip|MesaPanvk|ImaginationProprietary"
                    + "|ImaginationOpenSourceMesa|SamsungProprietary|MesaV3dv)$");
    private static final Pattern STALL = Pattern.compile(
            "^GR2port catcher: \\[[0-9]{1,8}\\.[0-9]{3} s\\] (?:"
                    + "(the GPU has not finished a frame for|the game has started no frame for)"
                    + " ([0-9]{1,9}) ms(?:[. (].*)?"
                    + "|the render thread has been in (waiting for the game's frame"
                    + "|the wait for an earlier frame|the swapchain image's acquire|recording the frame"
                    + "|the frame's submit|the present) for ([0-9]{1,9}) ms)$");
    private static final Pattern[] SETTINGS = {
        setting("upscaler", "\"(?:off|gsr2|fsr3|fsr4|dlss|xess)\""),
        setting("upscale_quality", "\"(?:native|quality|balanced|performance|ultra_performance)\""),
        setting("shadow_quality", "\"(?:original|medium|low|off|max)\""),
        setting("fog_quality", "\"(?:original|medium|low)\""),
        setting("frame_generation", "true|false"),
        setting("second_screen_companion", "true|false"),
        setting("gpu_crash_catcher", "true|false")
    };
    private static final String SETTINGS_PREFIX = "GR2port catcher: settings ";
    private static final String[] INIT_ERRORS = {
        "GR2port: no Vulkan loader", "GR2port: no surface extensions",
        "GR2port: no Vulkan instance", "GR2port: no custom Vulkan surface",
        "GR2port: no surface", "GR2port: could not enumerate Vulkan GPUs",
        "GR2port: no GPU has what the renderer needs", "GR2port: no device"
    };

    private PublicGameLog() {}

    private static Pattern setting(String key, String values) {
        return Pattern.compile("[{,]\"(" + key + ")\":(" + values + ")(?=[,}])");
    }

    static void write(Path source, Writer output) throws IOException {
        Map<String, String> details = new LinkedHashMap<>();
        ArrayDeque<String> events = new ArrayDeque<>();
        boolean deviceLost = false;
        boolean clipped = false;
        // Crash logs can end in the middle of a UTF-8 code point. Replacement characters never
        // enter the report: only fully matched tokens and canonical event labels are emitted.
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Files.newInputStream(source), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.length() > MAX_LINE_CHARS) continue;
                Matcher record = VULKAN_LINE.matcher(line);
                if (!record.matches()) continue;
                String file = record.group(1);
                String message = record.group(2);
                String event = null;
                if ("device_lost.cpp".equals(file) && "GR2port: the device is lost".equals(message)) {
                    deviceLost = true;
                    event = "Vulkan device lost";
                } else if ("device.cpp".equals(file)) {
                    // This startup record is present even when GPU Crash Catcher is disabled.
                    Matcher renderer = RENDERER_GPU.matcher(message);
                    if (renderer.matches() && GPU_MODEL.matcher(renderer.group(1)).matches()) {
                        details.put("GPU", renderer.group(1));
                    }
                    for (String label : INIT_ERRORS) {
                        if (message.equals(label) || message.startsWith(label + ": ")) {
                            event = label;
                            break;
                        }
                    }
                } else if ("catcher.cpp".equals(file)) {
                    Matcher gpu = GPU.matcher(message);
                    Matcher stall = STALL.matcher(message);
                    if (gpu.matches()) {
                        if (GPU_MODEL.matcher(gpu.group(1)).matches()) details.put("GPU", gpu.group(1));
                        details.put("Vulkan", gpu.group(2));
                        details.put("Driver version", gpu.group(3));
                        if (DRIVER.matcher(gpu.group(4)).matches()) details.put("Driver", gpu.group(4));
                    } else if (message.startsWith(SETTINGS_PREFIX)) {
                        String json = message.substring(SETTINGS_PREFIX.length());
                        for (Pattern pattern : SETTINGS) {
                            Matcher value = pattern.matcher(json);
                            if (value.find()) details.put(value.group(1), value.group(2).replace("\"", ""));
                        }
                    } else if (stall.matches()) {
                        if (stall.group(1) != null) {
                            event = (stall.group(1).startsWith("the GPU") ? "GPU frame stalled: "
                                    : "No new game frame: ") + stall.group(2) + " ms";
                        } else {
                            event = "Render thread blocked (" + stall.group(3) + "): " + stall.group(4) + " ms";
                        }
                    }
                }
                if (event != null) {
                    if (events.size() == MAX_EVENTS) {
                        events.removeFirst();
                        clipped = true;
                    }
                    events.addLast(event);
                }
            }
        }
        output.write("GR2port public game log (allowlisted diagnostics)\n");
        output.write("Raw messages, paths, identifiers, driver dumps and environment values are omitted.\n");
        for (Map.Entry<String, String> detail : details.entrySet()) {
            output.write(detail.getKey() + ": " + detail.getValue() + "\n");
        }
        if (deviceLost) output.write("Vulkan device loss recorded: yes\n");
        if (clipped) output.write("Only the most recent " + MAX_EVENTS + " recognized events are shown.\n");
        for (String event : events) output.write(event + "\n");
        if (details.isEmpty() && events.isEmpty()) {
            output.write("No recognized public diagnostics were found in this session.\n");
        }
    }
}
