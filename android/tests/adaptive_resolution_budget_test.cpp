// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/adaptive_resolution_budget.h"

using Gr2Port::AdaptiveResolutionBudget::Samples;
using Gr2Port::AdaptiveResolutionBudget::Tier;

constexpr double Budget = 1000.0 / 30;

constexpr bool SwitchesAfter(Tier start, Tier end, unsigned frames, double ms, bool middle = true,
                             bool adaptive_720p = true) {
    Samples s;
    for (unsigned i = 1; i < frames; ++i) {
        if (s.Next(start, adaptive_720p, middle, ms, Budget) != start) {
            return false;
        }
    }
    return s.Next(start, adaptive_720p, middle, ms, Budget) == end;
}

constexpr bool HoldsFullAcrossIsolatedSpikes() {
    Samples s;
    for (int i = 0; i < 120; ++i) {
        if (s.Next(Tier::Full, true, true, 32.4, Budget) != Tier::Full ||
            s.Next(Tier::Full, true, true, 42.0, Budget) != Tier::Full) {
            return false;
        }
    }
    return true;
}

static_assert(HoldsFullAcrossIsolatedSpikes());
static_assert(SwitchesAfter(Tier::Full, Tier::Middle, 8, 35.0));
static_assert(SwitchesAfter(Tier::Full, Tier::Low, 3, 40.0));
static_assert(SwitchesAfter(Tier::Middle, Tier::Low, 8, 34.0));
static_assert(SwitchesAfter(Tier::Middle, Tier::Low, 3, 36.0));
static_assert(SwitchesAfter(Tier::Low, Tier::Middle, 90, 25.0));
static_assert(SwitchesAfter(Tier::Middle, Tier::Full, 90, 23.0));
static_assert(SwitchesAfter(Tier::Low, Tier::Full, 90, 22.0, false));
static_assert(SwitchesAfter(Tier::Full, Tier::Low, 4, 32.4, false, false));
