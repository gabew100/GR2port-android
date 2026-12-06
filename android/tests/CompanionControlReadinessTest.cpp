// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <cassert>
#include <cstdio>
#include "graphics/gr2port/companion_control_readiness.h"

using Gr2Port::PlayerControl::Detail::CompanionControlReadiness;

int main() {
    CompanionControlReadiness state;
    constexpr CompanionControlReadiness::Actor actor{100, 200, 1}, other_actor{100, 201, 1};
    state.SetPresentation(true);
    assert(!state.BeginObservation() && !state.Epoch(false, 10));
    state.SetHost(true);
    const auto session = state.Epoch(false, 10);
    assert(session && !state.Epoch(true, 10)); // An open pause map need not imply live controls.
    state.Observe(state.BeginObservation(), 100, actor);
    const auto original = state.Epoch(true, 100);
    assert(original && state.Epoch(true, 549) == original && !state.Epoch(true, 550));
    state.Observe(state.BeginObservation(), 650, actor);
    const auto fresh = state.Epoch(true, 650);
    assert(fresh && fresh != original && state.Epoch(false, 650) == session);
    state.Observe(state.BeginObservation(), 750, other_actor);
    assert(state.Epoch(true, 751) && state.Epoch(true, 751) != fresh);
    const auto before_menu = state.BeginObservation();
    state.InvalidateControls(); // Native pause-menu entry retires a queued gameplay command.
    state.Observe(before_menu, 760, actor); // Completed in-flight guest copy cannot rearm it.
    assert(!state.Epoch(true, 760) && state.Epoch(false, 760) == session);
    state.Observe(state.BeginObservation(), 800, other_actor);
    const auto before_title = state.Epoch(true, 800);
    state.Observe(state.BeginObservation(), 900, {}); // Actor/type/menu/controls check failed.
    assert(!state.Epoch(true, 900));
    state.Observe(state.BeginObservation(), 1000, other_actor);
    assert(state.Epoch(true, 1000) != before_title);
    const auto before_pause = state.BeginObservation();
    state.SetHost(false);
    assert(!state.Epoch(false, 1001) && !state.Epoch(true, 1001));
    assert(!state.AcceptsSession(session));
    state.SetHost(true);
    state.Observe(before_pause, 1002, actor);
    const auto resumed_session = state.Epoch(false, 1002);
    assert(!state.Epoch(true, 1002) && resumed_session != session);
    assert(!state.AcceptsSession(session) && !state.AcceptsSession(0));
    assert(state.AcceptsSession(resumed_session));
    state.Observe(state.BeginObservation(), 1003, actor);
    assert(state.Epoch(true, 1003));
    const auto after_resume = state.Epoch(true, 1003);
    state.SetHost(true);
    assert(state.Epoch(true, 1004) == after_resume); // Repeated lifecycle events are idempotent.
    state.SetPresentation(false);
    state.SetPresentation(true);
    assert(!state.AcceptsSession(resumed_session));
    state.Observe(after_resume, 1005, actor);
    assert(!state.Epoch(true, 1005)); // Old instance cannot activate its replacement.
    state.Observe(state.BeginObservation(), 1010, actor);
    const auto old_scene = state.Epoch(true, 1010);
    state.Observe(state.BeginObservation(), 1012, {actor.owner, actor.controls, 2});
    assert(state.Epoch(true, 1012) && state.Epoch(true, 1012) != old_scene);
    state.Observe(state.BeginObservation(), 0, actor);
    assert(!state.Epoch(true, 1006));
    std::puts("Companion controls: actor identity, stale samples, menu, session and lifecycle passed.");
}
