#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail

if (( $# > 0 )); then
    fixture=$(cd -- "$(dirname -- "$1")" && pwd)/$(basename -- "$1")
    set -- "$fixture"
fi
cd -- "$(dirname -- "$0")/../.."
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
javac --release 11 -d "$build" \
    android/app/java/org/gr2port/android/SaveTransfer.java \
    android/tests/SaveTransferTest.java
java -cp "$build" org.gr2port.android.SaveTransferTest "$@"
