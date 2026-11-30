# Android binary redistribution review

GR2port is GPL-2.0-or-later. The public alpha is intended to contain no game dump, game keys, saves or generated game code. The source of the port and its Android modifications is this repository at the APK build commit. The Android workflow records the pinned dependencies and applies the patches used in the build.

| Component | Source / license |
| --- | --- |
| GR2port and shadPS4-derived code | This repository; GPL-2.0-or-later. Submodule revisions are recorded by Git. |
| FEXCore | [FEX](https://github.com/FEX-Emu/FEX/tree/f2b679f6028ce1c38875233aecfcf5d3f8ebecec), MIT, with pinned submodules and the [Android patches](https://github.com/revvv991/uncharted-android/tree/aa151a51852be858e0a66e18a8c67c814c56fa97/android/scripts/port-arm64/patches). |
| Turnip | Mesa 26.2.5, [upstream source](https://gitlab.freedesktop.org/mesa/mesa/-/tree/mesa-26.2.5), with [Uncharted Android 0.3.8 build instructions and patches](https://github.com/revvv991/uncharted-android/tree/aa151a51852be858e0a66e18a8c67c814c56fa97/android/scripts/port-arm64). Driver binary comes from the hash-verified upstream APK; Mesa has MIT and other permissive notices. |
| libadrenotools and hooks | [libadrenotools](https://github.com/bylaws/libadrenotools/tree/8fae8ce254dfc1344527e05301e43f37dea2df80), BSD-2-Clause, with pinned submodules. |
| PS4 package extractor | [ps4-pkg-tools](https://github.com/xXJSONDeruloXx/ps4-pkg-tools/tree/45baedaa29b8da42b3c6fe912800d2fa4119834b), GPL-2.0-or-later, with pinned submodules and the repository's `android/patches/ps4-pkg-tool.patch`. |
| FFmpeg | [FFmpeg](https://github.com/FFmpeg/FFmpeg/tree/3a0867c2bfda4a4d4309ca1a8cbdc6175e67f587), LGPL-2.1-or-later configuration; statically linked. |
| OpenAL Soft | Pinned `externals/openal-soft` submodule, LGPL; statically linked on Android. |
| FDK AAC | Pinned `externals/aacdec/fdk-aac` submodule; Fraunhofer FDK AAC license with patent-related conditions. Statically linked by `CMakeLists.txt`. |
| GSR 2 | Qualcomm Innovation Center BSD-style notice in `android/app/gsr2-license.txt`. |
| Other libraries and fonts | Pinned `externals/` and `third_party/` sources and their license notices; Android NDK r30 toolchain notices. |

The release packaging path collects dependency notices from the checkout, the fetched dependency trees, the original Turnip distribution and the NDK. This supplements the existing GPL, extractor and GSR 2 notices in the APK.

## Outstanding release checks

- The FDK AAC license has additional patent-related and distribution conditions. It is generally considered incompatible with the GPL without an applicable exception. No FDK linking exception was found in this checkout. Resolve this before distributing a public release, for example by replacing the Android AAC implementation with a compatible decoder and verifying audio on hardware, or obtaining appropriate permission from the relevant copyright holders.
- Static LGPL dependencies require a compliant corresponding-source and relinking arrangement (or a valid alternative under the applicable license). Provide the exact buildable source, patches, scripts and any required relinkable materials with the release. A link to the root repository alone does not establish that obligation is met.
- The hash-verified upstream v0.3.8 APK contains `assets/licenses.txt`, including Mesa/Turnip notices. Verify that all compiled or embedded dependencies and launcher artwork have complete attribution. Verify that the source and patches match the actual driver binary. The source links above are the upstream declared build inputs.

Do not publish a signed alpha until these outstanding redistribution questions have been resolved. This review is an engineering inventory, not a legal opinion.
