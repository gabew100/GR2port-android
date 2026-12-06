// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <mutex>

namespace Gr2Port::CompanionPicture {

struct Source {
    std::uint64_t epoch{}, produced_at_ms{};
};

// The capture must start and finish in the same foreground/presentation session.
// Keep the capture start time: staging or replaying a kept packet cannot make it younger.
constexpr Source PublishedSource(Source start, std::uint64_t publish_epoch) {
    return start.epoch && start.epoch == publish_epoch ? start : Source{};
}

// The Vulkan viewport can be Y-flipped. The UI scissor is the entire target.
inline bool TouchesTarget(float x, float y, float w, float h,
                          std::uint32_t width, std::uint32_t height) {
    return std::isfinite(x) && std::isfinite(y) && std::isfinite(w) && std::isfinite(h) &&
           width && height && w > 0 && h != 0 && x < static_cast<float>(width) && x + w > 0 &&
           std::min(y, y + h) < static_cast<float>(height) && std::max(y, y + h) > 0;
}

// Called after a real UI batch was recorded. Inspect only its initialized commands and stop
// at the first drawable primitive (all admitted pipelines use triangle lists or strips).
template <typename Read>
bool NonemptyPictureRun(std::uint32_t target, std::uint32_t picture, std::uint32_t first,
                        std::uint32_t count, std::uint32_t draws, Read read) {
    if (target != picture || first >= draws || count > draws - first) return false;
    for (std::uint32_t i = 0; i < count; ++i) {
        const auto cmd = read(first + i);
        if (cmd.vertex_count >= 3 && cmd.instance_count) return true;
    }
    return false;
}

// This is renderer evidence, not a promise that a particular gameplay input is allowed,
// a readback completed, or the display presented the image.
class Heartbeat {
public:
    void Submitted(Source source, std::uint64_t frame, bool wrote_picture,
                   std::uint64_t current_epoch) {
        if (!wrote_picture || !frame || !source.produced_at_ms ||
            !source.epoch || source.epoch != current_epoch) return;
        std::lock_guard lock(mutex);
        if (source.epoch < latest.epoch ||
            (source.epoch == latest.epoch &&
             (frame <= latest_frame || source.produced_at_ms < latest.produced_at_ms))) return;
        latest = source;
        latest_frame = frame;
    }

    std::uint64_t ProducedAtMs(std::uint64_t current_epoch) const {
        std::lock_guard lock(mutex);
        return current_epoch && current_epoch == latest.epoch ? latest.produced_at_ms : 0;
    }

private:
    mutable std::mutex mutex;
    Source latest{};
    std::uint64_t latest_frame{};
};

#ifdef __ANDROID__
// CLOCK_BOOTTIME milliseconds of the last successfully submitted, recorded game-picture
// write in this session; 0 means unavailable. The reader must also enforce its age limit.
std::uint64_t ProducedAtMs(std::uint64_t current_epoch);
#endif

} // namespace Gr2Port::CompanionPicture
