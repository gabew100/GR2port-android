// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>

#include "graphics/gr2port/companion_district_pinch_frame.h"
#include "graphics/gr2port/companion_pinch_anchor.h"

namespace Gr2Port::PlayerControl::Detail {

// Candidate host-only handoff. No game writes. Methods require one external lock if shared.
// geometry is the presentation's generation for its drawable/visible clip/selected tab;
// Cancel on pointer cancel, view loss or ownership transfer. Button zoom does not use this.
class DistrictPinchGesture {
public:
    using Id = std::uint64_t;
    using Point = DistrictPinchAnchor::Point;
    struct Sample {
        float requested_zoom;
        Id ticket; // No anchor or write capability escapes while waiting for read-back.
    };

    Id Begin(const DisplayedDistrictPinchFrame& frame, Id geometry, Point focus, Id now) {
        active.reset();
        if (!geometry || !Fresh(frame, now)) return 0;
        auto anchor = DistrictPinchAnchor::Pin({frame.pan[0], frame.pan[1]}, focus, frame.zoom,
                                               frame.district_scale);
        if (!anchor) return 0;
        if (!++next) ++next; // zero is not a gesture.
        active.emplace(State{next, geometry, frame, *anchor, frame.projection, {}, {}, false});
        return next;
    }

    // Scale is the cumulative ratio of the current span to the initial two-finger span,
    // not the last event's delta. Coalescing events must not reduce the requested zoom.
    bool Offer(Id id, const DisplayedDistrictPinchFrame& shown, Id geometry, Point focus,
               float total_scale, bool end, Id now) {
        if (!active || active->id != id || active->ended) return false;
        if (!Accepts(shown, geometry, now) || !std::isfinite(focus.x) || !std::isfinite(focus.y) ||
            !std::isfinite(total_scale) || total_scale <= 0.f) {
            active.reset();
            return false;
        }
        const auto target = std::clamp(static_cast<double>(active->start.zoom) * total_scale,
                                      static_cast<double>(DistrictExtensionMinZoom),
                                      static_cast<double>(DistrictExtensionMaxZoom));
        active->last_projection = shown.projection;
        active->inflight.reset(); // An older accepted zoom must not pan to a superseded focus.
        active->pending = Pending{static_cast<float>(target), focus, shown.produced_at_ms};
        active->ended = end;
        return true;
    }

    // Consumer revalidates ownership/current native frame and drops expired last input. A held
    // gesture can outlive its first projection slot; only the latest presented sample must be fresh.
    std::optional<Sample> Take(Id id, const DisplayedDistrictPinchFrame& live, Id geometry, Id now) {
        if (!active || active->id != id) return {};
        if (!Accepts(live, geometry, now)) { active.reset(); return {}; }
        if (!active->pending) return {};
        const auto p = *active->pending;
        if (p.ms > live.produced_at_ms || now - p.ms >= ProjectedMarkerMaxAgeMs) {
            active.reset();
            return {};
        }
        if (!++next_ticket) ++next_ticket;
        active->inflight = Inflight{next_ticket, live.projection, p.ms, p.focus};
        active->pending.reset();
        return Sample{p.zoom, next_ticket};
    }

    // A late read-back must not move the camera after cancel, resize, a newer touch or
    // ownership transfer. Do not treat the pre-write projection as accepted guest state.
    std::optional<DistrictPinchAnchor::Result> SolveAfterReadback(
        Id id, Id ticket, const DisplayedDistrictPinchFrame& actual, Id geometry, Id now) {
        if (!active || active->id != id || !active->inflight ||
            active->inflight->ticket != ticket) return {};
        const auto p = *active->inflight;
        if (!Accepts(actual, geometry, now) || now < p.ms || now - p.ms >= ProjectedMarkerMaxAgeMs) {
            active.reset();
            return {};
        }
        if (actual.projection <= p.projection) return {};
        auto result = active->anchor.Solve(p.focus, actual.zoom, actual.district_scale,
                                           {actual.limits[0], actual.limits[1]});
        if (active->ended) active.reset();
        else active->inflight.reset();
        return result;
    }

    // A delayed end/cancel from a superseded gesture must not cancel its replacement.
    void Cancel(Id id) { if (active && active->id == id) active.reset(); }

private:
    struct Pending { float zoom; Point focus; Id ms; };
    struct Inflight { Id ticket, projection, ms; Point focus; };
    struct State {
        Id id, geometry;
        DisplayedDistrictPinchFrame start;
        DistrictPinchAnchor anchor;
        Id last_projection;
        std::optional<Pending> pending;
        std::optional<Inflight> inflight;
        bool ended;
    };
    static bool Fresh(const DisplayedDistrictPinchFrame& f, Id now) {
        // Frames must originate from ReadDisplayedDistrictPinchFrame or the same validated
        // producer on the controls thread, never from raw values supplied by a client.
        return f.page && f.view && f.projection && f.session && f.produced_at_ms &&
               now >= f.produced_at_ms && now - f.produced_at_ms < ProjectedMarkerMaxAgeMs;
    }
    bool Accepts(const DisplayedDistrictPinchFrame& f, Id geometry, Id now) const {
        return active->geometry == geometry && active->start.session == f.session &&
               active->start.page == f.page && active->start.view == f.view &&
               active->start.district_scale == f.district_scale &&
               active->last_projection <= f.projection && Fresh(f, now);
    }
    Id next = 0, next_ticket = 0;
    std::optional<State> active;
};

} // namespace Gr2Port::PlayerControl::Detail
