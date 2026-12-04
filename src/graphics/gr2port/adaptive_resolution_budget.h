// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

namespace Gr2Port::AdaptiveResolutionBudget {

enum class Tier : unsigned { Full, Low, Middle };

struct Samples {
    constexpr Tier Next(Tier tier, bool adaptive_720p, bool middle, double gpu_ms,
                        double budget) {
        const bool low = tier == Tier::Low;
        const bool full = tier == Tier::Full;
        // Low -> Middle has a much smaller pixel-count increase than Middle -> Full.
        const double recovery = !middle ? 0.69 : low ? 0.78 : 0.72;
        const double drop = adaptive_720p ? 1.0 : 0.96;
        const bool crosses = low                  ? gpu_ms < recovery * budget
                             : gpu_ms > drop * budget;
        sustained = crosses ? sustained + 1 : 0;
        below_middle = tier == Tier::Middle && gpu_ms < recovery * budget
                           ? below_middle + 1
                           : 0;
        const double severe_overrun = middle && full ? 1.18 : 1.05;
        severe = adaptive_720p && !low && gpu_ms > severe_overrun * budget ? severe + 1 : 0;

        if (low && sustained >= 90u) {
            return Switch(middle ? Tier::Middle : Tier::Full);
        }
        if (below_middle >= 90u) {
            return Switch(Tier::Full);
        }
        // Skip Middle only when the overrun is sustained and large.
        if (severe >= 3u) {
            return Switch(Tier::Low);
        }
        if (!low && sustained >= (adaptive_720p ? 8u : 4u)) {
            return Switch(full && middle ? Tier::Middle : Tier::Low);
        }
        return tier;
    }

private:
    constexpr Tier Switch(Tier next) {
        sustained = 0;
        severe = 0;
        below_middle = 0;
        return next;
    }
    unsigned sustained = 0;
    unsigned severe = 0;
    unsigned below_middle = 0;
};

} // namespace Gr2Port::AdaptiveResolutionBudget
