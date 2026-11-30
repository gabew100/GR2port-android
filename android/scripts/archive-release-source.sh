#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 GR2port Android contributors
# SPDX-License-Identifier: GPL-2.0-or-later

set -euo pipefail
cd -- "$(dirname -- "$0")/../.."

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
archive_root=gr2port-android-source
mkdir -p -- "$work/$archive_root/dependencies"

copy_tracked() {
    local source=$1 destination=$work/$archive_root/$2
    shift 2
    mkdir -p -- "$destination"
    git -C "$source" ls-files -z --recurse-submodules -- . "$@" |
        tar -C "$source" --null --no-recursion -T - -cf - |
        tar -C "$destination" -xf -
}

copy_tracked . . ':!docs/screenshots' ':!documents/Screenshots' ':!externals/aacdec/fdk-aac' \
    ':!src/resources/gr2port.png' ':!src/resources/launcher/logo.png'
copy_tracked out/ffmpeg-source dependencies/ffmpeg
copy_tracked out/fex-source dependencies/fex
copy_tracked out/adrenotools-source dependencies/libadrenotools
copy_tracked out/ps4-pkg-tools dependencies/ps4-pkg-tools
reference_scripts=android/scripts/port-arm64
reference=out/uncharted-source
mkdir -p -- "$work/$archive_root/dependencies/uncharted-android/$reference_scripts"
git -C "$reference" ls-files -z -- LICENSE LICENSES "$reference_scripts/build_turnip_android.sh" \
    "$reference_scripts/patches/README.md" "$reference_scripts/patches/fex-*.patch" \
    "$reference_scripts/patches/mesa-*.patch" |
    tar -C "$reference" --null --no-recursion -T - -cf - |
    tar -C "$work/$archive_root/dependencies/uncharted-android" -xf -
tar -C "$work/$archive_root/dependencies" -xf out/mesa-26.2.5.tar.xz

git -C out/fex-source rev-parse HEAD > "$work/$archive_root/dependencies/fex/.source-revision"
git -C "$reference" rev-parse HEAD > "$work/$archive_root/dependencies/uncharted-android/.source-revision"
for source in . out/{ffmpeg-source,fex-source,adrenotools-source,ps4-pkg-tools,uncharted-source}; do
    printf '%s %s\n' "$source" "$(git -C "$source" rev-parse HEAD)"
    git -C "$source" submodule status --recursive
done > "$work/$archive_root/SOURCE-REVISIONS.txt"

tar -C "$work" -cf - "$archive_root" | gzip -n > out/artifacts/gr2port-android-source.tar.gz
