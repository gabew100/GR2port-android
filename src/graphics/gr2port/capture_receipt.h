// SPDX-FileCopyrightText: Copyright 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include "graphics/gr2port/companion_picture_readiness.h"

#include <atomic>
#include <chrono>
#include <cstdint>
#include <mutex>
#include <optional>
#include <string>
#include <utility>

namespace Gr2Port::Screenshot::Detail {

/// One explicit save at a time, independent of the disposable preview streams.
/// A replacement presentation can reattach to the receipt without submitting another save.
class CaptureReceipt {
public:
    using Id = std::uint64_t;
    using Clock = std::chrono::steady_clock;

    Id Request(CompanionPicture::Source request, Clock::time_point now = Clock::now()) {
        const std::lock_guard lock(mutex);
        Expire(now);
        if (phase != Phase::Done || !request.epoch || !request.produced_at_ms) return 0;
        requested = request;
        ++id;
        phase = Phase::Queued;
        filename.clear();
        deadline = now + std::chrono::seconds(10);
        pending.store(true, std::memory_order_relaxed);
        return id;
    }

    // Render-side hint only. Queued and Claim still validate the receipt under the lock.
    bool HasPending() const { return pending.load(std::memory_order_relaxed); }

    Id Latest() const {
        const std::lock_guard lock(mutex);
        return id;
    }

    Id Queued(CompanionPicture::Source picture, Clock::time_point now = Clock::now()) {
        const std::lock_guard lock(mutex);
        Expire(now);
        return CanClaim(picture) ? id : 0;
    }

    bool Claim(Id expected, CompanionPicture::Source picture,
               Clock::time_point now = Clock::now()) {
        const std::lock_guard lock(mutex);
        Expire(now);
        if (expected != id || !CanClaim(picture)) return false;
        phase = Phase::Readback;
        pending.store(false, std::memory_order_relaxed);
        return true;
    }

    bool BeginWrite(Id expected, Clock::time_point now = Clock::now()) {
        const std::lock_guard lock(mutex);
        Expire(now);
        if (expected != id || phase != Phase::Readback) return false;
        // Do not expire a write in progress: a retry could otherwise produce duplicate files.
        phase = Phase::Writing;
        return true;
    }

    void Fail(Id expected) {
        const std::lock_guard lock(mutex);
        if (expected && expected == id && phase != Phase::Done) {
            phase = Phase::Done;
            pending.store(false, std::memory_order_relaxed);
        }
    }

    void Saved(Id expected, std::string leaf) {
        const std::lock_guard lock(mutex);
        if (expected != id || phase != Phase::Writing) return;
        filename = std::move(leaf);
        phase = Phase::Done;
    }

    // null = pending, empty = failed or unknown, otherwise the confirmed filename.
    std::optional<std::string> Poll(Id expected, Clock::time_point now = Clock::now()) {
        const std::lock_guard lock(mutex);
        Expire(now);
        if (!expected || expected != id) return std::string{};
        if (phase != Phase::Done) return std::nullopt;
        return filename;
    }

private:
    enum class Phase { Done, Queued, Readback, Writing };
    bool CanClaim(CompanionPicture::Source picture) const {
        // Ignore buffered frames and ties in the boot clock. A newer render submission
        // does not imply a newer source picture.
        return phase == Phase::Queued && requested.epoch == picture.epoch &&
               picture.produced_at_ms > requested.produced_at_ms;
    }
    void Expire(Clock::time_point now) {
        if ((phase == Phase::Queued || phase == Phase::Readback) && now >= deadline) {
            phase = Phase::Done;
            pending.store(false, std::memory_order_relaxed);
        }
    }
    mutable std::mutex mutex;
    std::atomic<bool> pending{false};
    Phase phase = Phase::Done;
    Clock::time_point deadline{};
    Id id = 0;
    CompanionPicture::Source requested{};
    std::string filename;
};

} // namespace Gr2Port::Screenshot::Detail
