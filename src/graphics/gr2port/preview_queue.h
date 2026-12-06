// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <optional>
#include <utility>

namespace Gr2Port::Screenshot {

enum class PreviewOwner { Camera, PauseMap, CompanionMap };

// Physical dimensions of the Companion map surface, not the device or game resolution.
struct MapPreviewSizeHint {
    std::int32_t width = 0;
    std::int32_t height = 0;
    bool crop_header = false;
};

namespace Detail {

struct PreviewTicket {
    PreviewOwner owner;
    std::uint64_t id;
    MapPreviewSizeHint map_hint{};
};

struct PreviewCopyPlan {
    std::optional<PreviewTicket> preview;
    bool save = false;
};

/// Latest-only, individually cancellable preview streams sharing one GPU readback slot.
template <class PixelFrame>
class PreviewQueue {
public:
    std::uint64_t Request(PreviewOwner owner, MapPreviewSizeHint map_hint = {},
                          std::uint64_t requested_at_ms = 0) {
        std::lock_guard lock(mutex);
        if (owner == PreviewOwner::PauseMap && !requested_at_ms)
            return 0;
        const std::uint64_t id = ++sequence;
        channels[Index(owner)] = {.latest = id, .pending = id,
                                   .map_hint = owner == PreviewOwner::CompanionMap ? map_hint
                                                                                 : MapPreviewSizeHint{},
                                   .requested_at_ms = requested_at_ms,
                                   .ready = std::nullopt};
        pending_owners.fetch_or(Bit(owner), std::memory_order_relaxed);
        return id;
    }

    void Cancel(PreviewOwner owner) {
        std::lock_guard lock(mutex);
        channels[Index(owner)] = {};
        pending_owners.fetch_and(~Bit(owner), std::memory_order_relaxed);
    }

    // Render-side hints only. Plan still checks the actual queue under its lock.
    bool HasPending(PreviewOwner owner) const {
        return (pending_owners.load(std::memory_order_relaxed) & Bit(owner)) != 0;
    }

    bool HasPending() const { return pending_owners.load(std::memory_order_relaxed) != 0; }

    PreviewCopyPlan Plan(bool picture_available, bool companion_available, bool save_pending,
                         std::uint64_t picture_at_ms) {
        std::lock_guard lock(mutex);
        const bool can_save = picture_available && save_pending;
        // A dedicated map copy and a saved picture cannot share a slot. In the presence
        // of both, let a map go first, then guarantee a slot for the save next time.
        const bool defer_map = can_save && last_copy_was_companion;
        PreviewCopyPlan result;
        for (std::size_t step = 0; step < channels.size(); ++step) {
            const std::size_t index = (next_owner + step) % channels.size();
            const auto owner = static_cast<PreviewOwner>(index);
            const bool companion = owner == PreviewOwner::CompanionMap;
            auto& channel = channels[index];
            // A buffered gameplay packet must not satisfy a newly opened pause-map view.
            // Equal millisecond stamps cannot establish which came first.
            const bool fresh_picture =
                picture_available && picture_at_ms &&
                (owner != PreviewOwner::PauseMap || picture_at_ms > channel.requested_at_ms);
            if (channel.pending &&
                (companion ? companion_available && !defer_map : fresh_picture)) {
                result.preview = PreviewTicket{owner, std::exchange(channel.pending, 0),
                                               channel.map_hint};
                pending_owners.fetch_and(~Bit(owner), std::memory_order_relaxed);
                next_owner = (index + 1) % channels.size();
                break;
            }
        }
        const bool copy_map = result.preview && result.preview->owner == PreviewOwner::CompanionMap;
        result.save = can_save && !copy_map;
        if (result.preview || result.save)
            last_copy_was_companion = copy_map;
        return result;
    }

    bool IsCurrent(PreviewTicket ticket) {
        std::lock_guard lock(mutex);
        return IsCurrentLocked(ticket);
    }

    bool Publish(PreviewTicket ticket, PixelFrame frame) {
        std::lock_guard lock(mutex);
        if (!IsCurrentLocked(ticket))
            return false;
        channels[Index(ticket.owner)].ready = std::move(frame);
        return true;
    }

    std::optional<PixelFrame> Take(PreviewOwner owner, std::uint64_t id) {
        std::lock_guard lock(mutex);
        if (!IsCurrentLocked({owner, id}))
            return std::nullopt;
        return std::exchange(channels[Index(owner)].ready, std::nullopt);
    }

private:
    struct Channel {
        std::uint64_t latest = 0;
        std::uint64_t pending = 0;
        MapPreviewSizeHint map_hint{};
        std::uint64_t requested_at_ms = 0;
        std::optional<PixelFrame> ready;
    };

    static constexpr std::size_t Index(PreviewOwner owner) {
        return static_cast<std::size_t>(owner);
    }

    static constexpr unsigned Bit(PreviewOwner owner) { return 1u << Index(owner); }

    bool IsCurrentLocked(PreviewTicket ticket) const {
        return ticket.id && channels[Index(ticket.owner)].latest == ticket.id;
    }

    std::mutex mutex;
    std::atomic<unsigned> pending_owners{0};
    std::array<Channel, Index(PreviewOwner::CompanionMap) + 1> channels{};
    std::uint64_t sequence = 0;
    std::size_t next_owner = 0;
    bool last_copy_was_companion = false;
};

} // namespace Detail
} // namespace Gr2Port::Screenshot
