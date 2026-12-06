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
    private static final int MAX_CRASH_FRAMES = 8;
    private static final String NUMBER = "([0-9]{1,12})";
    private static final Pattern LOSS_CAUSE = Pattern.compile(
            "^GR2port: (the wait for an earlier frame|the frame's submit|"
                    + "the swapchain's next image|the present) reported it, "
                    + NUMBER + " ms after frame " + NUMBER + " went to the GPU; the frame recorded last is "
                    + NUMBER + "$");
    private static final Pattern LOSS_FRAME = Pattern.compile(
            "^GR2port: frame " + NUMBER + " drew game frame " + NUMBER
                    + ": (the world|the screen alone), " + NUMBER + " draws, " + NUMBER + " casters, "
                    + NUMBER + " indices, " + NUMBER + " passes$");
    private static final Pattern LOSS_MEMORY = Pattern.compile(
            "^GR2port: GPU memory at the last frame: " + NUMBER + " MB in use of a budget of "
                    + NUMBER + " MB, " + NUMBER + " MB of it the renderer's; " + NUMBER
                    + " buffers live, " + NUMBER + " freed so far$");
    private static final Pattern MALI_TRANSLATION_FAULT = Pattern.compile(
            "^GR2port: fault \"Exception type 0x[0-9a-fA-F]{1,8}: TRANSLATION_FAULT at level "
                    + "([0-4])\\. VA: 0x[0-9a-fA-F]{1,16}\\. Access type 0x[0-9a-fA-F]{1,8}: "
                    + "(Read|Write)\\. [^\"\\r\\n]*\", [0-9]+ addresses, [0-9]+ vendor records, "
                    + "a vendor binary of [0-9]+ bytes$");
    private static final Pattern LOG_LINE = Pattern.compile(
            "^\\[(Render\\.Vulkan|Config)\\] <(?:Trace|Debug|Info|Warning|Error|Critical)> "
                    + "\\([^\\r\\n]{0,96}\\) ([a-z_]+\\.cpp):[0-9]{1,6} [a-zA-Z0-9_]+: (.*)$");
    private static final Pattern GPU = Pattern.compile(
            "^GR2port catcher: the picked GPU: \"([^\"\\r\\n]{1,128})\", [A-Za-z]+, "
                    + "vendor 0x[0-9a-f]{1,8} device 0x[0-9a-f]{1,8}, "
                    + "Vulkan ([0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,4}), driver version "
                    + "(0x[0-9a-f]{1,8}), driver ([A-Za-z0-9]+) .*");
    private static final Pattern GPU_MODEL = Pattern.compile(
            "^(?:(?:Turnip )?Adreno(?: \\(TM\\))? [0-9]{3,4}"
                    + "|(?:Mali|Immortalis|PanVK)-G[0-9]{2,3}(?: MC[0-9]{1,2})?)$");
    private static final Pattern RENDERER_GPU = Pattern.compile(
            "^GR2port: renderer device ([^\\r\\n]{1,128}) \\(queue family [0-9]{1,3}\\), "
                    + "checkpoints (?:true|false), fault information (?:true|false), "
                    + "dynamic blend (?:true|false), driver (.*)$");
    private static final Pattern ARM_RELEASE = Pattern.compile(
            "^(?:Mali|Immortalis)-G[0-9]{2,3}(?: MC[0-9]{1,2})? "
                    + "v[0-9]{1,3}\\.(r[0-9]{1,3}p[0-9]{1,3})(?:[-. ].*)?$");
    private static final Pattern MESA_RELEASE = Pattern.compile(
            "^(panvk|turnip Mesa driver) Mesa ([0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}"
                    + "(?:-devel|-rc[0-9]{1,3})?)(?: .*)?$");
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
        setting("fog_quality", "\"(?:original|medium|low|off)\""),
        setting("render_size", "\"(?:544p|720p|900p|1080p|1440p|4K|5K|8K|Adaptive 720p"
                + "|Adaptive 1080p|720p \\(480p internal\\))\""),
        setting("shadow_distance", "[0-9]{1,3}"),
        setting("frame_generation", "true|false"),
        setting("second_screen_companion", "true|false"),
        setting("gpu_crash_catcher", "true|false")
    };
    private static final String SETTINGS_PREFIX = "GR2port catcher: settings ";
    private static final String START_SETTINGS_PREFIX = "GR2port: settings GR2port: ";
    private static final Pattern JSON_TOKEN = Pattern.compile("\"(?:[^\"\\\\]|\\\\.)*+\"|[{}\\[\\],]");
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

    private static void addSettings(String json, Map<String, String> details) {
        Matcher tokens = JSON_TOKEN.matcher(json);
        int depth = 0;
        while (tokens.find()) {
            char token = json.charAt(tokens.start());
            if (token == '{' || token == '[') {
                ++depth;
            } else if (token == '}' || token == ']') {
                --depth;
            }
            if (depth == 1 && (token == '{' || token == ',')) {
                for (Pattern setting : SETTINGS) {
                    Matcher value = setting.matcher(json).region(tokens.start(), json.length());
                    if (value.lookingAt()) {
                        details.put(value.group(1), value.group(2).replace("\"", ""));
                        break;
                    }
                }
            }
        }
    }

    private static void addRendererGpu(Matcher renderer, Map<String, String> details) {
        if (GPU_MODEL.matcher(renderer.group(1)).matches()) details.put("GPU", renderer.group(1));
        String driver = renderer.group(2);
        Matcher arm = ARM_RELEASE.matcher(driver);
        Matcher mesa = MESA_RELEASE.matcher(driver);
        if (arm.matches()) {
            details.put("Driver", "ArmProprietary");
            details.put("Driver release", arm.group(1));
        } else if (mesa.matches()) {
            details.put("Driver", "panvk".equals(mesa.group(1)) ? "MesaPanvk" : "MesaTurnip");
            details.put("Driver release", mesa.group(2));
        }
    }

    // These messages originate in device_lost.cpp. Match the entire native format:
    // unknown operations, pointer fields, arbitrary driver strings and raw dumps stay out.
    private static void addDeviceLossDetail(String message, Map<String, String> details,
                                            ArrayDeque<String> frames) {
        Matcher cause = LOSS_CAUSE.matcher(message);
        if (cause.matches()) {
            details.put("Reported by", cause.group(1));
            details.put("Time since last GPU submission", cause.group(2) + " ms");
            details.put("Last submitted renderer frame", cause.group(3));
            details.put("Last recorded renderer frame", cause.group(4));
            return;
        }
        Matcher frame = LOSS_FRAME.matcher(message);
        if (frame.matches()) {
            if (frames.size() == MAX_CRASH_FRAMES) frames.removeFirst();
            frames.addLast("Frame " + frame.group(1) + " (game frame " + frame.group(2) + ", "
                    + ("the world".equals(frame.group(3)) ? "world" : "screen only") + "): "
                    + frame.group(4) + " draws, " + frame.group(5) + " casters, "
                    + frame.group(6) + " indices, " + frame.group(7) + " passes");
            return;
        }
        Matcher fault = MALI_TRANSLATION_FAULT.matcher(message);
        if (fault.matches()) {
            details.put("GPU fault", "TRANSLATION_FAULT (level " + fault.group(1) + ", "
                    + fault.group(2) + ")");
            return;
        }
        Matcher memory = LOSS_MEMORY.matcher(message);
        if (memory.matches()) {
            details.put("GPU memory", memory.group(1) + " / " + memory.group(2) + " MiB ("
                    + memory.group(3) + " MiB renderer)");
            details.put("GPU buffers", memory.group(4) + " live, " + memory.group(5) + " freed");
        } else if ("GR2port: no checkpoints on this GPU".equals(message)) {
            details.put("GPU checkpoints", "unavailable");
        }
    }

    static void write(Path source, Writer output) throws IOException {
        Map<String, String> details = new LinkedHashMap<>();
        ArrayDeque<String> events = new ArrayDeque<>();
        Map<String, String> lossDetails = new LinkedHashMap<>();
        ArrayDeque<String> crashFrames = new ArrayDeque<>();
        boolean deviceLost = false;
        boolean clipped = false;
        // Crash logs can end in the middle of a UTF-8 code point. Replacement characters never
        // enter the report: only fully matched tokens and canonical event labels are emitted.
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Files.newInputStream(source), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.length() > MAX_LINE_CHARS) continue;
                Matcher record = LOG_LINE.matcher(line);
                if (!record.matches()) continue;
                String file = record.group(2);
                String message = record.group(3);
                if ("Config".equals(record.group(1))) {
                    if ("start_report.cpp".equals(file) && message.startsWith(START_SETTINGS_PREFIX)) {
                        addSettings(message.substring(START_SETTINGS_PREFIX.length()), details);
                    }
                    continue;
                }
                String event = null;
                if ("device_lost.cpp".equals(file)) {
                    if ("GR2port: the device is lost".equals(message)) {
                        deviceLost = true;
                        lossDetails.clear();
                        crashFrames.clear();
                        event = "Vulkan device lost";
                    } else if (deviceLost) {
                        addDeviceLossDetail(message, lossDetails, crashFrames);
                    }
                } else if ("device.cpp".equals(file)) {
                    // This startup record is present even when GPU Crash Catcher is disabled.
                    Matcher renderer = RENDERER_GPU.matcher(message);
                    if (renderer.matches()) addRendererGpu(renderer, details);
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
                        addSettings(message.substring(SETTINGS_PREFIX.length()), details);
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
        if (deviceLost) {
            output.write("Vulkan device loss recorded: yes\n");
            for (Map.Entry<String, String> detail : lossDetails.entrySet()) {
                output.write(detail.getKey() + ": " + detail.getValue() + "\n");
            }
            for (String frame : crashFrames) output.write(frame + "\n");
        }
        if (clipped) output.write("Only the most recent " + MAX_EVENTS + " recognized events are shown.\n");
        for (String event : events) output.write(event + "\n");
        if (details.isEmpty() && events.isEmpty()) {
            output.write("No recognized public diagnostics were found in this session.\n");
        }
    }
}
