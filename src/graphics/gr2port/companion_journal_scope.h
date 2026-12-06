// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <atomic>
#include <cstdint>

namespace Gr2Port::PlayerControl::Detail {

// A process-local boundary, NOT a save ID. No disk paths, per-slot assumptions, or guest
// addresses. A late observation can open only the exact generation in which it began.
class CompanionJournalScope {
public:
    using Token = std::uint64_t;
    enum class Phase : Token { Waiting, Gameplay, Title };
    struct Snapshot {
        Token generation;
        Phase phase;
        Token Observation() const { return phase == Phase::Title ? 0 : generation; }
        bool Accepts(Token sample) const { return phase == Phase::Gameplay && sample == generation; }
    };
    Snapshot Read() const {
        const auto raw = state.load(std::memory_order_acquire);
        return {raw >> 2, static_cast<Phase>(raw & 3)};
    }
    // The caller serializes title edges with the waypoint claim and readiness invalidation.
    // Qualification can race an edge, but cannot undo it or revive an older generation.
    bool SetTitle(bool active) {
        const auto old = Read();
        if ((old.phase == Phase::Title) == active) return false;
        auto next = old.generation + (active ? 1 : 0);
        if (next > (UINT64_MAX >> 2)) next = 1; // zero is reserved for "no observation".
        state.store(Pack(next, active ? Phase::Title : Phase::Waiting), std::memory_order_release);
        return true;
    }
    bool ObservePlayer(Token observed, bool qualified) {
        if (!observed) return false;
        auto waiting = Pack(observed, Phase::Waiting);
        if (qualified && state.compare_exchange_strong(waiting, Pack(observed, Phase::Gameplay),
                                                       std::memory_order_acq_rel)) return true;
        return Read().Accepts(observed);
    }
private:
    static constexpr Token Pack(Token generation, Phase phase) {
        return (generation << 2) | static_cast<Token>(phase);
    }
    std::atomic<Token> state{Pack(1, Phase::Waiting)};
};

} // namespace Gr2Port::PlayerControl::Detail
