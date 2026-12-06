#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later
set -eo pipefail
cd -- "$(dirname -- "$0")/../.."
if [[ -z "$ANDROID_JAR" || -z "$ROBOLECTRIC_CLASSPATH" ]]; then
    echo "Set ANDROID_JAR and ROBOLECTRIC_CLASSPATH (Robolectric 4.14.1 and JUnit 4)." >&2
    exit 2
fi
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
javac -encoding UTF-8 -cp "$ANDROID_JAR:$ROBOLECTRIC_CLASSPATH" -d "$build" \
    android/app/java/org/gr2port/android/LauncherLanguage.java \
    android/app/java/org/gr2port/android/CompanionTabText.java \
    android/tests/CompanionTabTextTest.java \
    android/app/java/org/gr2port/android/CompanionPresentation.java \
    android/app/java/org/gr2port/android/CompanionViewState.java \
    android/app/java/org/gr2port/android/CompanionMarkerInspector.java \
    android/app/java/org/gr2port/android/CompanionObjectiveHistory.java \
    android/app/java/org/gr2port/android/CompanionCompositionPreview.java \
    android/app/java/org/gr2port/android/CompanionMissionSearch.java \
    android/app/java/org/gr2port/android/CompanionUiState.java \
    android/app/java/org/gr2port/android/CompanionSavedPhotos.java \
    android/app/java/org/gr2port/android/CompanionPhotoExportSource.java \
    android/app/java/org/gr2port/android/CompanionPhotoExportFlow.java \
    android/app/java/org/gr2port/android/CompanionPhotoCatalog.java \
    android/app/java/org/gr2port/android/CompanionTalismanComparison.java \
    android/app/java/org/gr2port/android/CompanionTalismanInventory.java \
    android/tests/CompanionIterationTest.java \
    android/tests/CompanionSavedPhotosTest.java \
    android/tests/CompanionPhotoExportSourceTest.java \
    android/tests/CompanionPhotoExportFlowTest.java \
    android/tests/CompanionPhotoCatalogTest.java \
    android/tests/CompanionTalismanInventoryTest.java \
    android/tests/CompanionPhotoReviewTest.java \
    android/tests/CompanionTalismanComparisonTest.java \
    android/tests/CompanionTalismanComparisonUiTest.java \
    android/tests/CompanionTalismanLoadoutTest.java \
    android/tests/CompanionViewStateTest.java \
    android/tests/CompanionAssetSchedulingTest.java \
    android/tests/CompanionCompositionGuidesTest.java \
    android/tests/CompanionBackgroundIdleTest.java \
    android/tests/CompanionUpgradePlanTest.java \
    android/tests/CompanionMarkerInspectorTest.java \
    android/tests/CompanionMapAccessibilityTest.java \
    android/tests/CompanionInspectorWaypointTest.java \
    android/tests/CompanionObjectiveHistoryTest.java \
    android/tests/CompanionCameraCadenceTest.java \
    android/tests/CompanionCameraFeedStatusTest.java \
    android/tests/CompanionExpandedCameraTest.java \
    android/tests/CompanionCleanMapTest.java \
    android/tests/CompanionPanelReachabilityTest.java \
    android/tests/CompanionGearProgressTest.java \
    android/tests/CompanionGearSampleStatusTest.java \
    android/tests/CompanionCameraActionFeedbackTest.java \
    android/tests/CompanionMissionSearchTest.java \
    android/tests/CompanionMissionDetailsTest.java \
    android/tests/CompanionMissionSummaryStatusTest.java \
    android/tests/CompanionMissionScrollAnchorTest.java \
    android/tests/CompanionMapStatusTest.java \
    android/tests/CompanionMapSourceAgeTest.java \
    android/tests/CompanionInventoryPresentationTest.java
# Robolectric's ParcelFileDescriptor shadow creates the synthetic provider descriptor via reflection.
java --add-opens=java.base/java.io=ALL-UNNAMED -cp "$build:$ROBOLECTRIC_CLASSPATH:$ANDROID_JAR" \
    org.junit.runner.JUnitCore org.gr2port.android.CompanionTabTextTest \
    org.gr2port.android.CompanionIterationTest \
    org.gr2port.android.CompanionSavedPhotosTest org.gr2port.android.CompanionPhotoExportSourceTest \
    org.gr2port.android.CompanionPhotoExportFlowTest \
    org.gr2port.android.CompanionTalismanInventoryTest \
    org.gr2port.android.CompanionPhotoReviewTest org.gr2port.android.CompanionPhotoCatalogTest \
    org.gr2port.android.CompanionInventoryPresentationTest \
    org.gr2port.android.CompanionViewStateTest org.gr2port.android.CompanionTalismanComparisonTest \
    org.gr2port.android.CompanionTalismanLoadoutTest \
    org.gr2port.android.CompanionMissionScrollAnchorTest \
    org.gr2port.android.CompanionTalismanComparisonUiTest org.gr2port.android.CompanionAssetSchedulingTest \
    org.gr2port.android.CompanionCompositionGuidesTest org.gr2port.android.CompanionBackgroundIdleTest \
    org.gr2port.android.CompanionUpgradePlanTest org.gr2port.android.CompanionMarkerInspectorTest \
    org.gr2port.android.CompanionMapAccessibilityTest \
    org.gr2port.android.CompanionInspectorWaypointTest \
    org.gr2port.android.CompanionObjectiveHistoryTest org.gr2port.android.CompanionCameraCadenceTest \
    org.gr2port.android.CompanionCameraFeedStatusTest \
    org.gr2port.android.CompanionExpandedCameraTest \
    org.gr2port.android.CompanionCleanMapTest org.gr2port.android.CompanionGearProgressTest \
    org.gr2port.android.CompanionGearSampleStatusTest \
    org.gr2port.android.CompanionPanelReachabilityTest \
    org.gr2port.android.CompanionCameraActionFeedbackTest org.gr2port.android.CompanionMissionSearchTest \
    org.gr2port.android.CompanionMissionDetailsTest \
    org.gr2port.android.CompanionMissionSummaryStatusTest \
    org.gr2port.android.CompanionMapStatusTest org.gr2port.android.CompanionMapSourceAgeTest
