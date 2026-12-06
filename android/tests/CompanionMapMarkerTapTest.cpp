// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_projected_markers.h"

#include <cassert>
#include <limits>

using namespace Gr2Port::PlayerControl;
using namespace Gr2Port::PlayerControl::Detail;

int main() {
    constexpr MapMarkerIdentity target{2, 3}, other{2, 4}, closer_now{9, 5};
    constexpr LiveMapMarker visible{true, target}, another{true, other}, absent{true, {}},
        unreadable{false, {}};
    constexpr std::array<float, 2> touch{0.f, 0.f};
    const ProjectedMapMarker unique[] = {{target, {.01f, .025f}}, {other, {.4f, .4f}}};
    const LiveMapMarker stable[] = {absent, another, visible};
    const auto exercise = [&](bool complete, std::span<const ProjectedMapMarker> projected,
                              std::span<const LiveMapMarker> live, MapMarkerTapResult expected,
                              int live_checks, int set_calls, bool setter_ok = true,
                              std::array<float, 2> at = {0.f, 0.f}, float hit_radius = .05f) {
        int checked = 0, called = 0;
        MapMarkerIdentity previous{45, 67}, waypoint = previous;
        const auto actual = ApplyDisplayedMapMarkerTap(
            complete, projected, at, hit_radius,
            [&](MapMarkerIdentity identity) {
                ++checked;
                assert(identity == target);
                return HasUniqueLiveMapMarker(live.size(), identity,
                                              [&](std::size_t i) { return live[i]; });
            },
            [&](MapMarkerIdentity identity) {
                ++called;
                assert(identity == target);
                if (setter_ok) waypoint = identity;
                return setter_ok;
            });
        assert(actual == expected && checked == live_checks && called == set_calls);
        assert(waypoint == (expected == MapMarkerTapResult::Applied ? target : previous));
    };
    using Result = MapMarkerTapResult;
    exercise(true, unique, stable, Result::Applied, 1, 1);
    exercise(true, unique, stable, Result::Unavailable, 1, 1, false);
    exercise(true, unique, stable, Result::Miss, 0, 0, true, {.3f, -.25f});
    exercise(true, {}, {}, Result::Miss, 0, 0);
    exercise(false, unique, stable, Result::Unavailable, 0, 0);
    exercise(true, unique, stable, Result::Unavailable, 0, 0, true, touch, 0.f);
    exercise(true, unique, stable, Result::Unavailable, 0, 0, true,
             {std::numeric_limits<float>::quiet_NaN(), 0.f});

    const ProjectedMapMarker offset_hit[] = {{target, {.001f, .06f}}};
    exercise(true, offset_hit, stable, Result::Applied, 1, 1); // Preserve icon offset.
    const ProjectedMapMarker remote_duplicate[] = {
        {target, {.01f, 0.f}}, {other, {.02f, 0.f}}, {target, {.4f, .4f}}};
    exercise(true, remote_duplicate, stable, Result::Unavailable, 0, 0);
    const ProjectedMapMarker unrelated[] = {
        {other, {.2f, .2f}}, {target, {.01f, 0.f}}, {other, {.4f, .4f}}};
    const LiveMapMarker unrelated_live[] = {another, visible, another, absent};
    exercise(true, unrelated, unrelated_live, Result::Applied, 1, 1);

    const ProjectedMapMarker tie[] = {{target, {.01f, 0.f}}, {other, {-.01f, 0.f}}};
    exercise(true, tie, stable, Result::Unavailable, 0, 0);
    const ProjectedMapMarker resolved_tie[] = {
        {other, {.02f, 0.f}}, {closer_now, {-.02f, 0.f}}, {target, {0.f, 0.f}}};
    exercise(true, resolved_tie, stable, Result::Applied, 1, 1);
    const ProjectedMapMarker corrupt[] = {
        {target, {.01f, 0.f}}, {other, {.5f, std::numeric_limits<float>::infinity()}}};
    exercise(true, corrupt, stable, Result::Unavailable, 0, 0);

    const LiveMapMarker live_duplicate[] = {visible, absent, another, visible};
    exercise(true, unique, live_duplicate, Result::Unavailable, 1, 0);
    const LiveMapMarker partial[] = {visible, absent, another, unreadable};
    exercise(true, unique, partial, Result::Unavailable, 1, 0);
    const LiveMapMarker moved_away[] = {{true, closer_now}, absent, another};
    exercise(true, unique, moved_away, Result::Unavailable, 1, 0);

    std::array<ProjectedMapMarker, ProjectedMarkerSourceLimit + 1> limit{};
    for (std::size_t i = 0; i < limit.size(); ++i)
        limit[i] = {{50, static_cast<std::uint32_t>(i)}, {.3f, .3f}};
    limit.front() = {target, {0.f, 0.f}};
    exercise(true, limit, stable, Result::Unavailable, 0, 0);
    auto bounded = std::span{limit}.first(ProjectedMarkerSourceLimit);
    exercise(true, bounded, stable, Result::Applied, 1, 1);
    bounded.back() = {target, {.3f, .3f}};
    exercise(true, bounded, stable, Result::Unavailable, 0, 0);

    std::array<LiveMapMarker, ProjectedMarkerSourceLimit + 1> live_limit;
    live_limit.fill(absent);
    live_limit.front() = visible;
    exercise(true, unique, live_limit, Result::Unavailable, 1, 0);
    exercise(true, unique, std::span{live_limit}.first(ProjectedMarkerSourceLimit),
             Result::Applied, 1, 1);
}
