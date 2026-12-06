// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <cstdint>

namespace Gr2Port::PlayerControl::Detail {

// Externally synchronized. A session admits a pause-map or camera-close command even when no
// player-control hook is running. A gameplay command additionally needs a recent, verified actor.
class CompanionControlReadiness {
public:
    using Token = std::uint64_t;
    struct Actor {
        Token owner = 0, controls = 0;
        std::uint32_t scene = 0;
        explicit operator bool() const { return owner && controls; }
        bool operator==(const Actor&) const = default;
    };
    static constexpr Token FreshMs = 450; // Samples are taken at most once per 100 ms.

    void SetHost(bool active) { Set(host, active); }
    void SetPresentation(bool active) { Set(presentation, active); }

    Token BeginObservation() const {
        return host && presentation ? controls_epoch : 0;
    }

    bool AcceptsSession(Token observed_session) const {
        return observed_session && observed_session == Epoch(false, 0);
    }

    void Observe(Token observed_epoch, Token now, Actor actor) {
        if (!observed_epoch || observed_epoch != BeginObservation()) return;
        if (!actor || !now) {
            if (current_actor) InvalidateControls();
            return;
        }
        // A late first sample after a stall must not revive a command admitted before the stall.
        if (current_actor && (current_actor != actor || !Fresh(now))) InvalidateControls();
        current_actor = actor;
        last_ms = now;
    }

    void InvalidateControls() {
        current_actor = {};
        last_ms = 0;
        ++controls_epoch;
    }

    Token Epoch(bool needs_controls, Token now) const {
        if (!host || !presentation) return 0;
        if (!needs_controls) return session_epoch;
        return current_actor && Fresh(now) ? controls_epoch : 0;
    }

private:
    void Set(bool& flag, bool value) {
        if (flag == value) return;
        flag = value;
        ++session_epoch;
        InvalidateControls();
    }

    bool Fresh(Token now) const {
        return last_ms && now >= last_ms && now - last_ms < FreshMs;
    }

    bool host = false, presentation = false;
    Token session_epoch = 1, controls_epoch = 1, last_ms = 0;
    Actor current_actor{};
};

} // namespace Gr2Port::PlayerControl::Detail
