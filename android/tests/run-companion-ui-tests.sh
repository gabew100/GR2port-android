#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail
cd -- "$(dirname -- "$0")/../.."
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
javac --release 11 -d "$build" \
    android/app/java/org/gr2port/android/CompanionUiState.java \
    android/app/java/org/gr2port/android/CompanionDisplayRoute.java \
    android/tests/CompanionDisplayRouteTest.java \
    android/app/java/org/gr2port/android/CompanionNavOwnership.java \
    android/tests/CompanionUiStateTest.java \
    android/tests/CompanionNavOwnershipTest.java
java -cp "$build" org.gr2port.android.CompanionUiStateTest
java -cp "$build" org.gr2port.android.CompanionNavOwnershipTest
java -cp "$build" org.gr2port.android.CompanionDisplayRouteTest
