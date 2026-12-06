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
    std::uint64_t inspector_ticket{}; // Optional opaque process-local observation; never an address.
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

struct LiveMapMarker {
    bool readable;
    std::optional<MapMarkerIdentity> selectable;
};

// One positive match is not enough until the rest of the eligible set is readable.
template <typename ReadMarker>
bool HasUniqueLiveMapMarker(std::size_t count, MapMarkerIdentity identity, ReadMarker read) {
    if (count > ProjectedMarkerSourceLimit) return false;
    bool found = false;
    for (std::size_t i = 0; i < count; ++i) {
        const auto marker = read(i);
        if (!marker.readable) return false;
        if (marker.selectable != identity) continue;
        if (found) return false;
        found = true;
    }
    return found;
}

enum class MapMarkerTapResult { Unavailable, Miss, Applied };

// Select the same hit geometry as the visible legacy markers (including icon offset), but
// never turn ambiguous or incomplete evidence into a different action. The live check and
// guest setter are both deferred; the setter is reachable only after the exact pair is unique.
template <typename MatchLive, typename SetWaypoint>
MapMarkerTapResult ApplyDisplayedMapMarkerTap(bool complete, std::span<const ProjectedMapMarker> copy,
                                            std::array<float, 2> point, float radius,
                                            MatchLive match, SetWaypoint set_waypoint) {
    if (!complete || copy.size() > ProjectedMarkerSourceLimit || !std::isfinite(point[0]) ||
        !std::isfinite(point[1]) || !std::isfinite(radius) || radius <= 0.f)
        return MapMarkerTapResult::Unavailable;

    const ProjectedMapMarker* nearest = nullptr;
    float best = radius * radius;
    bool tied = false;
    for (const auto& marker : copy) {
        if (!std::isfinite(marker.point[0]) || !std::isfinite(marker.point[1]))
            return MapMarkerTapResult::Unavailable;
        const float dx = marker.point[0] - point[0];
        const float dy = std::min(std::abs(marker.point[1] - point[1]),
                                  std::abs(marker.point[1] - .018f - point[1]));
        const float distance = dx * dx + dy * dy;
        if (distance < best) {
            best = distance;
            nearest = &marker;
            tied = false;
        } else if (nearest && distance == best) {
            tied = true;
        }
    }
    if (!nearest) return MapMarkerTapResult::Miss;
    const auto identity = nearest->marker;
    if (tied || std::ranges::count(copy, identity, &ProjectedMapMarker::marker) != 1 ||
        !match(identity) || !set_waypoint(identity))
        return MapMarkerTapResult::Unavailable;
    return MapMarkerTapResult::Applied;
}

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
