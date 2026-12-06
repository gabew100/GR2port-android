// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <span>

namespace Gr2Port::PlayerControl {

// The pair is the game's marker identity, scoped to a page generation. Neither word is a
// guest address, a mission ID or an index into the returned list.
struct MapMarkerIdentity {
    std::uint32_t first, second;
    bool operator==(const MapMarkerIdentity&) const = default;
};

struct ProjectedMapMarker {
    MapMarkerIdentity marker;
    // Relative to the map center, both axes in map viewport widths; positive y is down.
    std::array<float, 2> point;
};

struct ProjectedMarkerSnapshot {
    static constexpr std::size_t Capacity = 128;
    std::uint64_t page{}, view{}, projection{}, produced_at_ms{};
    std::array<ProjectedMapMarker, Capacity> markers{};
    std::size_t count{};
    bool ambiguous{}; // Every occurrence of each duplicate identity was omitted.
    bool truncated{}; // More than Capacity unambiguous eligible entries existed.
};

namespace Detail {
struct MarkerFrame {
    std::uint64_t page, view, projection, produced_at_ms;
    bool district;
};

constexpr std::uint64_t ProjectedMarkerMaxAgeMs = 500;
constexpr std::size_t ProjectedMarkerSourceLimit = 512;

constexpr bool MatchesMarkerFrame(MarkerFrame shown, MarkerFrame current, std::uint64_t page,
                                  std::uint64_t view, std::uint64_t projection, std::uint64_t now) {
    return page && view && projection && shown.district && current.district && shown.page == page &&
           current.page == page && shown.view == view && current.view == view &&
           shown.projection == projection && current.projection >= projection && shown.produced_at_ms &&
           current.produced_at_ms >= shown.produced_at_ms && now >= current.produced_at_ms &&
           now - shown.produced_at_ms < ProjectedMarkerMaxAgeMs;
}

// Sort only the caller's private bounded copy, not the producer's draw-order list. Checking the
// entire source before truncation prevents an off-list duplicate from masquerading as a unique ID.
inline std::optional<ProjectedMarkerSnapshot> SummarizeProjectedMarkers(
    MarkerFrame frame, std::span<ProjectedMapMarker> copy) {
    if (copy.size() > ProjectedMarkerSourceLimit) return {};
    for (const auto& entry : copy) {
        if (!std::isfinite(entry.point[0]) || !std::isfinite(entry.point[1])) return {};
    }
    std::sort(copy.begin(), copy.end(), [](const auto& a, const auto& b) {
        return a.marker.first != b.marker.first ? a.marker.first < b.marker.first
                                                : a.marker.second < b.marker.second;
    });
    ProjectedMarkerSnapshot out{};
    out.page = frame.page;
    out.view = frame.view;
    out.projection = frame.projection;
    out.produced_at_ms = frame.produced_at_ms;
    for (std::size_t i = 0; i < copy.size();) {
        std::size_t next = i + 1;
        while (next < copy.size() && copy[next].marker == copy[i].marker) ++next;
        if (next != i + 1) out.ambiguous = true;
        else if (out.count < out.Capacity) out.markers[out.count++] = copy[i];
        else out.truncated = true;
        i = next;
    }
    return out;
}
} // namespace Detail
} // namespace Gr2Port::PlayerControl
