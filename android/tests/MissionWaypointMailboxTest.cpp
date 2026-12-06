// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

// g++ -std=c++20 -pthread -Isrc android/tests/MissionWaypointMailboxTest.cpp -o /tmp/mission-waypoint-test
#include "graphics/gr2port/companion_waypoint_registry.h"
#include "graphics/gr2port/mission_waypoint_mailbox.h"

#include <cassert>
#include <chrono>
#include <cstdio>
#include <latch>
#include <mutex>
#include <thread>

namespace {
using namespace std::chrono_literals;
using Clock = std::chrono::steady_clock;
constexpr Clock::time_point start{};
struct Reply {
    int status = 0;
    unsigned revision = 0;
    std::string selected;
};
using Box = Gr2Port::PlayerControl::Detail::MissionWaypointMailbox<Clock, Reply>;

void StoppedWhileResolving(bool clear) {
    Box box;
    std::mutex mutex;
    const auto id = box.Submit("ep10", clear, start);
    std::latch resolving(1), resume(1);
    unsigned setter_calls = 0;
    std::thread game([&] {
        const auto candidate = [&] {
            std::lock_guard lock(mutex);
            return box.Pending(start);
        }();
        assert(candidate && candidate->id == id && candidate->clear == clear);
        resolving.count_down(); // Application thread is between marker lookup and the setter.
        resume.wait();
        const bool committed = [&] {
            std::lock_guard lock(mutex);
            return box.Claim(candidate->id, start + 1s);
        }();
        if (committed) ++setter_calls;
    });
    resolving.wait();
    std::uint64_t replacement;
    {
        std::lock_guard lock(mutex);
        box.Stop();
        assert(box.Result(id, start).status == -1);
        replacement = box.Submit("sm12", !clear, start);
        assert(replacement != 0 && replacement != id);
    }
    resume.count_down();
    game.join();
    assert(setter_calls == 0);
    box.Cancel(id); // Late cancellation from the old presentation cannot retire its replacement.
    assert(box.Pending(start + 1s)->id == replacement);
}

void PausedHostCannotIssueOrReviveAWaypoint() {
    Box box{false};
    assert(box.Submit("ep05", false, start) == 0);
    box.SetHostForeground(true);
    const auto old = box.Submit("ep05", false, start);
    const auto resolving = box.Pending(start);
    assert(old && resolving && resolving->id == old);
    box.SetHostForeground(false);
    assert(!box.Pending(start));
    assert(box.Submit("sm01", true, start) == 0);
    box.SetHostForeground(true);
    const auto fresh = box.Submit("sm01", true, start);
    assert(fresh && fresh != old && !box.Claim(resolving->id, start));
    assert(box.Result(old, start).status == -1);
    assert(box.Claim(fresh, start));
    box.SetHostForeground(false);
    assert(box.Result(fresh, start).status == 0); // Do not invent failure after commit.
    box.Finish(fresh, {.status = 1, .revision = 7, .selected = ""});
    assert(box.Result(fresh, start).revision == 7);
    assert(box.Submit("ep06", false, start) == 0);
}

void DeadlinesAreCheckedAtClaimAndDuringPolling() {
    Box box;
    auto id = box.Submit("ep01", false, start);
    assert(box.Pending(start + 2999ms)->id == id);
    assert(!box.Claim(id, start + 3s));
    assert(box.Result(id, start + 3s).status == -1);
    id = box.Submit("ep02", true, start + 3s);
    assert(box.Result(id, start + 6s).status == -1); // No control frames needed for a timeout.
    assert(!box.Pending(start + 6s));
    const auto old = box.Submit("ep03", false, start + 6s);
    const auto fresh = box.Submit("ep04", false, start + 9s);
    assert(old != 0 && fresh != 0 && fresh != old);
    assert(!box.Claim(old, start + 9s));
    box.Finish(old, {.status = 1, .revision = 10, .selected = "ep03"});
    assert(box.Result(fresh, start + 9s).status == 0);
    box.Cancel(fresh);
    assert(!box.Claim(fresh, start + 9s));
}

void ClaimedSetterKeepsItsActualOutcome(bool accepted) {
    Box box;
    const auto id = box.Submit("sm01", false, start);
    assert(box.Claim(id, start + 2999ms));
    // Simulate UI loss/timeout during the now irreversible call. Do not double-execute, falsely
    // return a failure, or let a retry replace the game-owned operation.
    box.Stop();
    box.Cancel(id);
    assert(!box.Pending(start + 4s));
    assert(!box.Claim(id, start + 4s));
    assert(box.Submit("sm02", true, start + 4s) == 0);
    assert(box.Result(id, start + 4s).status == 0);
    const Reply observed = accepted ? Reply{1, 42, "sm01"} : Reply{-1, 0, ""};
    box.Finish(id, observed);
    box.Stop();
    const auto next = box.Submit("sm02", true, start + 5s);
    assert(next != 0 && next != id);
    const auto reply = box.Result(id, start + 5s);
    assert(reply.status == observed.status && reply.revision == observed.revision &&
           reply.selected == observed.selected);
    assert(box.Result(next, start + 5s).status == 0);
    assert(box.Result(0, start + 5s).status == -1);
}
} // namespace

int main() {
    using namespace Gr2Port::PlayerControl::Detail;
    const auto lookup = [](unsigned key) { return key == 9u ? 1u : key == 10u ? 2u : 0u; };
    const auto mission = [](unsigned node) -> std::string_view {
        return node == 1u ? "ep05" : "eps05";
    };
    int navigation_checks = 0;
    const auto navigable = [&](unsigned) { ++navigation_checks; return true; };
    assert(!IsExactMissionMarker(9u, "eps05", lookup, mission, navigable));
    assert(!IsExactMissionMarker(12u, "eps05", lookup, mission, navigable));
    assert(navigation_checks == 0);
    assert(IsExactMissionMarker(10u, "eps05", lookup, mission, navigable));
    assert(navigation_checks == 1);
    UniqueMissionKey no_match;
    assert(!no_match.Result(true));
    UniqueMissionKey registry;
    assert(registry.Observe(10u));
    assert(registry.Result(true) == 10u && !registry.Result(false));
    assert(!registry.Observe(11u));
    assert(!registry.Result(true));

    StoppedWhileResolving(false);
    StoppedWhileResolving(true);
    PausedHostCannotIssueOrReviveAWaypoint();
    DeadlinesAreCheckedAtClaimAndDuringPolling();
    ClaimedSetterKeepsItsActualOutcome(false);
    ClaimedSetterKeepsItsActualOutcome(true);
    std::puts("Mission waypoint: pre-claim cancellation, expiry, replacement and post-claim outcomes passed.");
}
