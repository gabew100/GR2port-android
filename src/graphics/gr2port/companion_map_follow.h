// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <array>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <cstdint>

namespace Gr2Port::PlayerControl::Detail {

// Guest-thread policy only. Keep this across a same-district marker redraw, but retire the scope
// on host/presentation, journal-title, map-demand or district changes. These are local epochs,
// not save identities or guest pointers. The selected policy can outlive its transient state.
template <class Clock>
class CompanionMapFollow {
public:
    using Time = typename Clock::time_point;
    using Pan = std::array<float, 2>;
    struct Scope {
        std::uint64_t host = 0, journal = 0, demand = 0, district = 0;
        explicit operator bool() const { return host && journal && demand && district; }
        bool operator==(const Scope&) const = default;
    };
    enum class Surface { Unavailable, District, World, Menu, PauseMap };
    enum class Status { None, Following, Held };

    void ObserveScope(Scope observed) {
        if (!observed) observed = {};
        if (observed == scope) return;
        scope = observed;
        ResetTransient();
    }

    void SetHoldAfterPan(bool enabled) {
        hold_after_pan = enabled;
        if (!enabled) held = false;
    }

    // Preserve the existing debounce for touching, directional browsing or an open menu.
    // A timer on its own does not prove that the player deliberately browsed.
    void Postpone(Scope source, Time now) {
        if (Matches(source)) follow_after = now + std::chrono::seconds{5};
    }

    // The caller supplies actual finite offsets from before and after an accepted drag
    // motion, not pointer displacement, a requested zoom or the intent to apply motion.
    bool HoldAfterAppliedPan(Scope source, Surface surface, Pan before, Pan after) {
        if (!hold_after_pan || !Matches(source) || surface != Surface::District) return false;
        for (std::size_t i = 0; i < before.size(); ++i) {
            if (!std::isfinite(before[i]) || !std::isfinite(after[i])) return false;
        }
        if (before == after) return false; // Canceled, clamped-to-self or zero movement.
        held = true;
        return true;
    }

    bool Center(Scope source, Surface surface) {
        if (!Matches(source) || surface != Surface::District) return false;
        ResetTransient();
        return true;
    }

    Status GetStatus(Surface surface, bool marker_ready, Time now) const {
        if (!scope || surface != Surface::District) return Status::None;
        if (held) return Status::Held;
        return marker_ready && now >= follow_after ? Status::Following : Status::None;
    }

private:
    bool Matches(Scope source) const { return scope && scope == source; }

    void ResetTransient() {
        held = false;
        follow_after = {};
    }

    Scope scope{};
    Time follow_after{};
    bool hold_after_pan = false, held = false;
};

} // namespace Gr2Port::PlayerControl::Detail
