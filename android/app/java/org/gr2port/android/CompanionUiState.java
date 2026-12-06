// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CompanionUiState {
    // Keep a last frame briefly through a transition, but never act on an old image.
    static final long MAP_INPUT_MS = 500;

    static boolean isThorPanelMode(int width, int height) {
        return Math.max(width, height) == 1240 && Math.min(width, height) == 1080;
    }
    // The native marker registry and RequestMissionWaypoint use exact two-digit IDs.
    private static final Pattern MISSION_ID = Pattern.compile("(?:eps|ep|sm|cm|dm)[0-9]{2}");
    // Story seeds use _a for an episode start and _NNNNNm/_NNNNNs for scripted stages.
    private static final Pattern STORY_STAGE = Pattern.compile("((?:eps|ep)[0-9]{2})_(?:a|[0-9]{5}[ms])");

    enum MissionFilter {
        ALL("All"), STORY("Story"), SIDE("Side"), CHALLENGE("Challenges"), OTHER("Other");

        final String label;
        MissionFilter(String label) {
            this.label = label;
        }

        boolean includes(String mission) {
            return this == ALL || this == category(mission);
        }

        static MissionFilter category(String mission) {
            if (mission.startsWith("ep")) return STORY;
            if (mission.startsWith("sm")) return SIDE;
            if (mission.startsWith("cm")) return CHALLENGE;
            return OTHER;
        }
    }

    private CompanionUiState() { }

    static int clampTab(int selection, int count) {
        return selection >= 0 && selection < count ? selection : 0;
    }

    static String missionToShow(String current, String tracked, String ready) {
        if (!current.isEmpty()) return current;
        return !tracked.isEmpty() ? tracked : ready;
    }

    static String canonicalMissionId(String value) {
        return value != null && MISSION_ID.matcher(value).matches() ? value : "";
    }

    static String journalMissionId(String value) {
        String exact = canonicalMissionId(value);
        if (!exact.isEmpty() || value == null) return exact;
        Matcher stage = STORY_STAGE.matcher(value);
        return stage.matches() ? stage.group(1) : "";
    }

    static String alternateMissionTitleId(String id) {
        return canonicalMissionId(id).startsWith("eps") ? "ep" + id.substring(3) : "";
    }

    static boolean freshFrame(long frameTime, long now, long lifetime) {
        return frameTime > 0 && now >= frameTime && now - frameTime < lifetime;
    }

    static boolean visiblePoint(float x, float y, int width, int height, float cropTop) {
        return x >= 0 && x < width && y >= Math.max(0, cropTop) && y < height;
    }
}
