// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include "common/types.h"

#ifdef __ANDROID__
#include <optional>
#include <string>
#include <vector>
#include "graphics/gr2port/companion_picture_readiness.h"
#include "graphics/gr2port/preview_queue.h"
#endif
#include "graphics/gr2port/memory.h"
#include "graphics/gr2port/scene.h"

// Screenshots: the frame's back buffer, the game's picture with its screen drawing and without
// GR2port's own windows over it, saved as a PNG in the user folder's screenshots folder. Taking one
// plays the camera shutter of the game's photo mode, from the game's own sounds.
namespace Gr2Port::Screenshot {

/// Once the game's code is the expected code: lets a screenshot play the shutter.
void Install();

/// Any thread: asks for a screenshot of the next frame the renderer draws, and for its shutter.
void Request();

#ifdef __ANDROID__
/// Explicit port PNG save, independent of camera/map previews. Zero means busy.
u64 RequestCompanionSave(u64 picture_epoch);
u64 LatestCompanionSave();
/// null = pending; empty = failed; otherwise a filename (never an absolute path).
std::optional<std::string> CompanionSaveResult(u64 request);

struct Preview {
    u32 width;
    u32 height;
    std::vector<u8> rgba;
    // Dedicated map identity from the exact scene packet copied by the GPU.
    std::optional<Scene::CompanionMapFrameStamp> companion_map_stamp;
    CompanionPicture::Source picture_source{};
};

// Requests a single readback without saving a screenshot or playing a sound.
u64 RequestPreview(PreviewOwner owner, MapPreviewSizeHint map_hint = {});
/// Retires this owner's queued, submitted, or ready preview, not an explicit saved screenshot.
void CancelPreview(PreviewOwner owner);
/// Render thread before recording UI. A request arriving later is picked up on the next frame.
bool WantsMapPreview();
std::optional<Preview> TakePreview(PreviewOwner owner, u64 request);
std::optional<u32> PendingMapPreviewSlot();
/// Discards an unsubmitted readback rather than reading old bytes on a reused slot.
void Abort(u32 slot);
#endif

/// On the game's main thread, at each pad read: plays the shutter of a screenshot asked for.
void PlayShutter();

/// On the render thread, after the screen drawing: copies the frame's back buffer when a
/// screenshot is asked for.
void Record(Memory& memory, vk::CommandBuffer cmd, const Scene::Header& header, u32 slot,
            [[maybe_unused]] bool map_drawn
#ifdef __ANDROID__
            , CompanionPicture::Source picture_source
#endif
);

/// On the render thread, once the slot's commands have run: saves the screenshot they copied.
void Collect(u32 slot
#if defined(__ANDROID__) && defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
             , bool fence_observed
#endif
);

} // namespace Gr2Port::Screenshot
