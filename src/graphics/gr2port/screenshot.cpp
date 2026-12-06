// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <atomic>
#include <chrono>
#include <ctime>
#include <filesystem>
#include <string>
#include <system_error>
#include <thread>
#include <utility>
#include <vector>

#include <fmt/format.h>

#include "common/elf_info.h"
#include "common/io_file.h"
#include "common/logging/log.h"
#include "common/path_util.h"
#include "common/stb.h"
#include "graphics/gr2port/menu_kit.h"
#include "graphics/gr2port/screenshot.h"
#include "graphics/gr2port/screenshot_file.h"
#ifdef __ANDROID__
#include "graphics/gr2port/capture_receipt.h"
#include "graphics/gr2port/companion_map_preview_size.h"
#if defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
#include "graphics/gr2port/companion_map_ticket_trace.h"
#endif
#include "graphics/gr2port/player_control.h"
#include <time.h>
#endif
#include "graphics/gr2port/settings.h"
#include "graphics/gr2port/ui.h"
#include "imgui/notifications_layer.h"

namespace Gr2Port::Screenshot {

namespace {

constexpr u32 NoSlot = ~0u;
constexpr u32 PixelBytes = 4;
constexpr float NoticeSeconds = 3.0f;
// The game's sound sys_camera_shutter, which its photo mode plays.
constexpr u32 ShutterSound = 0x040ff9f6;
// The table the game looks sounds up in, null until the game's main loop makes it.
constexpr VAddr SoundTable = 0x1f207a0;
// void FUN_014cd100(record, sound): the sound's record, with a negative bank for no such sound.
constexpr VAddr FindSoundFunction = 0x14cd100;
// int FUN_014e3370(volume, bank, index, categories, held): starts the sound unless held is set and
// returns its instance, or a negative number.
constexpr VAddr StartSoundFunction = 0x14e3370;
// int sceSndxInstanceSetCategoryFlags(instance, categories).
constexpr VAddr SetCategoriesFunction = 0x675cd0;
// The category of the game's menu sounds. The shutter's own category is silent on the title screen
// and held in the pause menu, and the menu sounds' category plays in both.
constexpr u32 MenuCategory = 0x8000;

struct SoundRecord {
    s32 bank;
    u32 unused;
    u64 data;
    u32 index;
    u32 categories;
    u64 tail;
};
static_assert(sizeof(SoundRecord) == 0x20);

using FindSound = void PS4_SYSV_ABI (*)(SoundRecord* record, u32 sound);
using StartSound = s32 PS4_SYSV_ABI (*)(float volume, s32 bank, u32 index, u32 categories, u8 held);
using SetCategories = s32 PS4_SYSV_ABI (*)(s32 instance, u32 categories);

std::atomic<bool> g_requested{false};
std::atomic<bool> g_shutter_ready{false};
std::atomic<bool> g_shutter{false};
// The render thread's copy in flight, and the screenshots taken in this run.
Buffer g_buffer;
u32 g_slot = NoSlot;
vk::Extent2D g_extent;
u64 g_taken = 0;

#ifdef __ANDROID__
Detail::PreviewQueue<Preview> g_preview_queue;
std::optional<Detail::PreviewTicket> g_preview_inflight;
bool g_save_inflight = false;
Detail::CaptureReceipt g_capture;
u64 g_capture_inflight = 0;
std::optional<Scene::CompanionMapFrameStamp> g_map_stamp_inflight;
CompanionPicture::Source g_picture_source_inflight{};

u64 PreviewBootMilliseconds() {
    timespec stamp{};
    if (clock_gettime(CLOCK_BOOTTIME, &stamp) != 0)
        return 0;
    return u64(stamp.tv_sec) * 1000 + u64(stamp.tv_nsec) / 1000000;
}

bool CurrentCompanionPicture(CompanionPicture::Source source) {
    const u64 now = PreviewBootMilliseconds();
    return source.epoch && source.produced_at_ms && now >= source.produced_at_ms &&
           now - source.produced_at_ms < 1500 &&
           source.epoch == PlayerControl::CompanionInputEpoch(false);
}
Image g_map_preview;
#endif

// The game's serial, the local time to the millisecond and the screenshot's number in this run.
std::filesystem::path NextPath() {
    const auto now = std::chrono::system_clock::now();
    const std::time_t seconds = std::chrono::system_clock::to_time_t(now);
    const auto ms =
        std::chrono::duration_cast<std::chrono::milliseconds>(now.time_since_epoch()).count() %
        1000;
    std::tm local{};
#ifdef _WIN32
    localtime_s(&local, &seconds);
#else
    localtime_r(&seconds, &local);
#endif
    const std::string name = fmt::format("{}_{:04}{:02}{:02}_{:02}{:02}{:02}_{:03}_game_{:06}.png",
                                         Common::ElfInfo::Instance().GameSerial(),
                                         local.tm_year + 1900, local.tm_mon + 1, local.tm_mday,
                                         local.tm_hour, local.tm_min, local.tm_sec, ms, g_taken++);
    return Common::FS::GetUserPath(Common::FS::PathType::UserDir) / "screenshots" / name;
}

// Writes the pixels as a PNG at path off the render thread, and shows it in a notice.
void Save(std::vector<u8> pixels, vk::Extent2D extent, std::filesystem::path path,
          u64 capture = 0) {
    std::thread([pixels = std::move(pixels), extent, path = std::move(path), capture]() mutable {
        try {
            for (size_t i = 0; i < pixels.size(); i += PixelBytes) {
                pixels[i + 3] = 0xff;
            }
            std::vector<u8> png;
            const bool encoded = stbi_write_png_to_func(
                [](void* context, void* data, int size) {
                    auto* out = static_cast<std::vector<u8>*>(context);
                    const auto* bytes = static_cast<const u8*>(data);
                    out->insert(out->end(), bytes, bytes + size);
                },
                &png, static_cast<int>(extent.width), static_cast<int>(extent.height), PixelBytes,
                pixels.data(), static_cast<int>(extent.width * PixelBytes));
            const std::string shown = Common::FS::PathToUTF8String(path);
            if (!encoded || !Detail::WriteScreenshotFile(path, png)) {
#ifdef __ANDROID__
                g_capture.Fail(capture);
#endif
                LOG_ERROR(Render_Vulkan, "GR2port: the screenshot was not saved to {}", shown);
                return;
            }
            LOG_INFO(Render_Vulkan, "GR2port: saved a screenshot of {}x{} to {}", extent.width,
                     extent.height, shown);
            std::string notice = shown;
#ifdef __ANDROID__
            if (capture) {
                notice = Common::FS::PathToUTF8String(path.filename());
                g_capture.Saved(capture, notice);
            }
#else
            (void)capture;
#endif
            if (Settings::Get().game.screenshot_popup) {
                shadNotifications::QueueNotification("Saved screenshot:\n" + notice, NoticeSeconds,
                                                     shadNotifications::position::BottomRight,
                                                     std::move(png));
            }
        } catch (const std::exception& error) {
#ifdef __ANDROID__
            g_capture.Fail(capture);
#endif
            LOG_ERROR(Render_Vulkan, "GR2port: screenshot writer failed: {}", error.what());
        }
    }).detach();
}

} // namespace

void Install() {
    g_shutter_ready.store(true, std::memory_order_relaxed);
}

void Request() {
    g_requested.store(true, std::memory_order_relaxed);
    g_shutter.store(g_shutter_ready.load(std::memory_order_relaxed), std::memory_order_relaxed);
}

#ifdef __ANDROID__
u64 RequestCompanionSave(u64 picture_epoch) {
    return g_capture.Request({picture_epoch, PreviewBootMilliseconds()});
}

u64 LatestCompanionSave() {
    return g_capture.Latest();
}

std::optional<std::string> CompanionSaveResult(u64 request) {
    return g_capture.Poll(request);
}

u64 RequestPreview(PreviewOwner owner, MapPreviewSizeHint map_hint) {
    return g_preview_queue.Request(owner, map_hint,
                                   owner == PreviewOwner::PauseMap ? PreviewBootMilliseconds() : 0);
}

void CancelPreview(PreviewOwner owner) {
    g_preview_queue.Cancel(owner);
}

bool WantsMapPreview() {
    return g_slot == NoSlot && g_preview_queue.HasPending(PreviewOwner::CompanionMap);
}

std::optional<u32> PendingMapPreviewSlot() {
    return g_preview_inflight && g_preview_inflight->owner == PreviewOwner::CompanionMap
               ? std::optional{g_slot}
               : std::nullopt;
}

std::optional<Preview> TakePreview(PreviewOwner owner, u64 request) {
    return g_preview_queue.Take(owner, request);
}
#endif

void PlayShutter() {
    if (!g_shutter.load(std::memory_order_relaxed) ||
        !g_shutter.exchange(false, std::memory_order_relaxed) ||
        MenuKit::Read<u64>(MenuKit::Game(SoundTable)) == 0) {
        return;
    }
    SoundRecord sound{};
    MenuKit::Call<FindSound>(FindSoundFunction)(&sound, ShutterSound);
    if (sound.bank < 0) {
        return;
    }
    const s32 instance = MenuKit::Call<StartSound>(StartSoundFunction)(
        1.0f, sound.bank, sound.index, sound.categories, 0);
    if (instance >= 0) {
        MenuKit::Call<SetCategories>(SetCategoriesFunction)(instance, MenuCategory);
    }
}

void Record(Memory& memory, vk::CommandBuffer cmd, const Scene::Header& header, u32 slot,
            [[maybe_unused]] bool map_drawn
#ifdef __ANDROID__
            , CompanionPicture::Source picture_source
#endif
) {
    if (g_slot != NoSlot) {
        return;
    }
    u32 target = header.ui.picture;
    const Image* scaled = nullptr;
#ifdef __ANDROID__
    const bool game_save_requested = g_requested.load(std::memory_order_relaxed);
    const bool companion_save_requested = g_capture.HasPending();
    if (!game_save_requested && !companion_save_requested && !g_preview_queue.HasPending())
        return;
    const bool picture_available = Ui::TargetExtent(target).width != 0;
    const bool companion_available = map_drawn && header.ui.companion_map != 0 &&
                                     header.ui.companion_map_stamp.page_generation != 0 &&
                                     Ui::TargetExtent(header.ui.companion_map - 1).width != 0;
    const bool stamped_picture = picture_available && CurrentCompanionPicture(picture_source);
    // Time out a queued save even if no picture is being written and no view is
    // polling its receipt. An invalid source checks expiration but cannot start a save.
    const auto queued_capture =
        companion_save_requested
            ? g_capture.Queued(stamped_picture ? picture_source : CompanionPicture::Source{})
            : 0;
    if (!game_save_requested && !queued_capture && !g_preview_queue.HasPending())
        return;
    auto plan = g_preview_queue.Plan(picture_available, companion_available,
                                     queued_capture || game_save_requested,
                                     stamped_picture ? picture_source.produced_at_ms : 0);
    if (!plan.save && !plan.preview)
        return;
    const u64 capture = plan.save && queued_capture &&
                                g_capture.Claim(queued_capture, picture_source)
                            ? queued_capture : 0;
    const bool save = plan.save && g_requested.exchange(false, std::memory_order_relaxed);
    if (!save && !capture && !plan.preview) return;
    const bool map = plan.preview && plan.preview->owner == PreviewOwner::CompanionMap;
    if (map) {
        target = header.ui.companion_map - 1;
    }
#else
    if (Ui::TargetExtent(target).width == 0 ||
        !g_requested.exchange(false, std::memory_order_relaxed)) {
        return;
    }
#endif
    vk::Extent2D extent = Ui::TargetExtent(target);
#ifdef __ANDROID__
    // Right-size copies that already require a scale blit. A small source remains a direct
    // copy; adding a blit just to shrink it is not a measured performance improvement.
    constexpr u32 MapPreviewWidth = 1280;
    if (map && extent.width > MapPreviewWidth) {
        const auto hint = plan.preview->map_hint;
        const auto size = CompanionMapPreview::ChooseExtent(
            {extent.width, extent.height}, hint.width, hint.height, hint.crop_header);
        if (!size.width || !size.height)
            return;
        const vk::Extent2D reduced{size.width, size.height};
        if (!g_map_preview.image || g_map_preview.extent != reduced) {
            auto replacement = memory.CreateImage(Ui::TargetFormat, reduced,
                                                  vk::ImageUsageFlagBits::eTransferDst |
                                                      vk::ImageUsageFlagBits::eTransferSrc |
                                                      vk::ImageUsageFlagBits::eSampled,
                                                  vk::ImageAspectFlagBits::eColor);
            // A map-only request may retry. Never fall back to an oversized readback on OOM.
            if (!replacement.image)
                return;
            memory.Destroy(g_map_preview);
            g_map_preview = replacement;
        }
        scaled = &g_map_preview;
        extent = reduced;
    }
#endif
    const u64 bytes = u64{extent.width} * extent.height * PixelBytes;
    if (g_buffer.size < bytes || g_buffer.mapped == nullptr) {
        memory.Destroy(g_buffer);
        g_buffer =
            memory.CreateBuffer(bytes, vk::BufferUsageFlagBits::eTransferDst, Placement::Readback);
        if (g_buffer.mapped == nullptr) {
            LOG_ERROR(Render_Vulkan, "GR2port: no memory to read back a screenshot of {}x{}",
                      extent.width, extent.height);
#ifdef __ANDROID__
            g_capture.Fail(capture);
#endif
            return;
        }
    }
#ifdef __ANDROID__
    if (plan.preview && !g_preview_queue.IsCurrent(*plan.preview)) {
        plan.preview.reset();
        if (!save && !capture)
            return;
    }
#endif
    Ui::CopyTarget(cmd, target, g_buffer.buffer, scaled);
#ifdef __ANDROID__
    if (capture)
        g_shutter.store(g_shutter_ready.load(std::memory_order_relaxed), std::memory_order_relaxed);
#endif
    g_slot = slot;
    g_extent = extent;
#ifdef __ANDROID__
    g_save_inflight = save;
    g_capture_inflight = capture;
    g_preview_inflight = plan.preview;
    g_map_stamp_inflight = map ? std::optional{header.ui.companion_map_stamp} : std::nullopt;
    g_picture_source_inflight =
        plan.preview && !map ? picture_source : CompanionPicture::Source{};
#endif
}

#ifdef __ANDROID__
void Abort(u32 slot) {
    if (g_slot != slot) return;
    g_slot = NoSlot;
    g_preview_inflight.reset();
    g_map_stamp_inflight.reset();
    g_picture_source_inflight = {};
    g_save_inflight = false;
    g_capture.Fail(std::exchange(g_capture_inflight, 0));
}
#endif

void Collect(u32 slot
#if defined(__ANDROID__) && defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
             , bool fence_observed
#endif
) {
    if (g_slot != slot) {
        return;
    }
    g_slot = NoSlot;
    auto* end = g_buffer.mapped + u64{g_extent.width} * g_extent.height * PixelBytes;
#ifdef __ANDROID__
    const auto preview = std::exchange(g_preview_inflight, std::nullopt);
#if defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
    // Both fence checks run on this render thread. Consuming the matching slot
    // and ticket above makes the early check and later reuse single-observation.
    if (fence_observed && preview && ATrace_isEnabled())
        Detail::TraceMapTicket(Detail::MapFencePrefix(preview->owner), preview->id);
#endif
    const auto stamp = std::exchange(g_map_stamp_inflight, std::nullopt);
    const auto picture = std::exchange(g_picture_source_inflight, CompanionPicture::Source{});
    if (preview && g_preview_queue.IsCurrent(*preview)) {
        Preview frame{g_extent.width, g_extent.height, std::vector<u8>(g_buffer.mapped, end),
                      stamp, picture};
        // Cancellation or a newer request may have won while the pixels were copied.
        g_preview_queue.Publish(*preview, std::move(frame));
    }
    const u64 captured = std::exchange(g_capture_inflight, 0);
    const u64 ticket = captured && g_capture.BeginWrite(captured) ? captured : 0;
    if (!g_save_inflight && !ticket) return;
    try {
        Save(std::vector<u8>(g_buffer.mapped, end), g_extent, NextPath(), ticket);
    } catch (const std::exception& error) {
        g_capture.Fail(ticket);
        LOG_ERROR(Render_Vulkan, "GR2port: screenshot could not start writing: {}", error.what());
    }
#else
    Save(std::vector<u8>(g_buffer.mapped, end), g_extent, NextPath());
#endif
}

} // namespace Gr2Port::Screenshot
