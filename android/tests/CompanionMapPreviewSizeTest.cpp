// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_map_preview_size.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <limits>

using Gr2Port::CompanionMapPreview::ChooseExtent;
using Gr2Port::CompanionMapPreview::Extent;

constexpr bool Is(Extent e, std::uint32_t w, std::uint32_t h) {
    return e.width == w && e.height == h;
}

constexpr Extent hd{1920, 1080};
constexpr auto imax = std::numeric_limits<std::int32_t>::max();
constexpr auto umax = std::numeric_limits<std::uint32_t>::max();
static_assert(Is(ChooseExtent(hd, 800, 450, false), 800, 450));
static_assert(Is(ChooseExtent(hd, 800, 450, true), 976, 549)); // Full district bitmap, incl. trim.
static_assert(Is(ChooseExtent(hd, 640, 1000, false), 800, 450)); // Width budget = 125%.
static_assert(Is(ChooseExtent(hd, 640, 1000, true), 800, 450));
static_assert(Is(ChooseExtent(hd, 4000, 2000, true), 1280, 720));
static_assert(Is(ChooseExtent(hd, 0, 450, false), 1280, 720));
static_assert(Is(ChooseExtent({10001, 15007}, 12, -1, true), 1280, 1920));
static_assert(Is(ChooseExtent({400, 300}, 1000, 600, false), 400, 300));
static_assert(Is(ChooseExtent({0, 8}, 1000, 600, false), 0, 0));
static_assert(Is(ChooseExtent({8, 0}, 0, 0, true), 0, 0));
static_assert(Is(ChooseExtent(hd, 10, 900, false), 13, 8)); // 12.5 x 7.03125.
static_assert(Is(ChooseExtent({1000, 500}, 1000, 41, true), 100, 50)); // Exact district crop boundary.
static_assert(Is(ChooseExtent({17, 4000}, 1, 100000, false), 2, 295)); // Don't derive height from rounded width.
static_assert(Is(ChooseExtent({1, umax}, 1, 1, false), 1, 1));
static_assert(Is(ChooseExtent({1, umax}, 1, 1, true), 1, 2));
static_assert(Is(ChooseExtent({1, umax}, 1, 0, false), 1, umax));
static_assert(Is(ChooseExtent({umax, 1}, 1, imax, false), 2, 1));
static_assert(Is(ChooseExtent({umax, 1}, imax, imax, true), 1280, 1));
static_assert(Is(ChooseExtent({umax, umax}, imax, imax, true), 1280, 1280));
static_assert(Is(ChooseExtent({1, umax}, imax, imax, true), 1,
                 static_cast<std::uint32_t>((std::uint64_t{imax} * 50 + 40) / 41)));

int main() {
    // Independent floating-point reference for NativeMapView.fitFrame at both extremes
    // and ordinary display sizes. Each dimension must cover the continuous target,
    // miss by less than one quantization pixel, and stay within the old/source cap.
    std::uint32_t seed = 0x2812abU;
    auto next = [&]() { return seed = seed * 1664525U + 1013904223U; };
    for (unsigned i = 0; i < 8192; ++i) {
        const auto dim = [&](bool large) { return large ? (next() | 1U) : 1 + next() % 8192; };
        Extent s{dim((i & 1) != 0), dim((i & 2) != 0)};
        const auto vw = static_cast<std::int32_t>(dim((i & 4) != 0) % imax + 1);
        const auto vh = static_cast<std::int32_t>(dim((i & 8) != 0) % imax + 1);
        const auto cap_w = std::min(s.width, 1280U);
        const auto cap_h = std::max<std::uint64_t>(1, std::uint64_t{s.height} * cap_w / s.width);
        for (bool crop : {false, true}) {
            const double scale = std::min(1.25 * vw / s.width, vh / (s.height * (crop ? .82 : 1.)));
            const auto actual = ChooseExtent(s, vw, vh, crop);
            const auto covered = [&](std::uint32_t value, std::uint32_t src, std::uint64_t cap) {
                const double expected = std::min(scale * src, static_cast<double>(cap));
                return value > 0 && value <= src && value <= cap && value >= expected - 1e-6 &&
                       value <= std::ceil(expected + 1e-6);
            };
            if (!covered(actual.width, s.width, cap_w) || !covered(actual.height, s.height, cap_h)) {
                std::fprintf(stderr, "FIT invariant failed at sample %u (crop %d)\n", i, int(crop));
                return 1;
            }
        }
    }
    std::puts("Map preview sizing passed: world/district, caps, invalid/extreme inputs and 16384 FIT comparisons.");
}
