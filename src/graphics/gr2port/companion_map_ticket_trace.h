// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <array>
#include <charconv>
#include <cstdint>
#include <limits>
#include <optional>
#include <string_view>
#include <system_error>
#include "graphics/gr2port/preview_queue.h"

#if defined(__ANDROID__) && defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
#include <android/trace.h>
#endif

namespace Gr2Port::Screenshot::Detail {

constexpr const char* MapQueueSection(PreviewOwner owner) {
    switch (owner) {
    case PreviewOwner::CompanionMap: return "GR2MapQueueDedicated";
    case PreviewOwner::PauseMap: return "GR2MapQueuePause";
    default: return nullptr;
    }
}

constexpr std::string_view MapFencePrefix(PreviewOwner owner) {
    switch (owner) {
    case PreviewOwner::CompanionMap: return "GR2MapFenceObservedDedicated=";
    case PreviewOwner::PauseMap: return "GR2MapFenceObservedPause=";
    default: return {};
    }
}

// IDs cross JNI as jlong, and Perfetto uses signed SQLite integers. Keep names
// short, canonical, and limited to the process-local ticket (not guest data).
inline std::optional<std::array<char, 64>> MapTicketLabel(std::string_view prefix,
                                                          std::uint64_t id) {
    std::array<char, 64> text{};
    if (prefix.empty() || prefix.size() >= text.size() - 1 || !id ||
        id > std::uint64_t(std::numeric_limits<std::int64_t>::max()))
        return std::nullopt;
    const auto position = std::copy(prefix.begin(), prefix.end(), text.data());
    const auto converted = std::to_chars(position, text.data() + text.size() - 1, id);
    if (converted.ec != std::errc{}) return std::nullopt;
    *converted.ptr = 0;
    return text;
}

#if defined(__ANDROID__) && defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
class ScopedMapTicketTrace {
public:
    explicit ScopedMapTicketTrace(const char* label) : active(label && ATrace_isEnabled()) {
        if (active) ATrace_beginSection(label);
    }
    ~ScopedMapTicketTrace() {
        if (active) ATrace_endSection();
    }
    ScopedMapTicketTrace(const ScopedMapTicketTrace&) = delete;
    ScopedMapTicketTrace& operator=(const ScopedMapTicketTrace&) = delete;

    bool Active() const { return active; }

private:
    const bool active;
};

// Within a caller's enclosing span, or standalone for a fence observation.
inline void TraceMapTicket(std::string_view prefix, std::uint64_t id) {
    if (const auto name = MapTicketLabel(prefix, id)) {
        ATrace_beginSection(name->data());
        ATrace_endSection();
    }
}
#endif

} // namespace Gr2Port::Screenshot::Detail
