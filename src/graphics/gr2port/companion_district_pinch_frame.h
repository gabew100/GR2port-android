// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <optional>

#include "graphics/gr2port/companion_projected_markers.h"

namespace Gr2Port::PlayerControl {

// Values sampled from the dedicated District page after the native page update/draw, never
// guest pointers or a requested zoom. A displayed frame may lag the latest native draw.
struct DisplayedDistrictPinchFrame {
    std::uint64_t page, view, projection, produced_at_ms, session;
    std::array<float, 2> pan, limits;
    float zoom, district_scale;
};

namespace Detail {
inline constexpr float DistrictExtensionMinZoom = 1.4f, DistrictExtensionMaxZoom = 6.4f;

// The caller provides the discrete surface identity too: World, Quick and Marker submenus
// must never enter the District input path, even when an old district slot still exists.
inline std::optional<DisplayedDistrictPinchFrame> CaptureDistrictPinchFrame(
    MarkerFrame drawn, unsigned surface, std::uint64_t session, std::array<float, 2> pan,
    std::array<float, 2> limits, float zoom, float scale) {
    if (surface != 1 || !drawn.district || !drawn.page || !drawn.view || !drawn.projection ||
        !drawn.produced_at_ms || !session || !std::isfinite(zoom) ||
        zoom < DistrictExtensionMinZoom || zoom > DistrictExtensionMaxZoom ||
        !std::isfinite(scale) || scale <= 0.f) return {};
    const float combined = zoom * scale;
    if (!std::isfinite(combined) || combined / 20.f <= 0.f || !std::isfinite(20.f / combined))
        return {};
    for (std::size_t i = 0; i < pan.size(); ++i) {
        // A centered/following camera can transiently lie outside native drag bounds.
        // Do not start a gesture that would snap its initial picture on first movement.
        if (!std::isfinite(pan[i]) || !std::isfinite(limits[i]) ||
            limits[i] < 0.f || std::abs(pan[i]) > limits[i]) return {};
    }
    return DisplayedDistrictPinchFrame{drawn.page, drawn.view, drawn.projection,
                                      drawn.produced_at_ms, session, pan, limits, zoom, scale};
}

inline bool MatchesDistrictPinchFrame(const DisplayedDistrictPinchFrame& shown,
                                      MarkerFrame current, std::uint64_t page, std::uint64_t view,
                                      std::uint64_t projection, std::uint64_t session,
                                      std::uint64_t now) {
    return session && session == shown.session &&
           MatchesMarkerFrame({shown.page, shown.view, shown.projection, shown.produced_at_ms, true},
                              current, page, view, projection, now);
}
} // namespace Detail
} // namespace Gr2Port::PlayerControl
