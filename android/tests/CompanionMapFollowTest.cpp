// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_map_follow.h"

#include <cassert>
#include <chrono>
#include <cstdio>
#include <limits>

int main() {
    using namespace std::chrono_literals;
    using Clock = std::chrono::steady_clock;
    using Follow = Gr2Port::PlayerControl::Detail::CompanionMapFollow<Clock>;
    using Surface = Follow::Surface;
    using Status = Follow::Status;
    using Scope = Follow::Scope;
    const Clock::time_point t = Clock::time_point{} + 10s;
    constexpr Scope district{1, 10, 100, 1000};
    constexpr Follow::Pan origin{1.f, 2.f}, shifted{1.f, 3.f};

    Follow map;
    assert(map.GetStatus(Surface::District, true, t) == Status::None);
    assert(!map.Center({}, Surface::District));
    map.ObserveScope(district);
    assert(map.GetStatus(Surface::District, true, t) == Status::Following);
    assert(map.GetStatus(Surface::District, false, t) == Status::None);

    // Default following has exactly the old five-second delay and refreshes with input.
    assert(!map.HoldAfterAppliedPan(district, Surface::District, origin, shifted));
    map.Postpone(district, t);
    assert(map.GetStatus(Surface::District, true, t + 4999ms) == Status::None);
    assert(map.GetStatus(Surface::District, true, t + 5s) == Status::Following);
    map.Postpone(district, t + 1s);
    assert(map.GetStatus(Surface::District, true, t + 5s) == Status::None);
    assert(map.GetStatus(Surface::District, true, t + 6s) == Status::Following);
    map.SetHoldAfterPan(true); // Changing a preference doesn't latch an existing view.
    assert(map.GetStatus(Surface::District, true, t + 6s) == Status::Following);

    for (auto surface : {Surface::Unavailable, Surface::World, Surface::Menu, Surface::PauseMap}) {
        assert(!map.HoldAfterAppliedPan(district, surface, origin, shifted));
        assert(!map.Center(district, surface));
        assert(map.GetStatus(surface, true, t + 6s) == Status::None);
    }
    const float nan = std::numeric_limits<float>::quiet_NaN();
    const float inf = std::numeric_limits<float>::infinity();
    assert(!map.HoldAfterAppliedPan(district, Surface::District, origin, origin));
    assert(!map.HoldAfterAppliedPan(district, Surface::District, {nan, 1.f}, shifted));
    assert(!map.HoldAfterAppliedPan(district, Surface::District, origin, {1.f, inf}));
    assert(!map.HoldAfterAppliedPan({1, 10, 100, 999}, Surface::District, origin, shifted));
    assert(!map.HoldAfterAppliedPan({}, Surface::District, origin, shifted));
    assert(map.GetStatus(Surface::District, true, t + 6s) == Status::Following);

    assert(map.HoldAfterAppliedPan(district, Surface::District, origin, shifted));
    assert(map.GetStatus(Surface::District, false, t + 1h) == Status::Held);
    assert(map.GetStatus(Surface::World, true, t + 1h) == Status::None);
    assert(map.GetStatus(Surface::Menu, true, t + 1h) == Status::None);
    map.ObserveScope(district); // A marker-only rebuild does not mean a new District/session.
    assert(map.GetStatus(Surface::District, true, t + 1h) == Status::Held);
    assert(!map.Center(district, Surface::World));
    assert(!map.Center({1, 10, 101, 1000}, Surface::District));
    assert(map.GetStatus(Surface::District, true, t + 1h) == Status::Held);
    map.Postpone(district, t + 1h);
    assert(map.Center(district, Surface::District));
    assert(map.GetStatus(Surface::District, true, t + 1h) == Status::Following);

    map.Postpone(district, t + 2h);
    assert(map.HoldAfterAppliedPan(district, Surface::District, origin, shifted));
    map.SetHoldAfterPan(false);
    assert(map.GetStatus(Surface::District, true, t + 2h) == Status::None);
    assert(map.GetStatus(Surface::District, true, t + 2h + 5s) == Status::Following);
    map.SetHoldAfterPan(true);
    assert(map.GetStatus(Surface::District, true, t + 2h + 5s) == Status::Following);

    // Each independent boundary retires both a held draft and the old idle timer.
    for (Scope next : {Scope{2, 10, 100, 1000}, Scope{1, 11, 100, 1000},
                       Scope{1, 10, 101, 1000}, Scope{1, 10, 100, 1001}}) {
        map.ObserveScope(district);
        map.Postpone(district, t);
        assert(map.HoldAfterAppliedPan(district, Surface::District, origin, shifted));
        map.ObserveScope(next);
        assert(map.GetStatus(Surface::District, true, t) == Status::Following);
        map.Postpone(district, t);
        assert(!map.HoldAfterAppliedPan(district, Surface::District, origin, shifted));
        assert(!map.Center(district, Surface::District));
        assert(map.GetStatus(Surface::District, true, t) == Status::Following);
        assert(map.HoldAfterAppliedPan(next, Surface::District, origin, shifted)); // preference survives
    }
    map.ObserveScope({0, 10, 100, 1000}); // No current foreground/source.
    assert(map.GetStatus(Surface::District, true, t) == Status::None);
    assert(!map.HoldAfterAppliedPan({}, Surface::District, origin, shifted));
    assert(!map.Center(district, Surface::District));
    map.ObserveScope({3, 10, 100, 1000});
    assert(map.GetStatus(Surface::District, true, t) == Status::Following);

    std::puts("Companion map follow: legacy timing, explicit hold, Center and lifecycle boundaries passed");
}
