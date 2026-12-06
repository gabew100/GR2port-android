// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_pinch_anchor.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <limits>

using Anchor = Gr2Port::PlayerControl::Detail::DistrictPinchAnchor;
using Point = Anchor::Point;

static void Require(bool check, int line) {
    if (!check) {
        std::fprintf(stderr, "District pinch anchor check failed at line %d\n", line);
        std::exit(1);
    }
}
#define CHECK(...) Require(static_cast<bool>((__VA_ARGS__)), __LINE__)
static bool Near(float got, float wanted) { return std::abs(got - wanted) < 1e-5f; }

int main() {
    constexpr Point start{3.f, 1.f}, focus{.2f, -.1f}, limits{50.f, 50.f};
    const auto anchor = Anchor::Pin(start, focus, 1.f, 2.f); // u0=10
    CHECK(anchor);
    const auto zoomed = anchor->Solve(focus, 2.f, 2.f, limits); // u1=5
    CHECK(zoomed && Near(zoomed->pan.x, 2.f) && Near(zoomed->pan.y, .5f));
    CHECK(!zoomed->clamped_x && !zoomed->clamped_y);
    const auto drift = anchor->Solve({.3f, .1f}, 2.f, 2.f, limits);
    CHECK(drift && Near(drift->pan.x, 2.5f) && Near(drift->pan.y, -.5f));
    const auto drag = anchor->Solve({.3f, .1f}, 1.f, 2.f, limits);
    CHECK(drag && Near(drag->pan.x, 4.f) && Near(drag->pan.y, -1.f));
    const auto scaled = anchor->Solve(focus, 1.f, 4.f, limits);
    CHECK(scaled && scaled->pan.x == zoomed->pan.x && scaled->pan.y == zoomed->pan.y);

    const auto centered = Anchor::Pin(start, {0, 0}, 1.f, 2.f);
    CHECK(centered);
    for (float zoom : {.25f, 1.f, 2.f, 4.f}) {
        const auto p = centered->Solve({0, 0}, zoom, 2.f, limits);
        CHECK(p && p->pan.x == start.x && p->pan.y == start.y);
    }
    const auto x_edge = anchor->Solve(focus, 2.f, 2.f, {1.5f, 4.f});
    CHECK(x_edge && x_edge->clamped_x && !x_edge->clamped_y);
    CHECK(x_edge->pan.x == 1.5f && Near(x_edge->pan.y, .5f));
    const auto y_edge = anchor->Solve({.3f, .1f}, 2.f, 2.f, {50.f, .25f});
    CHECK(y_edge && !y_edge->clamped_x && y_edge->clamped_y);
    CHECK(Near(y_edge->pan.x, 2.5f) && y_edge->pan.y == -.25f);
    const auto locked = anchor->Solve(focus, 2.f, 2.f, {0.f, 0.f});
    CHECK(locked && locked->clamped_x && locked->clamped_y && locked->pan.x == 0 && locked->pan.y == 0);
    for (int i = 1; i <= 500; ++i) {
        const auto sample = anchor->Solve({-.3f, .2f}, 1.f + i * .001f, 2.f, {.1f, .1f});
        CHECK(sample && sample->clamped_x && sample->clamped_y);
    }
    const auto back = anchor->Solve(focus, 1.f, 2.f, limits);
    CHECK(back && back->pan.x == start.x && back->pan.y == start.y);

    constexpr float nan = std::numeric_limits<float>::quiet_NaN();
    constexpr float inf = std::numeric_limits<float>::infinity();
    constexpr float big = std::numeric_limits<float>::max(), tiny = std::numeric_limits<float>::min();
    for (float bad : {0.f, -1.f, nan, inf}) {
        CHECK(!Anchor::Pin(start, focus, bad, 1.f) && !Anchor::Pin(start, focus, 1.f, bad));
        CHECK(!anchor->Solve(focus, bad, 1.f, limits) && !anchor->Solve(focus, 1.f, bad, limits));
    }
    for (Point bad : {Point{inf, 0}, Point{0, nan}}) {
        CHECK(!Anchor::Pin(bad, focus, 1.f, 2.f) && !Anchor::Pin(start, bad, 1.f, 2.f));
        CHECK(!anchor->Solve(bad, 1.f, 2.f, limits) && !anchor->Solve(focus, 1.f, 2.f, bad));
    }
    CHECK(!anchor->Solve(focus, 1.f, 2.f, {-1, 1}) && !anchor->Solve(focus, 1.f, 2.f, {1, -1}));
    CHECK(!anchor->Solve(focus, big, big, limits) && !anchor->Solve(focus, tiny, tiny, limits));
    CHECK(!anchor->Solve(focus, tiny, 1.f, limits)); // inverse does not fit a float
    const auto extreme = Anchor::Pin(start, {big, big}, 1.f, 2.f);
    CHECK(extreme);
    const auto identity = extreme->Solve({big, big}, 1.f, 2.f, limits);
    CHECK(identity && identity->pan.x == start.x && identity->pan.y == start.y);
    const auto saturated = extreme->Solve({-big, -big}, 2.f, 2.f, limits);
    CHECK(saturated && saturated->clamped_x && saturated->clamped_y);
    CHECK(saturated->pan.x == -limits.x && saturated->pan.y == limits.y);
    std::puts("District pinch anchor tests passed");
}
