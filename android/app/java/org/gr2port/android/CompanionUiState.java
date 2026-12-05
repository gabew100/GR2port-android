// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

final class CompanionUiState {
    // Keep a last frame briefly through a transition, but never act on an old image.
    static final long MAP_INPUT_MS = 500;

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

    static boolean freshFrame(long frameTime, long now, long lifetime) {
        return frameTime > 0 && now >= frameTime && now - frameTime < lifetime;
    }

    static boolean visiblePoint(float x, float y, int width, int height, float cropTop) {
        return x >= 0 && x < width && y >= Math.max(0, cropTop) && y < height;
    }
}
