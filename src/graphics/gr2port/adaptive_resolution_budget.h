// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

namespace Gr2Port::AdaptiveResolutionBudget {

struct Samples {
    constexpr bool ShouldSwitch(bool lower, bool prefer_high, double gpu_ms, double budget) {
        const double threshold = lower ? 0.69 : (prefer_high ? 1.0 : 0.96);
        const bool crosses = lower ? gpu_ms < threshold * budget : gpu_ms > threshold * budget;
        sustained = crosses ? sustained + 1 : 0;
        severe = prefer_high && !lower && gpu_ms > 1.05 * budget ? severe + 1 : 0;

        if (sustained >= (lower ? 90u : (prefer_high ? 8u : 4u)) || severe >= 3u) {
            sustained = 0;
            severe = 0;
            return true;
        }
        return false;
    }

private:
    unsigned sustained = 0;
    unsigned severe = 0;
};

} // namespace Gr2Port::AdaptiveResolutionBudget
