// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <cstdint>

namespace Gr2Port::CompanionMapPreview {

struct Extent {
    std::uint32_t width{}, height{};
};

namespace Detail {
// ceil((product / divisor) * (num / den)), bounded before multiplication. The two
// FIT factors are >= 1; product is a product of two 32-bit dimensions. Splitting
// off the quotient keeps even the district's factor of 50 inside uint64_t.
constexpr std::uint32_t FitAxis(std::uint64_t product, std::uint32_t divisor,
                                std::uint32_t num, std::uint32_t den, std::uint32_t limit) {
    const auto whole = product / divisor;
    if (whole >= limit) return limit;
    const auto scaled = whole * num + ((product % divisor) * num + divisor - 1) / divisor;
    return static_cast<std::uint32_t>(std::min<std::uint64_t>(limit, (scaled + den - 1) / den));
}
} // namespace Detail

// Dedicated map only. The consumer supplies the measured NativeMapView pixel size,
// not the entire display; pass zero if hidden/unmeasured. crop_header means the
// current frame uses the district top trim (not merely that the device has two screens).
constexpr Extent ChooseExtent(Extent source, std::int32_t view_width, std::int32_t view_height,
                              bool crop_header) {
    if (!source.width || !source.height) return {};
    const auto w = std::min(source.width, std::uint32_t{1280});
    const auto h = static_cast<std::uint32_t>(std::max<std::uint64_t>(
        1, static_cast<std::uint64_t>(source.height) * w / source.width));
    if (view_width <= 0 || view_height <= 0) return {w, h}; // Legacy full-frame limit.

    // NativeMapView.fitFrame draws the *full* bitmap at the smaller of the two fit
    // scales: 1.25 * viewWidth / sourceWidth and viewHeight / visibleSourceHeight.
    // District hides 18% from the top AFTER mapping. Don't stretch the source into
    // the clip: the dedicated preview also supplies the native-map input geometry.
    // Round both axes independently upward from that SAME scale (one-pixel buckets),
    // so tiny/narrow images cannot magnify an earlier width rounding into a huge
    // height error. Keep the old ceiling on both axes and never upscale the source.
    const auto fit = [&](std::uint32_t axis, std::uint32_t limit) {
        const auto x = Detail::FitAxis(static_cast<std::uint64_t>(view_width) * axis,
                                       source.width, 5, 4, limit);
        const auto y = Detail::FitAxis(static_cast<std::uint64_t>(view_height) * axis,
                                       source.height, crop_header ? 50 : 1,
                                       crop_header ? 41 : 1, limit);
        return std::min(x, y);
    };
    return {fit(source.width, w), fit(source.height, h)};
}

} // namespace Gr2Port::CompanionMapPreview
