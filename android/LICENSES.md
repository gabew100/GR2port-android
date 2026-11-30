# Android binary redistribution review

GR2port is GPL-2.0-or-later. The public alpha is intended to contain no game dump, game keys, saves or generated game code. The source of the port and its Android modifications is this repository at the APK build commit. The Android workflow records the pinned dependencies and applies the patches used in the build.

| Component | Source / license |
| --- | --- |
| GR2port and shadPS4-derived code | This repository; GPL-2.0-or-later. Submodule revisions are recorded by Git. |
| FEXCore | [FEX](https://github.com/FEX-Emu/FEX/tree/f2b679f6028ce1c38875233aecfcf5d3f8ebecec), MIT, with pinned submodules and the [Android patches](https://github.com/revvv991/uncharted-android/tree/aa151a51852be858e0a66e18a8c67c814c56fa97/android/scripts/port-arm64/patches). |
| Turnip | Mesa 26.2.5, [upstream source](https://gitlab.freedesktop.org/mesa/mesa/-/tree/mesa-26.2.5), with [Uncharted Android 0.3.8 build instructions and patches](https://github.com/revvv991/uncharted-android/tree/aa151a51852be858e0a66e18a8c67c814c56fa97/android/scripts/port-arm64). Driver binary comes from the hash-verified upstream APK; Mesa has MIT and other permissive notices. |
| libadrenotools and hooks | [libadrenotools](https://github.com/bylaws/libadrenotools/tree/8fae8ce254dfc1344527e05301e43f37dea2df80), BSD-2-Clause, with pinned submodules. |
| PS4 package extractor | [ps4-pkg-tools](https://github.com/xXJSONDeruloXx/ps4-pkg-tools/tree/45baedaa29b8da42b3c6fe912800d2fa4119834b), GPL-2.0-or-later, with pinned submodules and the repository's `android/patches/ps4-pkg-tool.patch`. |
| FFmpeg | [FFmpeg 7.1.5](https://github.com/FFmpeg/FFmpeg/tree/3a0867c2bfda4a4d4309ca1a8cbdc6175e67f587), LGPL-2.1-or-later configuration. Android ships shared libraries and uses the native FFmpeg AAC decoder with the included AJM patch. |
| OpenAL Soft | LGPL-2.0-or-later at the `externals/openal-soft` gitlink. Android ships `libopenal.so`. |
| GSR 2 | Qualcomm Innovation Center BSD-style notice in `android/app/gsr2-license.txt`. |
| Other libraries and fonts | Pinned `externals/` and `third_party/` sources and their license notices; Android NDK r30 toolchain notices. |

The APK's `assets/licenses/` directory contains the dependency notices, including `REUSE.toml` attribution for embedded fonts and shadPS4 icons and trophy sounds, the original Turnip notices, and Android NDK toolchain notices. The alpha APK uses the Android system launcher icon. It omits the desktop Gravity Rush 2 artwork. The Android build excludes FDK AAC.

## Corresponding source

Download `gr2port-android-source.tar.gz` alongside the APK. `SOURCE-REVISIONS.txt` records the build commit and dependency revisions. The archive contains the Android port, populated submodules, the patched FFmpeg, FEXCore and extractor trees, and the pinned libadrenotools tree. It includes the upstream Mesa 26.2.5 source and the Turnip build script and Mesa patches from Uncharted Android v0.3.8. That project's APK supplies the hash-pinned driver. The release build verifies the driver against that distribution. A byte-for-byte rebuild of the driver from the declared inputs has not been verified.

## Rebuild or replace the media libraries

The APK loads FFmpeg and OpenAL Soft from separate `.so` files. You may modify those libraries, install a build with your modified versions, and reverse engineer the APK to debug those changes. Build replacements for Android ARM64 at API 33, preserving their exported ABI and unversioned SONAMEs. Use [the Android build instructions](README.md#build-from-the-release-source-archive) to rebuild and package the app with your libraries, or replace the matching files in `lib/arm64-v8a/` using a ZIP tool with compression disabled. Align the modified APK with `zipalign -P 16 -f 4` and sign it with `apksigner` and your own key. Android requires a matching signature to update an existing installation. Back up your saves before uninstalling to switch keys.
