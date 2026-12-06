// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

public final class CompanionUiStateTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) {
        check(CompanionUiState.clampTab(0, 4) == 0, "map selection");
        check(CompanionUiState.clampTab(3, 4) == 3, "camera selection");
        check(CompanionUiState.clampTab(-1, 4) == 0, "uninitialized tab falls back to map");
        check(CompanionUiState.clampTab(4, 4) == 0, "unknown tab falls back to map");
        check(CompanionUiState.isThorPanelMode(1240, 1080), "Thor native lower-screen mode");
        check(CompanionUiState.isThorPanelMode(1080, 1240), "orientation-independent lower-screen mode");
        check(!CompanionUiState.isThorPanelMode(1920, 1080), "external 1080p mode does not match");
        check(!CompanionUiState.isThorPanelMode(1240, 720), "both panel dimensions must match");

        check(CompanionUiState.missionToShow("ep04", "sm01", "ep05").equals("ep04"),
                "a waypoint cannot replace the active mission objective");
        check(CompanionUiState.missionToShow("", "sm01", "ep05").equals("sm01"),
                "tracked mission is the first fallback");
        check(CompanionUiState.missionToShow("", "", "ep05").equals("ep05"),
                "ready mission is the second fallback");
        check(CompanionUiState.missionToShow("", "", "").isEmpty(), "no mission");

        check(CompanionUiState.MissionFilter.ALL.includes("cm01"), "all includes challenges");
        check(CompanionUiState.MissionFilter.STORY.includes("eps20"), "story includes special episodes");
        check(CompanionUiState.MissionFilter.SIDE.includes("sm01"), "side mission category");
        check(!CompanionUiState.MissionFilter.SIDE.includes("ep04"), "side excludes story");
        check(CompanionUiState.MissionFilter.CHALLENGE.includes("cm01"), "challenge category");
        check(CompanionUiState.MissionFilter.OTHER.includes("dm01"), "standalone mission category");

        for (String id : new String[]{"ep00", "ep04", "eps05", "sm01", "cm03", "dm01"}) {
            check(CompanionUiState.canonicalMissionId(id).equals(id), "exact native ID: " + id);
            check(CompanionUiState.journalMissionId(id).equals(id), "exact journal ID: " + id);
        }
        check(CompanionUiState.journalMissionId("ep04_a").equals("ep04"), "story start stage");
        check(CompanionUiState.journalMissionId("ep04_00200m").equals("ep04"), "movie stage");
        check(CompanionUiState.journalMissionId("ep27_00400s").equals("ep27"), "credits stage");
        check(CompanionUiState.journalMissionId("eps05_00100m").equals("eps05"),
                "special episode stage retains its own identity");
        check(CompanionUiState.canonicalMissionId("eps05_00100m").isEmpty(),
                "stage names must not reach the native waypoint API");
        check(CompanionUiState.alternateMissionTitleId("eps05").equals("ep05"),
                "special episodes can borrow a title without changing waypoint identity");
        check(CompanionUiState.alternateMissionTitleId("ep05").isEmpty(),
                "regular episode titles have no alternate ID");
        for (String invalid : new String[]{null, "EP04", "ep4", "ep004", "ep04foo", "ep04_a_more",
                "eps05_00100z", "sm01_a", "cm03_a", "dlc01", "ep04 ", "ep\u0660\u0664"}) {
            check(CompanionUiState.canonicalMissionId(invalid).isEmpty(), "reject native ID: " + invalid);
            check(CompanionUiState.journalMissionId(invalid).isEmpty(), "reject journal ID: " + invalid);
        }

        long timeout = CompanionUiState.MAP_INPUT_MS;
        check(!CompanionUiState.freshFrame(0, 100, timeout), "missing frame");
        check(!CompanionUiState.freshFrame(201, 200, timeout), "future frame is invalid");
        check(CompanionUiState.freshFrame(200, 200, timeout), "new frame");
        check(CompanionUiState.freshFrame(200, 200 + timeout - 1, timeout), "last live instant");
        check(!CompanionUiState.freshFrame(200, 200 + timeout, timeout), "stale frame");

        check(CompanionUiState.visiblePoint(0, 0, 100, 80, 0), "uncropped origin");
        check(CompanionUiState.visiblePoint(99.9f, 79.9f, 100, 80, 10), "inside visible edge");
        check(CompanionUiState.visiblePoint(50, 10, 100, 80, 10), "first visible row");
        check(!CompanionUiState.visiblePoint(50, 9.9f, 100, 80, 10), "clipped off map header");
        check(!CompanionUiState.visiblePoint(-1, 15, 100, 80, 10), "left edge");
        check(!CompanionUiState.visiblePoint(100, 15, 100, 80, 10), "right edge");
        check(!CompanionUiState.visiblePoint(50, 80, 100, 80, 10), "bottom edge");
        check(!CompanionUiState.visiblePoint(Float.NaN, 15, 100, 80, 10), "invalid coordinate");
        System.out.printf("%d Companion UI state checks passed%n", checks);
    }
}
