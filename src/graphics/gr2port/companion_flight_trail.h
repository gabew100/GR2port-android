// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <optional>

#include "graphics/gr2port/companion_projected_markers.h"

namespace Gr2Port::PlayerControl::Detail {

using FlightTrailPoint = std::array<double, 2>;

struct FlightTrailScope {
    // Anonymous nonzero observation tokens, not guest addresses or save identifiers.
    std::uint64_t gameplay{}, controls{}, scene{}, area{}, basis{};
    bool operator==(const FlightTrailScope&) const = default;
    explicit operator bool() const { return gameplay && controls && scene && area && basis; }
};

struct FlightTrailFrame {
    MarkerFrame stamp{};
    FlightTrailScope scope{};
    unsigned surface{};
    // Must be the native player marker of this draw, not an actor's world/area coordinates.
    FlightTrailPoint player{}, projected{};
    double zoom{}, scale{};
};

struct FlightTrailRect {
    double left{}, top{}, right{}, bottom{};
};

inline bool TrailFinite(FlightTrailPoint p) {
    return std::isfinite(p[0]) && std::isfinite(p[1]);
}

inline bool TrailValid(const FlightTrailFrame& f) {
    const double ratio = f.zoom * f.scale / 20.0;
    return f.scope && f.surface == 1 && f.stamp.district && f.stamp.page && f.stamp.view &&
           f.stamp.projection && f.stamp.produced_at_ms && TrailFinite(f.player) &&
           TrailFinite(f.projected) && f.zoom > 0 && f.scale > 0 && ratio > 0 &&
           std::isfinite(ratio);
}

inline bool SameTrailStamp(MarkerFrame a, MarkerFrame b) {
    return a.page == b.page && a.view == b.view && a.projection == b.projection &&
           a.produced_at_ms == b.produced_at_ms && a.district == b.district;
}

inline bool TrailValidRect(const FlightTrailRect& r) {
    return std::isfinite(r.left) && std::isfinite(r.top) && std::isfinite(r.right) &&
           std::isfinite(r.bottom) && r.right > r.left && r.bottom > r.top;
}

class CompanionFlightTrail {
public:
    static constexpr std::size_t Capacity = 24;
    static constexpr std::uint64_t LifetimeMs = 2500;
    static constexpr std::uint64_t SampleIntervalMs = 100;
    static constexpr std::uint64_t MaxGapMs = 350;

    struct Sample {
        FlightTrailPoint point{};
        std::uint64_t projection{}, time{};
    };
    struct Snapshot {
        FlightTrailFrame frame;
        std::uint64_t epoch{};
        std::array<Sample, Capacity> samples{};
        std::size_t count{};
    };

    // Caller calibration in native map units. This catches large discontinuities, but a
    // smaller same-area teleport cannot be distinguished from normal motion by this helper.
    explicit CompanionFlightTrail(double max_step) : max_step(max_step) {}

    // Call on disable, loss of live state, or teardown, even when there is no replacement draw.
    void Retire() {
        if (!last) return;
        last.reset();
        samples = {};
        count = 0;
        if (++epoch == 0) ++epoch;
    }

    // Sole ordered producer; publication/reader synchronization is the caller's responsibility.
    // A redraw can change the viewport without breaking continuity in the map-plane basis.
    void Observe(const FlightTrailFrame& frame) {
        const auto& stamp = frame.stamp;
        if (!(max_step > 0) || !std::isfinite(max_step) || !TrailValid(frame)) {
            // No later retry may give this already-rejected frame different provenance.
            if (stamp.projection > highest_projection) highest_projection = stamp.projection;
            Retire();
            return;
        }
        if (stamp.projection <= highest_projection) {
            if (!last || !SameTrailStamp(last->stamp, stamp) || frame.scope != last->scope ||
                frame.player != last->player || frame.projected != last->projected ||
                frame.zoom != last->zoom || frame.scale != last->scale) Retire();
            return;
        }
        highest_projection = stamp.projection;
        if (stamp.produced_at_ms < latest_time) {
            Retire();
            return;
        }
        if (last && (last->scope != frame.scope || last->stamp.page != stamp.page ||
                     last->stamp.view != stamp.view || stamp.produced_at_ms - latest_time > MaxGapMs ||
                     std::hypot(frame.player[0] - last->player[0],
                                frame.player[1] - last->player[1]) > max_step)) Retire();
        latest_time = stamp.produced_at_ms;
        last = frame;
        while (count && latest_time - samples[0].time >= LifetimeMs) DropOldest();
        if (count && (latest_time - samples[count - 1].time < SampleIntervalMs ||
                      frame.player == samples[count - 1].point)) return;
        if (count == Capacity) DropOldest();
        samples[count++] = {frame.player, stamp.projection, latest_time};
    }

