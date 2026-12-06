// SPDX-FileCopyrightText: Copyright 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <cstdint>

namespace Gr2Port {

// Callers serialize these operations with the actual press commit. Foreground game
// input has its own epoch, which does not change when only the Companion tab changes.
class CompanionCameraCommands {
public:
    void SetActive(bool value) {
        if (value && !active) ++generation;
        active = value;
    }

    bool Active() const { return active; }
    std::uint64_t Current() const { return active ? generation : 0; }
    bool Accepts(std::uint64_t ticket) const { return ticket && ticket == Current(); }

    bool AcceptsResult(std::uint64_t tab, std::uint64_t foreground,
                       std::uint64_t current_foreground) const {
        return Accepts(tab) && foreground && foreground == current_foreground;
    }

    // The caller holds the tab lock; applyForeground serializes the actual mutation
    // with pausing or retiring the presentation, rather than just sampling the epoch.
    template <typename ApplyForeground>
    bool Commit(std::uint64_t tab, std::uint64_t foreground, ApplyForeground applyForeground) const {
        return Accepts(tab) && foreground && applyForeground(foreground);
    }

private:
    std::uint64_t generation = 0;
    bool active = false;
};

} // namespace Gr2Port
