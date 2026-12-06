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
    using Visit = Gr2Port::PlayerControl::Detail::CompanionMapVisit;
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

    // Packed values are the actual atomic runtime input. Off/on between guest ticks
    // must be different, and a newly opened map must default to timed follow.
    constexpr auto demand = Visit::Request(0, true);
    constexpr auto opt_in = Visit::SelectHold(demand, true);
    constexpr auto off = Visit::Request(opt_in, false);
    constexpr auto reopened = Visit::Request(off, true);
    static_assert(Visit::Enabled(demand) && !Visit::Hold(demand));
    static_assert(Visit::SelectHold(0, true) == 0);
    static_assert(Visit::Hold(opt_in) && opt_in != demand && !Visit::Enabled(off));
    static_assert(Visit::Enabled(reopened) && !Visit::Hold(reopened) && reopened != demand);
    static_assert(Visit::SelectHold(reopened, true) != opt_in);
    static_assert(Visit::SelectHold(Visit::SelectHold(opt_in, false), true) != opt_in);
    static_assert(Visit::Request(opt_in, true) == opt_in);
    static_assert(Visit::SelectHold(opt_in, true) == opt_in);
    Gr2Port::PlayerControl::Detail::CompanionMapDistrictGate gate;
    const auto first = gate.Observe(1);
    assert(first && first == gate.Observe(1));
    assert(!gate.Observe(0)); // area absent/different, World or transition; don't wait for page rebuild
    const auto returned = gate.Observe(1);
    assert(returned && returned != first && returned == gate.Observe(1));
    assert(gate.Observe(2) != returned);
    assert(!Follow::Qualify(reopened, 1, 1, returned, true, true));
    assert(!Follow::Qualify(opt_in, 0, 1, returned, true, true));
    assert(!Follow::Qualify(opt_in, 1, 0, returned, true, true));
    assert(!Follow::Qualify(opt_in, 1, 1, 0, true, true));
    assert(!Follow::Qualify(opt_in, 1, 1, returned, false, true));
    assert(!Follow::Qualify(opt_in, 1, 1, returned, true, false));
    const auto admitted = Follow::Qualify(opt_in, 1, 1, first, true, true);
    const auto recovered = Follow::Qualify(opt_in, 1, 1, returned, true, true);
    map.ObserveScope(admitted);
    assert(map.HoldAfterAppliedPan(admitted, Surface::District, origin, shifted));
    map.ObserveScope({});
    map.ObserveScope(recovered);
    assert(!map.HoldAfterAppliedPan(admitted, Surface::District, origin, shifted));
    assert(map.GetStatus(Surface::District, true, t) == Status::Following);

    std::puts("Companion map follow: legacy timing, explicit hold, Center and lifecycle boundaries passed");
}
