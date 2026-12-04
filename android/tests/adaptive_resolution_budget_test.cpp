// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/adaptive_resolution_budget.h"

using Gr2Port::AdaptiveResolutionBudget::Samples;

constexpr auto Budget = 1000.0 / 30;

constexpr bool Keeps720pOnBudget() {
    Samples s;
    for (int i = 0; i < 120; ++i) {
        if (s.ShouldSwitch(false, true, 32.4, Budget)) {
            return false;
        }
    }
    // An isolated slow frame, even a very slow one, should not lower resolution.
    return !s.ShouldSwitch(false, true, 46.0, Budget) &&
           !s.ShouldSwitch(false, true, 32.4, Budget);
}

constexpr bool SwitchesOnlyAfter(unsigned frames, bool lower, bool prefer_high, double ms) {
    Samples s;
    for (unsigned i = 1; i < frames; ++i) {
        if (s.ShouldSwitch(lower, prefer_high, ms, Budget)) {
            return false;
        }
    }
    return s.ShouldSwitch(lower, prefer_high, ms, Budget) &&
           !s.ShouldSwitch(lower, prefer_high, ms, Budget);
}

constexpr bool SeparateSpikesDoNotAccumulate() {
    Samples s;
    for (int i = 0; i < 20; ++i) {
        if (s.ShouldSwitch(false, true, 37.0, Budget) ||
            s.ShouldSwitch(false, true, 38.0, Budget) ||
            s.ShouldSwitch(false, true, 32.0, Budget)) {
            return false;
        }
    }
    return true;
}

static_assert(Keeps720pOnBudget());
static_assert(SeparateSpikesDoNotAccumulate());
static_assert(SwitchesOnlyAfter(8, false, true, 34.0));
static_assert(SwitchesOnlyAfter(3, false, true, 38.0));
static_assert(SwitchesOnlyAfter(90, true, true, 22.0));
static_assert(SwitchesOnlyAfter(4, false, false, 32.4));
