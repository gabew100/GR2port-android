// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <chrono>
#include <cstdint>
#include <optional>
#include <string>
#include <utility>

namespace Gr2Port::PlayerControl::Detail {

// The caller serializes these short transitions. Resolving game objects and invoking the guest
// setter both happen OUTSIDE that lock. Merely copying a request does not authorize a mutation.
template <typename Clock, typename Reply>
class MissionWaypointMailbox {
public:
    using Id = std::uint64_t;
    using Time = typename Clock::time_point;
    struct Request {
        Id id;
        std::string mission;
        bool clear;
        Time expires;
    };

    explicit MissionWaypointMailbox(bool foreground = true) : foreground(foreground) {}

    void SetHostForeground(bool active) {
        foreground = active;
        if (!active) Stop();
    }

    Id Submit(std::string mission, bool clear, Time now) {
        Expire(now);
        if (!foreground || request) return 0; // Never evict a claimed setter.
        if (++last_id == 0) ++last_id;
        request = Request{last_id, std::move(mission), clear, now + std::chrono::seconds(3)};
        return last_id;
    }

    std::optional<Request> Pending(Time now) {
        Expire(now);
        return claimed ? std::nullopt : request;
    }

    // The final, one-way commit point immediately before guest mutation (or acknowledging a
    // matching selection). Before this point a stop/replacement/timeout wins. After it the
    // game owns the outcome; a late cancel must not manufacture a failure.
    bool Claim(Id id, Time now) {
        Expire(now);
        if (!request || request->id != id || claimed) return false;
        claimed = true;
        return true;
    }

    void Cancel(Id id) {
        if (request && request->id == id && !claimed) Record(Reply{.status = -1});
    }

    void Stop() {
        if (request) Cancel(request->id);
    }

    void Finish(Id id, Reply reply) {
        if (request && request->id == id && claimed) Record(std::move(reply));
    }

    Reply Result(Id id, Time now) {
        Expire(now);
        if (request && request->id == id) return {};
        if (id && id == finished_id) return finished_reply;
        return Reply{.status = -1};
    }

private:
    void Expire(Time now) {
        if (request && !claimed && now >= request->expires) Record(Reply{.status = -1});
    }
    void Record(Reply reply) {
        finished_id = request->id;
        finished_reply = std::move(reply);
        request.reset();
        claimed = false;
    }

    bool foreground;
    Id last_id = 0;
    std::optional<Request> request;
    bool claimed = false;
    Id finished_id = 0;
    Reply finished_reply{};
};

} // namespace Gr2Port::PlayerControl::Detail
