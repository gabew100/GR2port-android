// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <chrono>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <optional>

namespace Gr2Port::PlayerControl::Detail {

// Undo the v1.11 Quick Menu transform before hit-testing the five row clips.
inline std::optional<std::size_t> QuickMenuHit(float displayed_x, float displayed_y, float anchor,
                                               float scale, std::size_t rows) {
    if (!std::isfinite(displayed_x) || !std::isfinite(displayed_y) || !(scale > 0))
        return {};
    const float x = anchor / 2 + (displayed_x - anchor / 2) / scale;
    const float y = displayed_y / scale;
    if (x < -.30f || x > -.045f || y < -.073f || y >= .073f)
        return {};
    const auto row = static_cast<std::size_t>((y + .073f) / .0292f);
    return row < rows ? std::optional{row} : std::nullopt;
}

// Externally synchronized by the map input lock. Neither a newer frame nor an elapsed timer
// proves the game consumed an input. Only the guest caller may mark an actual pressed edge.
template <typename Clock>
class MapTransitionMailbox {
public:
    using Id = std::uint64_t;
    using Time = typename Clock::time_point;
    struct Frame {
        Id page{}, view{}, projection{};
        unsigned surface{}; // Stable native surface; zero while opening/closing.
    };
    struct Reply {
        int status{-2};
        Frame frame{};
    };

    Id Begin(Frame source, Time now) {
        Expire(now);
        if (reply.status == 0 || !source.page || !source.view || !source.projection)
            return 0;
        ++id;
        start = source;
        until = now + std::chrono::milliseconds(1500);
        reply = {0, {}};
        delivered = false;
        return id;
    }

    bool Pending(Time now) {
        Expire(now);
        return reply.status == 0;
    }
    bool Queued(Time now) {
        return Pending(now) && !delivered;
    }
    Id Current() const {
        return id;
    }
    Frame Source() const {
        return start;
    }

    void Reject() {
        if (reply.status == 0)
            reply = {-1, {}};
    }
    void Cancel(Id request) {
        if (request && request == id && reply.status == 0)
            reply = {-2, {}};
    }
    void Edge(unsigned source_surface, Time now) {
        if (!Queued(now))
            return;
        delivered = true;
        start.surface = source_surface;
        settle = now + std::chrono::milliseconds(500);
    }

    void Draw(Frame frame, Time now) {
        if (!Pending(now))
            return;
        if (frame.page != start.page || (!delivered && frame.view != start.view)) {
            Cancel(id);
            return;
        }
        if (!delivered || !frame.surface || frame.projection <= start.projection)
            return;
        if (frame.surface != start.surface && frame.view != start.view) {
            reply = {1, frame};
        } else if (now >= settle) {
            // Some rows change no known page state. Return a drawable recovery floor, not success.
            reply = {-4, frame};
        }
    }

    Reply Result(Id request, Time now) {
        Expire(now);
        return request && request == id ? reply : Reply{};
    }

private:
    void Expire(Time now) {
        if (reply.status == 0 && now >= until)
            reply = {-3, {}};
    }
    Id id{};
    Frame start{};
    Time until{}, settle{};
    Reply reply{};
    bool delivered{};
};
} // namespace Gr2Port::PlayerControl::Detail