    // Detached value snapshot, intentionally independent of later recorder changes. The
    // renderer must also check the current epoch so retired paths cannot reappear.
    std::optional<Snapshot> Capture() const {
        if (!last) return {};
        return Snapshot{*last, epoch, samples, count};
    }
    std::uint64_t Epoch() const { return epoch; }

private:
    void DropOldest() {
        for (std::size_t i = 1; i < count; ++i) samples[i - 1] = samples[i];
        samples[--count] = {};
    }

    double max_step;
    std::optional<FlightTrailFrame> last;
    std::uint64_t epoch{1}, highest_projection{}, latest_time{};
    std::array<Sample, Capacity> samples{};
    std::size_t count{};
};

struct VisibleFlightTrail {
    std::array<FlightTrailPoint, CompanionFlightTrail::Capacity> dots{};
    std::size_t count{};
};

// Frame bounds include the entire bitmap after placement. Clip is the area actually drawn after
// header cropping and viewport clipping. Output is dots, never segments across any clipped gap.
inline VisibleFlightTrail ProjectFlightTrail(const CompanionFlightTrail::Snapshot& path,
                                            MarkerFrame displayed, MarkerFrame current,
                                            FlightTrailScope live_scope, std::uint64_t live_epoch,
                                            FlightTrailRect bounds, FlightTrailRect clip,
                                            std::uint64_t now) {
    VisibleFlightTrail out;
    const auto& frame = path.frame;
    if (!live_epoch || path.epoch != live_epoch || !TrailValid(frame) || frame.scope != live_scope ||
        !SameTrailStamp(frame.stamp, displayed) ||
        (current.projection == displayed.projection && !SameTrailStamp(current, displayed)) ||
        !MatchesMarkerFrame(frame.stamp, current, displayed.page, displayed.view,
                            displayed.projection, now) || path.count > path.samples.size() ||
        !TrailValidRect(bounds) || !TrailValidRect(clip)) return out;

    const double width = bounds.right - bounds.left, height = bounds.bottom - bounds.top;
    if (!std::isfinite(width) || !std::isfinite(height)) return out;
    const double center_x = bounds.left + width / 2, center_y = bounds.top + height / 2;
    const double ratio = frame.zoom * frame.scale / 20.0;
    std::uint64_t last_projection = 0, last_time = 0;
    for (std::size_t i = 0; i < path.count; ++i) {
        const auto& sample = path.samples[i];
        if (sample.time <= last_time || sample.projection <= last_projection ||
            !TrailFinite(sample.point) || sample.time > displayed.produced_at_ms ||
            sample.projection > displayed.projection ||
            (sample.projection == displayed.projection && sample.time != displayed.produced_at_ms))
            return {}; // Unknown or pooled metadata must not show a partial mixed path.
        last_time = sample.time;
        last_projection = sample.projection;
        if (sample.projection == displayed.projection || sample.point == frame.player ||
            now - sample.time >= CompanionFlightTrail::LifetimeMs) continue;
        const double x = center_x + (frame.projected[0] + (sample.point[0] - frame.player[0])) * ratio * width;
        const double y = center_y - (frame.projected[1] + (sample.point[1] - frame.player[1])) * ratio * width;
        if (!std::isfinite(x) || !std::isfinite(y)) return {};
        if (x >= bounds.left && x < bounds.right && y >= bounds.top && y < bounds.bottom &&
            x >= clip.left && x < clip.right && y >= clip.top && y < clip.bottom)
            out.dots[out.count++] = {x, y};
    }
    return out;
}

} // namespace Gr2Port::PlayerControl::Detail
