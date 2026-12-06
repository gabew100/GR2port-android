#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail
cd -- "$(dirname -- "$0")/../.."
: "${ANDROID_JAR:?Set ANDROID_JAR to an Android SDK platform jar}"
: "${ROBOLECTRIC_CLASSPATH:?Set ROBOLECTRIC_CLASSPATH to the pinned Android test dependencies}"
sdl="${SDL_JAVA_DIR:-externals/sdl3/android-project/app/src/main/java}"
test -f "$ANDROID_JAR"
test -f "$sdl/org/libsdl/app/SDLActivity.java"
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
mapfile -d '' -t sources < <(find android/app/java "$sdl" -type f -name '*.java' -print0)
javac -encoding UTF-8 -cp "$ANDROID_JAR:$ROBOLECTRIC_CLASSPATH" -d "$build" \
    "${sources[@]}" android/tests/CompanionLauncherDiscoveryTest.java \
    android/tests/SaveTransferTest.java android/tests/SaveTransferLauncherTest.java
java -cp "$build:$ROBOLECTRIC_CLASSPATH:$ANDROID_JAR" \
    org.junit.runner.JUnitCore org.gr2port.android.CompanionLauncherDiscoveryTest \
    org.gr2port.android.SaveTransferLauncherTest
