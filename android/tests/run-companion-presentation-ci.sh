#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail
cd -- "$(dirname -- "$0")"

: "${ANDROID_JAR:?Set ANDROID_JAR to an Android SDK platform jar}"
test -f "$ANDROID_JAR"
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT

maven=("${MAVEN_BIN:-mvn}" -B -C -ntp -f companion-presentation-deps.xml)
if [[ -n "${GR2_MAVEN_SETTINGS:-}" ]]; then
    maven+=(--settings "$GR2_MAVEN_SETTINGS")
fi
dep_plugin=org.apache.maven.plugins:maven-dependency-plugin:3.7.0
"${maven[@]}" "$dep_plugin:copy-dependencies" "-DoutputDirectory=$build/classpath"
mkdir "$build/android"
# API 33 is the suite default. Robolectric also uses API 35 to load resources.
for sdk in 13-robolectric-9030017-i7 15-robolectric-12650502-i7; do
    "${maven[@]}" "$dep_plugin:copy" \
        "-Dartifact=org.robolectric:android-all-instrumented:$sdk:jar" \
        "-DoutputDirectory=$build/android"
done
for archive in "$build"/classpath/*.aar; do
    (cd -- "$build" && jar --extract --file "$archive" classes.jar &&
        mv -- classes.jar "${archive%.aar}-classes.jar")
done
export ROBOLECTRIC_CLASSPATH
ROBOLECTRIC_CLASSPATH=$(find "$build/classpath" -name '*.jar' | LC_ALL=C sort | paste -sd: -)
# Prevent test execution from implicitly downloading another SDK or switching versions.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Drobolectric.offline=true -Drobolectric.dependency.dir=$build/android"
bash run-companion-presentation-tests.sh
bash run-companion-launcher-tests.sh
