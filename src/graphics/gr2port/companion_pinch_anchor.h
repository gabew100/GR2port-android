// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <cmath>
#include <optional>

namespace Gr2Port::PlayerControl::Detail {

// District map only. Focal points are measured from the center of the full
// mapped drawable, in drawable widths on BOTH axes; positive Y points down.
// Checking that a touch hits its visible clip is the caller's responsibility.
class DistrictPinchAnchor {
public:
    struct Point { float x, y; };
    struct Result {
        Point pan;
        bool clamped_x, clamped_y;
    };

    static std::optional<DistrictPinchAnchor> Pin(Point pan, Point focus,
                                                  float actual_zoom, float district_scale) {
        const auto units = Units(actual_zoom, district_scale);
        if (!Finite(pan) || !Finite(focus) || !units) return {};
        return DistrictPinchAnchor(pan, focus, *units);
    }

    // Use the zoom the game actually accepted, not the requested zoom. Always
    // solve against gesture-start state, even after an axis reached its limit.
    // A zero limit locks just that axis; a negative or nonfinite limit is invalid.
    std::optional<Result> Solve(Point focus, float actual_zoom, float district_scale,
                                Point pan_limits) const {
        const auto units = Units(actual_zoom, district_scale);
        if (!units || !Finite(focus) || !Finite(pan_limits) ||
            pan_limits.x < 0.f || pan_limits.y < 0.f) return {};

        // Match the signed district drag/projection, retaining guard precision
        // for the difference. Equal old/new f*u cancels before adding pan.
        const double x = start_pan.x + (focus.x * *units - start_focus.x * start_units);
        const double y = start_pan.y - (focus.y * *units - start_focus.y * start_units);
        const double lx = pan_limits.x, ly = pan_limits.y;
        const double clipped_x = std::clamp(x, -lx, lx), clipped_y = std::clamp(y, -ly, ly);
        return Result{{static_cast<float>(clipped_x), static_cast<float>(clipped_y)},
                      x != clipped_x, y != clipped_y};
    }

private:
    DistrictPinchAnchor(Point pan, Point focus, double units)
        : start_pan(pan), start_focus(focus), start_units(units) {}
    static bool Finite(Point point) { return std::isfinite(point.x) && std::isfinite(point.y); }
    static std::optional<double> Units(float zoom, float scale) {
        if (!std::isfinite(zoom) || !std::isfinite(scale) || zoom <= 0.f || scale <= 0.f)
            return {};
        // Reflect the range of the real float projection and its inverse.
        const float combined = zoom * scale;
        if (!std::isfinite(combined) || combined / 20.f <= 0.f) return {};
        const float units = 20.f / combined;
        if (!std::isfinite(units) || units <= 0.f) return {};
        return units;
    }

    Point start_pan, start_focus;
    double start_units;
};

} // namespace Gr2Port::PlayerControl::Detail
