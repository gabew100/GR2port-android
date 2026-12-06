// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_map_clear.h"

#include <cassert>
#include <cstdio>

namespace {
using namespace Gr2Port::PlayerControl::Detail;
using Id = MapClearTargetTracker::Identity;
constexpr Id A{1, 10, 24}, B{1, 11, 25};

struct Harness {
    MapClearTargetTracker tracker;
    MarkerFrame shown{5, 6, 7, 1000, true}, current{5, 6, 8, 1017, true};
    std::uint64_t now = 1020, session = 4;
    MapClearSource source{5, 6, 7, session, tracker.Observe(A)};
    std::optional<Id> live = A, after_lookup = A;
    bool in_registry = true, acknowledged = true;
    unsigned setter_calls = 0;

    bool Apply() {
        return ApplyVerifiedMapClear(
            tracker, source.target, [&] { return live; },
            [&](std::uint32_t key) {
                assert(live && live->key == key);
                live = after_lookup;
                return in_registry;
            },
            [&](std::uint64_t token) { return AcceptsMapClear(source, shown, current, session, token, now); },
            [&] { ++setter_calls; return acknowledged; });
    }
};
}

int main() {
    unsigned denied = 0;
    auto reject = [&](auto mutate) {
        Harness h;
        mutate(h);
        assert(!h.Apply() && h.setter_calls == 0);
        ++denied;
    };
    reject([](auto& h) { h.live = B; });
    reject([](auto& h) { h.live.reset(); });
    reject([](auto& h) { h.live = Id{A.state, B.object, A.key}; }); // Same key, new object.
    reject([](auto& h) { h.live = Id{B.object, A.object, A.key}; }); // Rebuilt HUD state.
    reject([](auto& h) { h.tracker.Observe(B); h.tracker.Observe(A); }); // Drawn A -> B -> A.
    reject([](auto& h) { h.tracker.Observe({}); h.tracker.Observe(A); });
    reject([](auto& h) { h.after_lookup = B; });
    reject([](auto& h) { h.after_lookup.reset(); });
    reject([](auto& h) { h.in_registry = false; });
    reject([](auto& h) { h.live = Id{A.state, A.object, MapClearTargetTracker::EmptyKey}; });
    reject([](auto& h) { h.live = Id{A.state, A.object, 0}; });
    reject([](auto& h) { h.live = Id{A.state, 0, A.key}; });
    reject([](auto& h) { h.source.target = 0; });
    reject([](auto& h) { h.now = h.shown.produced_at_ms + ProjectedMarkerMaxAgeMs; });
    reject([](auto& h) { h.current.page++; });
    reject([](auto& h) { h.current.view++; });
    reject([](auto& h) { h.current.district = false; }); // Switched to World / Quick Menu.
    reject([](auto& h) { h.shown.district = false; });
    reject([](auto& h) { h.shown.projection += 64; }); // History slot overwritten.
    reject([](auto& h) { h.current.projection = h.shown.projection - 1; });
    reject([](auto& h) { h.now = h.current.produced_at_ms - 1; });
    reject([](auto& h) { ++h.session; }); // Background/restore.
    reject([](auto& h) { h.session = h.source.session = 0; });

    Harness good;
    static_assert(StableMapDrawTarget(8, 8) == 8 && StableMapDrawTarget(8, 9) == 0 &&
                  StableMapDrawTarget(0, 8) == 0 && StableMapDrawTarget(8, 0) == 0);
    assert(good.tracker.Observe(A) == good.source.target); // Another draw of the same live target.
    assert(good.Apply() && good.setter_calls == 1);
    assert(!good.Apply() && good.setter_calls == 1); // No replay, even if A immediately returns.
    Harness unacknowledged;
    unacknowledged.acknowledged = false;
    assert(!unacknowledged.Apply() && unacknowledged.setter_calls == 1);
    assert(!unacknowledged.Apply() && unacknowledged.setter_calls == 1);
    std::printf("Map Clear: %u rejected without mutation; stable redraw, replay and acknowledgement passed\n", denied);
}
