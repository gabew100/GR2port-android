// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_flight_trail.h"

#include <cstdio>
#include <cstdlib>
#include <limits>

using namespace Gr2Port::PlayerControl::Detail;
#define CHECK(...) do { if (!(__VA_ARGS__)) { std::fprintf(stderr, "flight trail: line %d\n", __LINE__); std::abort(); } } while (0)

static constexpr FlightTrailRect Bounds{10, 20, 210, 120};
static constexpr FlightTrailScope Scope{1, 2, 3, 4, 5};

static FlightTrailFrame Draw(std::uint64_t projection, std::uint64_t time,
                            FlightTrailPoint player = {1, 2}, FlightTrailPoint projected = {3, 1}) {
    return {{1, 2, projection, time, true}, Scope, 1, player, projected, 2, 1};
}

static bool At(FlightTrailPoint p, double x, double y) {
    return std::abs(p[0] - x) < 1.e-8 && std::abs(p[1] - y) < 1.e-8;
}

int main() {
    const auto a = Draw(1, 1000);
    const auto b = Draw(2, 1100, {2, 5});
    const auto c = Draw(3, 1200, {3, 4});
    CompanionFlightTrail recorder(4);
    CHECK(!recorder.Capture());
    recorder.Observe(a);
    recorder.Observe(b);
    recorder.Observe(c);
    const auto snapshot = recorder.Capture(); CHECK(snapshot && snapshot->count == 3);
    const auto project = [&](FlightTrailRect clip = Bounds) {
        return ProjectFlightTrail(*snapshot, c.stamp, c.stamp, Scope, recorder.Epoch(), Bounds, clip, 1200);
    };
    // The two axes use the mapped bitmap's full width, with Y inverted and center untrimmed.
    auto visible = project();
    CHECK(visible.count == 2 && At(visible.dots[0], 130, 90) && At(visible.dots[1], 150, 30));
    visible = project({10, 50, 210, 120});
    CHECK(visible.count == 1 && At(visible.dots[0], 130, 90));
    CHECK(!project({10, 50, 130, 120}).count); // Clip's right edge is excluded.
    CHECK(!project({0, 120, 250, 140}).count); // A clip never extends the bitmap's draw bounds.
    CHECK(!project({0, 50, std::numeric_limits<double>::infinity(), 120}).count);

    // Pan and zoom change the current anchor, not the stored map coordinates. The old captured
    // snapshot stays correct even if presentation lags one draw.
    auto panned = Draw(4, 1300, c.player, {.5, 1.5});
    panned.zoom = 4;
    recorder.Observe(panned);
    const auto new_path = recorder.Capture(); CHECK(new_path && new_path->count == 3);
    visible = ProjectFlightTrail(*new_path, panned.stamp, panned.stamp, Scope, recorder.Epoch(), Bounds, Bounds, 1300);
    CHECK(visible.count == 1 && At(visible.dots[0], 50, 90));
    visible = ProjectFlightTrail(*snapshot, c.stamp, panned.stamp, Scope, recorder.Epoch(), Bounds, Bounds, 1300);
    CHECK(visible.count == 2 && At(visible.dots[0], 130, 90));

    // The immutable path cannot be attached to another image or to a stale/unverified context.
    for (int i = 0; i < 14; ++i) {
        auto displayed = c.stamp, current = panned.stamp;
        auto live = Scope;
        auto now = panned.stamp.produced_at_ms;
        auto epoch = recorder.Epoch();
        if (i == 0) ++displayed.projection;
        if (i == 1) ++displayed.produced_at_ms;
        if (i == 2) current.district = false;
        if (i == 3) ++current.page;
        if (i == 4) ++current.view;
        if (i == 5) current.projection = 1;
        if (i == 6) ++live.area;
        if (i == 7) ++live.scene;
        if (i == 8) ++live.gameplay;
        if (i == 9) ++live.controls;
        if (i == 10) live.basis = 0;
        if (i == 11) now = 1700; // Half-open freshness bound.
        if (i == 12) now = 1200; // The latest frame is in the future.
        if (i == 13) ++epoch;
        CHECK(!ProjectFlightTrail(*snapshot, displayed, current, live, epoch, Bounds, Bounds, now).count);
    }
    auto malformed = *snapshot;
    malformed.samples[1].time = 1300;
    CHECK(!ProjectFlightTrail(malformed, c.stamp, c.stamp, Scope, recorder.Epoch(), Bounds, Bounds, 1300).count);
    malformed = *snapshot;
    malformed.samples[1] = malformed.samples[0];
    CHECK(!ProjectFlightTrail(malformed, c.stamp, c.stamp, Scope, recorder.Epoch(), Bounds, Bounds, 1300).count);

    for (int i = 0; i < 15; ++i) {
        CompanionFlightTrail path(4);
        path.Observe(a); path.Observe(b); path.Observe(c);
        const auto old = path.Capture(); CHECK(old);
        auto bad = panned;
        if (i == 0) ++bad.scope.area; // A valid new area starts its own history.
        if (i == 1) ++bad.scope.scene;
        if (i == 2) ++bad.scope.gameplay;
        if (i == 3) ++bad.scope.controls;
        if (i == 4) ++bad.scope.basis;
        if (i == 5) ++bad.stamp.page;
        if (i == 6) ++bad.stamp.view;
        if (i == 7) bad.stamp.produced_at_ms = 1551; // Freshness gap.
        if (i == 8) bad.player[0] += 4.01; // Heuristic, not a guest teleport observation.
        if (i == 9) bad.scope.area = 0;
        if (i == 10) bad.surface = 5; // District quick menu is not a dedicated District view.
        if (i == 11) bad.player[0] = std::numeric_limits<double>::quiet_NaN();
        if (i == 12) bad.stamp.projection = 2; // Late obsolete frame must not seed the new trail.
        if (i == 13) bad.scale = 0;
        if (i == 14) bad.stamp.district = false;
        path.Observe(bad);
        CHECK(path.Epoch() != old->epoch);
        CHECK(!ProjectFlightTrail(*old, c.stamp, c.stamp, Scope, path.Epoch(), Bounds, Bounds, 1300).count);
        const auto recovered = path.Capture();
        if (i < 9) CHECK(recovered && recovered->count == 1);
        else {
            CHECK(!recovered);
            if (i != 12) {
                path.Observe(panned); // Invalid stamp cannot be rehabilitated by swapping its metadata.
                CHECK(!path.Capture());
            }
            path.Observe(Draw(5, 1400));
            CHECK(path.Capture() && path.Capture()->count == 1);
        }
    }

    recorder.Observe(panned); // An exact repeat of the same draw is idempotent.
    CHECK(recorder.Epoch() == snapshot->epoch);
    recorder.Retire();
    CHECK(!recorder.Capture() && recorder.Epoch() != snapshot->epoch);
    recorder.Observe(panned); // An old capture cannot revive an explicitly stopped session.
    CHECK(!recorder.Capture());
    recorder.Observe(Draw(5, 1400));
    CHECK(recorder.Capture() && recorder.Capture()->count == 1);
    auto unordered = Draw(6, 1399);
    recorder.Observe(unordered);
    CHECK(!recorder.Capture());
    CompanionFlightTrail uncalibrated(0);
    uncalibrated.Observe(a);
    CHECK(!uncalibrated.Capture());

    CompanionFlightTrail dense(4);
    for (unsigned i = 0; i < 25; ++i)
        dense.Observe(Draw(100 + i * 2, 1000 + i * 100, {1 + i * .01, 2}));
    const auto limited = dense.Capture();
    CHECK(limited && limited->count == CompanionFlightTrail::Capacity && limited->samples[0].time == 1100);

    CompanionFlightTrail sampled(4);
    sampled.Observe(Draw(1, 1000));
    for (unsigned i = 1; i < 26; ++i)
        sampled.Observe(Draw(1 + i, 1000 + i * 90, {1 + i * .01, 2}));
    const auto fading = sampled.Capture(); CHECK(fading && fading->count == 13);
    const auto stamp = fading->frame.stamp;
    CHECK(ProjectFlightTrail(*fading, stamp, stamp, Scope, sampled.Epoch(), Bounds, Bounds, 3499).count == 13);
    CHECK(ProjectFlightTrail(*fading, stamp, stamp, Scope, sampled.Epoch(), Bounds, Bounds, 3500).count == 12);
    sampled.Observe(Draw(27, 3500, {1.26, 2}));
    CHECK(sampled.Capture()->samples[0].time == 1180);

    std::puts("Companion flight trail geometry, bounds, age, and retirement tests passed");
}
