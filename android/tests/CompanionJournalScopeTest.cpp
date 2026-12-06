// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <cassert>
#include <chrono>
#include <cstdio>
#include <latch>
#include <thread>

#include "graphics/gr2port/companion_journal_scope.h"
#include "graphics/gr2port/mission_waypoint_mailbox.h"

using Gr2Port::PlayerControl::Detail::CompanionJournalScope;
using Gr2Port::PlayerControl::Detail::MissionWaypointMailbox;

int main() {
    CompanionJournalScope scope;
    const auto first = scope.Read().Observation();
    assert(first && !scope.Read().Accepts(first) && !scope.SetTitle(false));
    assert(!scope.ObservePlayer(first, false));
    assert(scope.ObservePlayer(first, true) && scope.Read().Accepts(first));
    struct Reply { int status = 0; };
    using Clock = std::chrono::steady_clock;
    MissionWaypointMailbox<Clock, Reply> box;
    const auto now = Clock::time_point{};
    const auto pending = box.Submit("fixture", false, now);
    std::latch sampled(1), publish(1);
    std::thread before_title([&] {
        const auto old = scope.Read().Observation();
        sampled.count_down();
        publish.wait();
        // Old/racing guest sample appears valid, even though the title has already ended.
        assert(!scope.ObservePlayer(old, true) && !scope.Read().Accepts(old));
    });
    sampled.wait();
    assert(scope.SetTitle(true));
    box.Stop();
    const auto title = scope.Read();
    assert(title.generation != first && title.Observation() == 0 && !title.Accepts(first));
    assert(!scope.SetTitle(true) && scope.Read().generation == title.generation);
    assert(!scope.ObservePlayer(title.generation, true) && !scope.ObservePlayer(0, true));
    assert(!box.Claim(pending, now) && box.Result(pending, now).status == -1);
    assert(scope.SetTitle(false));
    const auto next = scope.Read().Observation();
    assert(next == title.generation && !scope.Read().Accepts(next));
    publish.count_down();
    before_title.join();
    assert(!scope.ObservePlayer(next, false));
    assert(scope.ObservePlayer(next, true) && !scope.Read().Accepts(first));
    const auto issued = box.Submit("fixture", true, now);
    assert(box.Claim(issued, now));
    assert(scope.SetTitle(true));
    box.Stop(); // A title change must not fake cancellation of an already claimed guest setter.
    box.Finish(issued, {.status = 1});
    assert(box.Result(issued, now).status == 1);
    assert(scope.Read().generation != next && !scope.Read().Accepts(next));
    std::puts("Companion journal title-boundary tests passed.");
}
