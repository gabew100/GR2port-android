// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.util.ArrayList;
import org.json.JSONObject;

/** An opt-in, in-memory history of observed HUD text. Never infer objectives from subtitles or a checkpoint. */
final class CompanionObjectiveHistory {
    private static final int LIMIT = 5;
    private final ArrayList<String> steps = new ArrayList<>(LIMIT);
    private String mission = "";
    private boolean currentReported;
    boolean enabled;

    void setEnabled(boolean value) {
        enabled = value;
        if (!enabled) clear();
    }

    void clear() {
        steps.clear();
        currentReported = false;
        mission = "";
    }

    void observe(JSONObject live) {
        if (!enabled) return;
        String nextMission = live == null ? "" : CompanionUiState.journalMissionId(live.optString("CurrentMissionName"));
        if (!nextMission.equals(mission)) clear();
        if (nextMission.isEmpty()) return;
        mission = nextMission;

        Object raw = live.opt("missionObjective");
        String text = normalize(raw);
        currentReported = !text.isEmpty();
        if (!currentReported || (!steps.isEmpty() && steps.get(0).equals(text))) return;
        // A repeated step becomes current again, but does not occupy two of the limited rows.
        steps.remove(text);
        if (steps.size() == LIMIT) steps.remove(LIMIT - 1);
        steps.add(0, text);
    }

    String current() { return currentReported ? steps.get(0) : ""; }

    String earlierText() {
        int start = currentReported ? 1 : 0;
        if (start == steps.size()) return "";
        StringBuilder text = new StringBuilder("Earlier objectives");
        for (int i = start; i < steps.size(); ++i) text.append("\n\u2022 ").append(steps.get(i));
        return text.toString();
    }

    private static String normalize(Object value) {
        if (!(value instanceof String)) return "";
        String raw = (String)value;
        if (raw.length() > 1024) return ""; // Native objective records are limited to 1024 bytes.
        StringBuilder out = new StringBuilder(raw.length());
        boolean gap = false;
        for (int i = 0; i < raw.length(); ++i) {
            char ch = raw.charAt(i);
            if (Character.isWhitespace(ch) || Character.isSpaceChar(ch)) {
                gap = out.length() > 0;
            } else if (ch != 0) {
                if (gap) out.append(' ');
                out.append(ch);
                gap = false;
            }
        }
        return out.toString();
    }
}
