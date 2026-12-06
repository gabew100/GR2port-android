// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <cstdint>
#include <optional>
#include "graphics/gr2port/companion_projected_markers.h"

namespace Gr2Port::PlayerControl::Detail {

// Guest-hook-owned identity. Only the observation number is copied to the render history;
// neither the guest object nor its key travels through the input mailbox or JNI.
class MapClearTargetTracker {
public:
    struct Identity {
        std::uint64_t state, object;
        std::uint32_t key;
        bool operator==(const Identity&) const = default;
    };

    static constexpr std::uint32_t EmptyKey = 0x811c9dc5;
    std::uint64_t Observe(std::optional<Identity> now) {
        if (now && (!now->state || !now->object || !now->key || now->key == EmptyKey)) now.reset();
        if (now != last) {
            last = now;
            if (!++serial) ++serial;
        }
        return last ? serial : 0;
    }

private:
    std::optional<Identity> last;
    std::uint64_t serial{};
};

struct MapClearSource {
    std::uint64_t page{}, view{}, projection{}, session{}, target{};
};

constexpr std::uint64_t StableMapDrawTarget(std::uint64_t before, std::uint64_t after) {
    return before && before == after ? before : 0;
}

constexpr bool AcceptsMapClear(MapClearSource source, MarkerFrame shown, MarkerFrame current,
                               std::uint64_t session, std::uint64_t target, std::uint64_t now) {
    return source.target && source.target == target && source.session && source.session == session &&
           MatchesMarkerFrame(shown, current, source.page, source.view, source.projection, now);
}

// Run on the guest controls hook. Looking up a key is not proof that the live object stayed
// the same. Observe both sides of the lookup; observed A -> B -> A gets a new serial.
template <typename ReadTarget, typename IsRegistered, typename StillCurrent, typename ClearAndVerify>
bool ApplyVerifiedMapClear(MapClearTargetTracker& targets, std::uint64_t expected,
                           ReadTarget read_target, IsRegistered registered, StillCurrent current,
                           ClearAndVerify clear) {
    const auto candidate = read_target();
    const auto first = targets.Observe(candidate);
    if (!expected || expected != first || !candidate) return false;
    if (!registered(candidate->key)) {
        targets.Observe({});
        return false;
    }
    const auto final = targets.Observe(read_target());
    if (final != expected || !current(final)) return false;
    const bool cleared = clear();
    targets.Observe({}); // A submitted guest mutation cannot be retried against the old identity.
    return cleared;
}

} // namespace Gr2Port::PlayerControl::Detail
