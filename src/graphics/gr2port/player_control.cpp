// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <atomic>
#ifdef __ANDROID__
#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <mutex>
#include <optional>
#include <string_view>
#include <unordered_map>
#include <utility>
#include <vector>
#if defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
#include <android/trace.h>
#endif
#include <nlohmann/json.hpp>
#include "core/memory.h"
#include "graphics/gr2port/companion_available_missions.h"
#include "graphics/gr2port/companion_control_readiness.h"
#include "graphics/gr2port/companion_journal_scope.h"
#include "graphics/gr2port/companion_map_clear.h"
#include "graphics/gr2port/companion_map_follow.h"
#include "graphics/gr2port/companion_marker_inspector_set.h"
#include "graphics/gr2port/companion_waypoint_registry.h"
#include "graphics/gr2port/companion_map_transition.h"
#include "graphics/gr2port/mission_waypoint_mailbox.h"
#endif

#include "common/logging/log.h"
#include "input/game_functions.h"

#include "graphics/gr2port/hooks.h"
#include "graphics/gr2port/menu_kit.h"
#include "graphics/gr2port/player_control.h"
#include "graphics/gr2port/scene.h"
#include "graphics/gr2port/settings.h"

namespace Gr2Port::PlayerControl {

namespace {

// void FUN_008f6430(controls, ...): the player's controls, once a frame.
constexpr Hooks::Entry Controls{0x8f6430, 6, Hooks::FramePrologue};

// The Controls option's control type, an int, 0 to 4 for Type A to Type E.
constexpr VAddr ControlType = 0x1f2cab8;

// Active gravity style: 0 Normal, 1 Lunar, 2 Jupiter. The pending request at 0x5548
// resets to 3 after the game applies a style change.
constexpr u64 StyleOffset = 0x5540;

std::atomic<VAddr> g_base{0};
std::atomic<u32> g_kept_type{0};

#ifdef __ANDROID__
using Clock = std::chrono::steady_clock;
std::mutex readiness_mutex;
Detail::CompanionControlReadiness control_readiness;
std::mutex metrics_mutex;
Metrics metrics;
struct MapMarker {
    std::string mission;
    float x, z;
    u32 key;
};
std::vector<MapMarker> scene_markers;
Clock::time_point sampled_at;
Clock::time_point journal_sampled_at;
bool journal_refresh_requested = false;
Clock::time_point map_sampled_at;
std::string journal;
Detail::CompanionJournalScope journal_scope;
u64 metrics_generation = 0, journal_generation = 0;
u64 metrics_session = 0, journal_session = 0;
// Journal samples and acknowledged waypoint changes share this event order under metrics_mutex.
u64 waypoint_revision = 0;
std::atomic<bool> companion_active{false};
using MapVisit = Detail::CompanionMapVisit;
std::atomic<MapVisit::Word> companion_map_visit{};
std::atomic<Clock::duration::rep> companion_map_seen{0};
std::atomic<u32> companion_map_display{0};
std::atomic<MapAction> companion_map_action{MapAction::None};
std::atomic<bool> companion_map_can_drag{false};
VAddr companion_map_page = 0;
bool companion_default_zoom_pending = false;
VAddr companion_map_manager = 0;
VAddr companion_map_hud = 0;
VAddr companion_map_area = 0;
VAddr companion_pending_area = 0;
using MarkerRevision = std::array<u64, 2>;
MarkerRevision companion_marker_revision{};
MarkerRevision companion_pending_markers{};
u64 live_marker_revision = 0;
std::vector<u32> live_marker_keys;
Clock::time_point companion_area_since;
Clock::time_point companion_markers_since;
Clock::time_point companion_press_until;
Clock::time_point companion_follow_after;
using MapFollow = Detail::CompanionMapFollow<Clock>;
MapFollow companion_follow; // guest controls thread only
Detail::CompanionMapDistrictGate companion_follow_district; // guest controls thread only
struct DisplayedMapDrag {
    u64 page = 0, view = 0, projection = 0;
    bool operator==(const DisplayedMapDrag&) const = default;
};
MapAction companion_held_action = MapAction::None;
// A request belongs to the presented page/view, not to the HUD navigation waypoint.
enum class ObjectivePhase { Start, AwaitMenu, SelectIssued, AwaitDistrict };
constexpr s64 ObjectiveUnavailable = -1, ObjectiveInterrupted = -2, ObjectiveTimedOut = -3;
struct ObjectiveCommand {
    u64 id = 0, page = 0, view = 0;
    Clock::time_point expires{};
    ObjectivePhase phase = ObjectivePhase::Start;
    s64 result = ObjectiveInterrupted;
};
std::mutex objective_mutex;
ObjectiveCommand objective;

void InterruptMapObjective() {
    std::lock_guard lock(objective_mutex);
    if (!objective.result) objective.result = ObjectiveInterrupted;
}

struct MapDrag {
    float x = 0;
    float y = 0;
    bool touching = false;
    bool has_motion = false;
    bool hold_motion = false;
    DisplayedMapDrag first_follow, last_follow;
};
std::mutex companion_drag_mutex;
MapDrag companion_drag;
using MapPoint = std::array<float, 2>;
struct MapTap {
    MapPoint position{};
    float radius = 0;
    std::optional<Detail::MapClearSource> clear;
    std::optional<Detail::InspectorSetSource> inspector;
    u64 projection_revision = 0;
    u64 id = 0;
    Clock::time_point expires{};
};
std::optional<MapTap> companion_tap;
Detail::InspectorMarkerTickets inspector_tickets; // companion_drag_mutex
// Also protected by companion_drag_mutex: admitting one view transition immediately excludes
// further taps, buttons and pan input. The normal pause-map controller path is separate.
using MapTransition = Detail::MapTransitionMailbox<Clock>;
MapTransition transition;
MapAction transition_action = MapAction::None;
MapPoint transition_point{};
u64 transition_session{};
u64 last_map_tap = 0;
int map_tap_result = -1;
std::mutex mission_waypoint_mutex;
using MissionMailbox = Detail::MissionWaypointMailbox<Clock, MissionWaypointReply>;
MissionMailbox mission_waypoints{false};
struct DistrictView {
    std::optional<MapPoint> pan;
    float zoom;
    Clock::time_point follow_after;
};
std::optional<DistrictView> companion_restore_view;
thread_local bool suppress_map_open_sound = false;

constexpr size_t QuickMenuRows = 5;
constexpr size_t QuickMenuObjectiveRow = 2;
thread_local VAddr companion_reticle;
thread_local std::array<VAddr, QuickMenuRows> companion_quick_clips{};

constexpr VAddr CreatePausePage = 0x12f64d0;
constexpr VAddr RefreshMapMarker = 0x12a9b20;
constexpr VAddr UpdateNavigationMarker = 0x12c0c80;
constexpr VAddr UpdateMapPage = 0x12b30a0;
constexpr VAddr DrawMapPage = 0x12bc6e0;
constexpr VAddr DestroyMapPage = 0x12b3070;
constexpr Hooks::Entry OpenPauseMenu{0x12f6070, 6, Hooks::FramePrologue};
constexpr Hooks::Entry PlayMenuSound{0x14e0ea0, 6, Hooks::FramePrologue};
constexpr u32 MapOpenSound = 0x1608774c;
constexpr VAddr ItemPool = 0x1f21bac;
constexpr VAddr ItemPools = 0x1f21bf0;
constexpr VAddr ItemPoolTaken = 0x1f21c08;
constexpr u64 MenuState = 0x110;
constexpr u32 MenuClosed = 1;
constexpr u64 MapPageState = 0x10c;
constexpr u64 MapPageFlags = 0x108;
constexpr u64 MapPageTutorial = 0x118;
constexpr u32 MapPageWorld = 4;
constexpr u32 MapPagePanning = 0x80;
constexpr u32 DistrictMapOpening = 2;
constexpr u32 DistrictMapActive = 3;
constexpr u32 WorldMapActive = 6;
constexpr u32 MapPageClosed = 8;
constexpr u32 MapTutorialInactive = 0;
constexpr u32 MapTutorialBypass = 3;
constexpr u64 MapPageReticle = 0x20;
constexpr u64 MapPageMarkerMenu = 0x50;
constexpr u64 MapMarkerMenuFlags = 0x9c;
constexpr u64 MapPageQuickMenu = 0x90;
constexpr u64 MapQuickMenuState = 0x34;
constexpr u64 QuickMenuEntries = 8;
constexpr u64 QuickMenuRowSize = 0x10;
constexpr float QuickMenuScale = 1.8f;
constexpr float QuickMenuAnchor = -.55f;
constexpr u64 TextCanvasMatrix = 0x90;
constexpr u64 MapPageOrigin = 0xb0;
constexpr u64 DistrictPanLimits = 0xb8;
constexpr u64 DistrictPan = 0xc0;
constexpr u64 WorldPanLimits = 0xd8;
constexpr u64 WorldPan = 0xe0;
constexpr u64 DistrictScale = 0xf4;
constexpr u64 MapPageZoom = 0x100;
constexpr u64 MapPagePlayerMarker = 0x78;
constexpr u64 MapPageMarkersBegin = 0x60;
constexpr u64 MapPageMarkersEnd = 0x68;
constexpr u64 MapPageMissionList = 0x88;
constexpr u64 MissionListNavigationId = 0x20;
constexpr u64 HudMarkerCount = 0x30;
constexpr u64 HudMarkerKeyMethod = 0x138;
constexpr u64 HudNavigationNameMethod = 0x158;
constexpr u64 HudSetNavigationMethod = 0x160;
constexpr u32 EmptyMarkerKey = 0x811c9dc5;
constexpr VAddr HudManager = 0x1eed9e0;
constexpr u64 HudNavigationTarget = 0x278;
constexpr u64 SceneObjectKey = 0x98;
static_assert(Detail::MapClearTargetTracker::EmptyKey == EmptyMarkerKey);
Detail::MapClearTargetTracker map_clear_targets; // controls hook only
constexpr u64 MapMarkerProjectedPosition = 0x30;
constexpr u64 MapMarkerPosition = 0x50;
constexpr u64 MapMarkerReady = 0x78;
constexpr size_t MapPoolCount = 3;
std::array<std::atomic<u64>, MapPoolCount> companion_map_items{};
// Keep each published range and its stamp coherent. Non-map items use the atomic
// range as a fast filter instead of locking for every draw in the game's main UI.
std::mutex companion_map_stamp_mutex;
std::array<Scene::CompanionMapFrameStamp, MapPoolCount> companion_map_stamps{};
Scene::CompanionMapFrameStamp companion_map_current_stamp{};
u64 companion_map_page_generation = 0;
u64 companion_map_view_generation = 0;
u64 companion_map_projection_revision = 0;
unsigned companion_map_surface = 0;
std::atomic<bool> district_pinch_metadata_requested{false};
constexpr size_t MaxMapMarkers = Detail::ProjectedMarkerSourceLimit;
constexpr size_t MapProjectionHistory = 64;
constexpr u64 MapProjectionMaxAgeMs = Detail::ProjectedMarkerMaxAgeMs;

struct MapProjection {
    std::mutex snapshot_mutex;
    Scene::CompanionMapFrameStamp stamp;
    unsigned surface = 0;
    u64 draw_session{};
    Detail::MapClearSource clear_source{};
    MapFollow::Scope follow_scope{};
    std::optional<DisplayedDistrictPinchFrame> district_pinch;
    std::array<VAddr, QuickMenuRows> selectable_quick_rows{};
    bool readable = false;
    bool all_geometry_finite = false;
    size_t count = 0;
    std::array<ProjectedMapMarker, MaxMapMarkers> markers;
    std::array<VAddr, MaxMapMarkers> marker_addresses; // Host-only; never leaves C++.
};

// The guest controls hook is the sole writer and the sole reader of guest row addresses.
// The off-thread snapshot query locks one slot and copies only value geometry on demand.
std::array<MapProjection, MapProjectionHistory> companion_map_projections{};
constexpr u32 MapViewStateMask = std::to_underlying(MapDisplay::World) |
                                 std::to_underlying(MapDisplay::Menu) |
                                 std::to_underlying(MapDisplay::DistrictReady);

u64 MapBootMilliseconds() {
    timespec value{};
    if (clock_gettime(CLOCK_BOOTTIME, &value) != 0) return 0;
    return static_cast<u64>(value.tv_sec) * 1000 + static_cast<u64>(value.tv_nsec) / 1000000;
}

void InvalidateCompanionMapStamp() {
    std::lock_guard lock(companion_map_stamp_mutex);
    companion_map_current_stamp = {};
}

Scene::CompanionMapFrameStamp PublishCompanionMapStamp(u32 pool, u64 item_range, u32 display,
                                                      unsigned surface) {
    std::lock_guard lock(companion_map_stamp_mutex);
    if (companion_map_surface != surface ||
        companion_map_current_stamp.page_generation != companion_map_page_generation ||
        (companion_map_current_stamp.view_state & MapViewStateMask) != (display & MapViewStateMask)) {
        ++companion_map_view_generation;
    }
    companion_map_surface = surface;
    companion_map_current_stamp = {.page_generation = companion_map_page_generation,
                                   .view_generation = companion_map_view_generation,
                                   .produced_at_ms = MapBootMilliseconds(),
                                   .projection_revision = ++companion_map_projection_revision,
                                   .view_state = display};
    companion_map_stamps[pool] = companion_map_current_stamp;
    companion_map_items[pool].store(item_range, std::memory_order_release);
    return companion_map_current_stamp;
}

using MapPageRoutine = void PS4_SYSV_ABI (*)(VAddr);
using PausePageFactory = VAddr PS4_SYSV_ABI (*)(VAddr, s32);
using MenuSoundRoutine = void PS4_SYSV_ABI (*)(float, u32, u64);
MenuSoundRoutine play_menu_sound = nullptr;
constexpr auto MapBrowseTime = std::chrono::seconds(5);
constexpr float DistrictNormalZoom = Detail::DistrictExtensionMinZoom;
constexpr float DistrictDefaultZoom = 3.90625f;
constexpr float DistrictMaxZoom = Detail::DistrictExtensionMaxZoom;
constexpr float MapViewportUnits = 20.0f;

bool ReadGuestBytes(VAddr address, void* result, size_t size) {
    auto* memory = Core::Memory::Instance();
    if (!address || !memory || !memory->IsValidMapping(address)) return false;
    void* end = nullptr;
    u32 protection = 0;
    if (memory->QueryProtection(address, nullptr, &end, &protection) != 0 ||
        !(protection & static_cast<u32>(Core::MemoryProt::CpuRead)) ||
        reinterpret_cast<VAddr>(end) - address < size) return false;
    std::memcpy(result, reinterpret_cast<const void*>(address), size);
    return true;
}

template <typename T>
bool ReadGuest(VAddr address, T& result) {
    return ReadGuestBytes(address, &result, sizeof(T));
}

template <typename T>
bool ReadGlobal(VAddr address, T& result) {
    return ReadGuest(g_base + address - Hooks::CodeBase, result);
}

constexpr VAddr AreaManager = 0x1ec3868;
constexpr VAddr HudMap = 0x1eedf78;
constexpr VAddr PlayerActor = 0x1f30190;

VAddr ReadHudState();
VAddr FindKeyNode(VAddr head, u32 key);

std::optional<VAddr> NavigationTarget() {
    const VAddr state = ReadHudState();
    VAddr target = 0;
    if (state && ReadGuest(state + HudNavigationTarget, target)) return target;
    return std::nullopt;
}

std::optional<Detail::MapClearTargetTracker::Identity> ReadMapClearTarget() {
    const VAddr state = ReadHudState();
    VAddr target = 0;
    u32 key = 0;
    if (!state || state > UINT64_MAX - HudNavigationTarget ||
        !ReadGuest(state + HudNavigationTarget, target) || !target ||
        target > UINT64_MAX - SceneObjectKey || !ReadGuest(target + SceneObjectKey, key) ||
        !key || key == EmptyMarkerKey) return {};
    return Detail::MapClearTargetTracker::Identity{state, target, key};
}

void DestroyCompanionMap() {
    map_clear_targets.Observe({});
    companion_map_seen.store(0, std::memory_order_relaxed);
    InvalidateCompanionMapStamp();
    companion_map_display.store(0, std::memory_order_relaxed);
    companion_map_action.store(MapAction::None, std::memory_order_relaxed);
    companion_map_can_drag.store(false, std::memory_order_relaxed);
    companion_held_action = MapAction::None;
    InterruptMapObjective();
    if (const VAddr page = std::exchange(companion_map_page, 0)) {
        MenuKit::Call<MapPageRoutine>(DestroyMapPage)(page);
    }
    companion_map_manager = 0;
    companion_map_hud = 0;
    companion_map_area = 0;
    companion_pending_area = 0;
    companion_marker_revision = {};
    companion_pending_markers = {};
    companion_restore_view.reset();
    companion_follow_after = {};
    companion_follow.ObserveScope({});
    companion_follow_district.Observe(0);
    std::lock_guard lock(companion_drag_mutex);
    companion_drag = {};
    companion_tap.reset();
    inspector_tickets.Retire();
    transition.Cancel(transition.Current());
    if (map_tap_result == 0) map_tap_result = -1;
}

void PS4_SYSV_ABI OnOpenPauseMenu(u32, const Hooks::Registers*, u64) {
    {
        std::lock_guard lock(readiness_mutex);
        control_readiness.InvalidateControls();
    }
    if (companion_map_page) DestroyCompanionMap();
}

void PS4_SYSV_ABI PlayCompanionMapSound(float volume, u32 sound, u64 options) {
    if (!suppress_map_open_sound || sound != MapOpenSound) {
        Core::Recompiled::Call(play_menu_sound, volume, sound, options);
    }
}

struct MapInput {
    u32 held = 0;
    std::array<float, 2> stick{};
    std::array<float, 2> triggers{};
};

bool MapMenuOpen(VAddr page) {
    using namespace MenuKit;
    const VAddr quick = Read<VAddr>(page + MapPageQuickMenu);
    const VAddr marker = Read<VAddr>(page + MapPageMarkerMenu);
    return (quick && Read<u32>(quick + MapQuickMenuState) > 1) ||
           (marker && (Read<u32>(marker + MapMarkerMenuFlags) & 1));
}

// Only accept a known stable native view. The two submenus need separate identities even
// though both advertise MapDisplay::Menu to Android.
unsigned MapSurface(VAddr page) {
    using namespace MenuKit;
    const bool world = (Read<u32>(page + MapPageFlags) & MapPageWorld) != 0;
    const unsigned base = world ? 2 : 1;
    const VAddr quick = Read<VAddr>(page + MapPageQuickMenu);
    const VAddr marker = Read<VAddr>(page + MapPageMarkerMenu);
    if (marker && (Read<u32>(marker + MapMarkerMenuFlags) & 1)) return base | 8;
    const u32 quick_state = quick ? Read<u32>(quick + MapQuickMenuState) : 0;
    if (quick_state == 2) return base | 4;
    if (quick_state > 1) return 0;
    return Read<u32>(page + MapPageState) == (world ? WorldMapActive : DistrictMapActive) ? base : 0;
}

MapFollow::Scope ObserveMapFollowScope(VAddr page) {
    using namespace MenuKit;
    const auto visit = companion_map_visit.load(std::memory_order_acquire);
    u64 host = 0, journal_generation = 0;
    const bool district_page = MapVisit::Hold(visit) && page &&
        Read<u32>(page + MapPageState) == DistrictMapActive &&
        !(Read<u32>(page + MapPageFlags) & MapPageWorld);
    bool exact_area = false;
    if (district_page && companion_map_area) {
        // Unlike the 500 ms redraw debounce, an absent or changed loaded area immediately
        // retires a hold. World or its opening state also retires it, even if Kat is still
        // physically in the same area while the player picks a different district.
        const VAddr manager = Read<VAddr>(Game(AreaManager));
        exact_area = manager && manager == companion_map_manager && !Read<u8>(manager + 0x348) &&
            Read<VAddr>(manager + 0x330) == companion_map_area &&
            Read<VAddr>(Game(HudMap)) == companion_map_hud;
        if (exact_area) {
            std::lock_guard lock(readiness_mutex);
            const auto journal = journal_scope.Read();
            if (journal.phase == Detail::CompanionJournalScope::Phase::Gameplay &&
                visit == companion_map_visit.load(std::memory_order_acquire)) {
                host = control_readiness.Epoch(false, MapBootMilliseconds());
                journal_generation = journal.generation;
            }
        }
    }
    const auto district = companion_follow_district.Observe(host ? companion_map_page_generation : 0);
    const auto scope = MapFollow::Qualify(visit, host, journal_generation, district,
                                         district_page, exact_area);
    companion_follow.ObserveScope(scope);
    companion_follow.SetHoldAfterPan(static_cast<bool>(scope));
    return scope;
}

bool SelectQuickMenuRow(VAddr quick, size_t selected) {
    using namespace MenuKit;
    const VAddr entries = Read<VAddr>(quick + QuickMenuEntries);
    if (!entries || selected >= QuickMenuRows ||
        !Read<u8>(entries + selected * QuickMenuRowSize + 0xd)) return false;
    for (size_t i = 0; i < QuickMenuRows; ++i) {
        Write<u8>(entries + i * QuickMenuRowSize + 0xc, i == selected);
    }
    return true;
}

bool SetMapWaypoint(VAddr hud, u32 key) {
    using namespace MenuKit;
    using SetNavigationRoutine = bool PS4_SYSV_ABI (*)(VAddr, u32);
    const auto set_navigation = Read<SetNavigationRoutine>(Read<VAddr>(hud) + HudSetNavigationMethod);
    const bool changed = Core::Recompiled::Call(set_navigation, hud, key);
    // The game's setter returns false for an empty target, including a successful clear.
    if (!changed && key != EmptyMarkerKey) return false;
    if (companion_map_page) {
        const VAddr missions = Read<VAddr>(companion_map_page + MapPageMissionList);
        if (missions && Read<u32>(missions + MissionListNavigationId) != key) {
            Write(missions + MissionListNavigationId, key);
            Call<MapPageRoutine>(UpdateNavigationMarker)(companion_map_page);
        }
    }
    return true;
}

bool SelectableMapMarkerFlags(auto read) {
    return read(0x77) && !read(0x7a) && !read(0x7b) && !read(0x74) && !read(0x75);
}

bool SelectableMapMarker(VAddr marker) {
    return marker && SelectableMapMarkerFlags(
                         [&](VAddr offset) { return MenuKit::Read<u8>(marker + offset); });
}

MapMarkerIdentity ReadMapMarkerIdentity(VAddr marker) {
    return {MenuKit::Read<u32>(marker + 4), MenuKit::Read<u32>(marker + 8)};
}

bool ValidMapMarkerRange(VAddr begin, VAddr end) {
    return begin && end >= begin && end - begin <= MaxMapMarkers * sizeof(VAddr) &&
           (end - begin) % sizeof(VAddr) == 0;
}

bool ReadMapMarkerRange(VAddr page, VAddr& begin, VAddr& end) {
    begin = MenuKit::Read<VAddr>(page + MapPageMarkersBegin);
    end = MenuKit::Read<VAddr>(page + MapPageMarkersEnd);
    return ValidMapMarkerRange(begin, end);
}

bool VerifyUniqueLiveMapMarker(VAddr page, MapMarkerIdentity identity, VAddr expected = 0) {
    auto* memory = Core::Memory::Instance();
    if (!memory) return false;
    // A deliberate tap is infrequent. Take a checked read of the whole bounded pointer list
    // here, not every draw, and release the guest memory lock before calling into the game.
    Core::MemoryManager::GuestCopyScope guest_copy(memory);
    static_assert(MapPageMarkersEnd == MapPageMarkersBegin + sizeof(VAddr));
    std::array<VAddr, 2> range{};
    if (!ReadGuest(page + MapPageMarkersBegin, range) || !ValidMapMarkerRange(range[0], range[1]))
        return false;
    std::array<VAddr, MaxMapMarkers> entries;
    const auto size = range[1] - range[0];
    if (!size || !ReadGuestBytes(range[0], entries.data(), size)) return false;
    return Detail::HasUniqueLiveMapMarker(size / sizeof(VAddr), identity, [&](size_t index) {
        const VAddr marker = entries[index];
        if (!marker) return Detail::LiveMapMarker{true, {}};
        std::array<u8, 0x7c> data;
        if (!ReadGuest(marker, data)) return Detail::LiveMapMarker{false, {}};
        if (!SelectableMapMarkerFlags([&](size_t offset) { return data[offset]; }))
            return Detail::LiveMapMarker{true, {}};
        MapMarkerIdentity observed;
        std::memcpy(&observed.first, data.data() + 4, sizeof(observed.first));
        std::memcpy(&observed.second, data.data() + 8, sizeof(observed.second));
        if (expected && marker != expected && observed == identity)
            return Detail::LiveMapMarker{false, {}};
        return Detail::LiveMapMarker{true, observed};
    });
}

Detail::MarkerFrame MarkerFrameFromStamp(const Scene::CompanionMapFrameStamp& stamp) {
    return {stamp.page_generation, stamp.view_generation, stamp.projection_revision,
            stamp.produced_at_ms,
            (stamp.view_state & MapViewStateMask) == std::to_underlying(MapDisplay::DistrictReady)};
}

void RememberMapProjection(VAddr page, Scene::CompanionMapFrameStamp stamp, unsigned surface,
                           u64 draw_session, Detail::MapClearSource clear_source,
                           MapFollow::Scope follow_scope) {
    using namespace MenuKit;
    auto& projection = companion_map_projections[stamp.projection_revision % MapProjectionHistory];
    std::lock_guard lock(projection.snapshot_mutex);
    projection.stamp = stamp;
    projection.surface = surface;
    projection.draw_session = draw_session;
    projection.clear_source = clear_source;
    projection.follow_scope = follow_scope;
    projection.district_pinch.reset();
    projection.selectable_quick_rows.fill(0);
    if (projection.surface & 4) {
        const VAddr quick = Read<VAddr>(page + MapPageQuickMenu);
        const VAddr entries = quick ? Read<VAddr>(quick + QuickMenuEntries) : 0;
        for (size_t i = 0; entries && i < QuickMenuRows; ++i) {
            const VAddr row = entries + i * QuickMenuRowSize;
            if (Read<u8>(row + 0xd)) projection.selectable_quick_rows[i] = Read<VAddr>(row);
        }
    }
    projection.count = 0;
    projection.readable = false;
    projection.all_geometry_finite = true;
    if (!(stamp.view_state & std::to_underlying(MapDisplay::DistrictReady))) return;
    VAddr begin = 0, end = 0;
    const bool readable_markers = ReadMapMarkerRange(page, begin, end);
    if (!readable_markers && !draw_session) return;
    const float district_scale = Read<float>(page + DistrictScale);
    const float actual_zoom = Read<float>(page + MapPageZoom);
    if (surface == 1 && draw_session) {
        projection.district_pinch = Detail::CaptureDistrictPinchFrame(
            MarkerFrameFromStamp(stamp), surface, draw_session, Read<MapPoint>(page + DistrictPan),
            Read<MapPoint>(page + DistrictPanLimits), actual_zoom, district_scale);
    }
    if (!readable_markers) return;
    const float scale = district_scale * actual_zoom / MapViewportUnits;
    if (!std::isfinite(scale) || scale <= 0) return;
    for (VAddr entry = begin; entry < end; entry += sizeof(VAddr)) {
        const VAddr marker = Read<VAddr>(entry);
        if (!SelectableMapMarker(marker)) continue;
        const auto pos = Read<MapPoint>(marker + MapMarkerProjectedPosition);
        const MapPoint point{pos[0] * scale, -pos[1] * scale};
        if (!std::isfinite(point[0]) || !std::isfinite(point[1])) {
            projection.all_geometry_finite = false;
            continue;
        }
        projection.marker_addresses[projection.count] = marker;
        projection.markers[projection.count++] = {ReadMapMarkerIdentity(marker), point};
    }
    projection.readable = true;
}

bool ProjectionIsCurrent(const Scene::CompanionMapFrameStamp& displayed,
                         const Scene::CompanionMapFrameStamp& current, u64 revision, u64 now_ms) {
    return revision && displayed.projection_revision == revision && displayed.page_generation &&
           displayed.page_generation == current.page_generation &&
           displayed.view_generation == current.view_generation && displayed.produced_at_ms &&
           now_ms >= displayed.produced_at_ms &&
           now_ms - displayed.produced_at_ms < MapProjectionMaxAgeMs;
}

VAddr UniqueInspectorAddress(const MapProjection& projection, MapMarkerIdentity marker) {
    if (projection.surface != 1 || !projection.readable || !projection.all_geometry_finite ||
        projection.count > projection.markers.size()) return 0;
    VAddr match = 0;
    for (size_t i = 0; i < projection.count; ++i) {
        if (projection.markers[i].marker != marker) continue;
        if (match || !projection.marker_addresses[i]) return 0;
        match = projection.marker_addresses[i];
    }
    return match;
}

bool CommitInspectorSet(VAddr page, VAddr hud, const MapProjection& projection,
                        const Detail::InspectorSetSource& source, u64 request) {
    const auto current = [&] {
        return projection.draw_session == source.session && MapSurface(page) == 1 &&
               projection.stamp.page_generation == source.shown.page &&
               projection.stamp.view_generation == source.shown.view &&
               projection.stamp.projection_revision == source.shown.projection &&
               source.shown.produced_at_ms == projection.stamp.produced_at_ms &&
               UniqueInspectorAddress(projection, source.candidate.marker) == source.candidate.address &&
               Detail::AcceptsInspectorSet(source, MarkerFrameFromStamp(CurrentCompanionMapFrameStamp()),
                                           CompanionInputEpoch(false), MapBootMilliseconds());
    };
    if (!current()) return false;
    const auto state = ReadHudState();
    if (!state) return false;
    return Detail::ApplyInspectorSet(
        source,
        [&](Detail::InspectorMarker candidate) {
            return VerifyUniqueLiveMapMarker(page, candidate.marker, candidate.address);
        },
        [&](MapMarkerIdentity identity) -> std::optional<u32> {
            using MarkerKeyRoutine = u32 PS4_SYSV_ABI (*)(VAddr, u32, u32);
            VAddr vtable = 0;
            MarkerKeyRoutine key_for_marker = nullptr;
            if (!ReadGuest(hud, vtable) || !vtable ||
                !ReadGuest(vtable + HudMarkerKeyMethod, key_for_marker) || !key_for_marker) return {};
            const u32 key = Core::Recompiled::Call(key_for_marker, hud, identity.first, identity.second);
            VAddr head = 0;
            if (!key || key == EmptyMarkerKey || !ReadGuest(hud + 0x28, head) || !head ||
                !FindKeyNode(head, key)) return {};
            return key;
        },
        [&] {
            if (!current() || state != ReadHudState()) return false;
            std::lock_guard lock(companion_drag_mutex);
            // Retiring an inspector can still win until this claim. After claim, the guest
            // setter runs on this hook and the result must be observed rather than called canceled.
            return request == last_map_tap && map_tap_result == 0 && !transition.Pending(Clock::now()) &&
                   inspector_tickets.Resolve(source.ticket, source.session, source.shown.page,
                                             source.shown.view, source.candidate.marker) == source.candidate;
        },
        [&](u32 key) { return SetMapWaypoint(hud, key); },
        [&](u32 key) {
            const auto observed = ReadMapClearTarget();
            return observed && observed->state == state && observed->key == key;
        });
}

MapAction HandleMapTap(VAddr page, VAddr hud, const MapTap& tap, int& result) {
    using namespace MenuKit;
    if (Clock::now() >= tap.expires) return MapAction::None;

    const bool world = (Read<u32>(page + MapPageFlags) & MapPageWorld) != 0;
    const bool in_menu = MapMenuOpen(page);
    const bool in_district = !world && !in_menu &&
                             Read<u32>(page + MapPageState) == DistrictMapActive;
    const auto& projection = companion_map_projections[tap.projection_revision % MapProjectionHistory];
    if (!ProjectionIsCurrent(projection.stamp, CurrentCompanionMapFrameStamp(),
                             tap.projection_revision, MapBootMilliseconds()))
        return MapAction::None;
    const u32 actual_view = (world ? std::to_underlying(MapDisplay::World) : 0) |
                            (in_menu ? std::to_underlying(MapDisplay::Menu) : 0) |
                            (in_district ? std::to_underlying(MapDisplay::DistrictReady) : 0);
    if (actual_view != (projection.stamp.view_state & MapViewStateMask)) return MapAction::None;

    if (tap.inspector) {
        if (in_district && CommitInspectorSet(page, hud, projection, *tap.inspector, tap.id)) result = 1;
        return MapAction::None;
    }

    if (tap.clear) {
        if (!in_district || projection.surface != 1 || MapSurface(page) != 1 ||
            projection.clear_source.target != tap.clear->target ||
            projection.clear_source.session != tap.clear->session) return MapAction::None;
        // Check the HUD's registered key (same registry used by SelectedMission). The object
        // itself must also still match: a different object can reuse the very same marker key.
        const bool cleared = Detail::ApplyVerifiedMapClear(
            map_clear_targets, tap.clear->target, ReadMapClearTarget,
            [&](u32 key) {
                VAddr head = 0;
                return ReadGuest(hud + 0x28, head) && head && FindKeyNode(head, key);
            },
            [&](u64 token) {
                return Detail::AcceptsMapClear(*tap.clear, MarkerFrameFromStamp(projection.stamp),
                                               MarkerFrameFromStamp(CurrentCompanionMapFrameStamp()),
                                               CompanionInputEpoch(false), token, MapBootMilliseconds());
            },
            [&] { return SetMapWaypoint(hud, EmptyMarkerKey) && NavigationTarget() == VAddr{0}; });
        if (cleared) result = 1;
        return MapAction::None;
    }

    if (!in_district || projection.surface != 1 || MapSurface(page) != 1 ||
        projection.count > projection.markers.size()) return MapAction::None;
    const auto outcome = Detail::ApplyDisplayedMapMarkerTap(
        projection.readable && projection.all_geometry_finite,
        std::span{projection.markers}.first(projection.count), tap.position, tap.radius,
        [&](MapMarkerIdentity identity) { return VerifyUniqueLiveMapMarker(page, identity); },
        [&](MapMarkerIdentity identity) {
            // Only the exact, uniquely observed displayed pair is allowed to resolve a guest key.
            using MarkerKeyRoutine = u32 PS4_SYSV_ABI (*)(VAddr, u32, u32);
            const auto key_for_marker = Read<MarkerKeyRoutine>(Read<VAddr>(hud) + HudMarkerKeyMethod);
            const u32 key = Core::Recompiled::Call(key_for_marker, hud, identity.first, identity.second);
            return key != EmptyMarkerKey && SetMapWaypoint(hud, key);
        });
    if (outcome == Detail::MapMarkerTapResult::Applied) result = 1;
    else if (outcome == Detail::MapMarkerTapResult::Miss) result = -2;
    return MapAction::None;
}

void RefreshJournal() {
    std::lock_guard lock(metrics_mutex);
    journal_refresh_requested = true;
}

MapAction ConsumeMapTap(VAddr page, VAddr hud) {
    std::optional<MapTap> tap;
    {
        std::lock_guard lock(companion_drag_mutex);
        tap = std::exchange(companion_tap, {});
    }
    if (!tap) return MapAction::None;

    int result = -1;
    const MapAction action = HandleMapTap(page, hud, *tap, result);
    if (result > 0) RefreshJournal();
    {
        std::lock_guard lock(companion_drag_mutex);
        if (last_map_tap == tap->id) map_tap_result = result;
    }
    return action;
}

MapInput CompanionMapInput(MapAction action) {
    switch (action) {
    case MapAction::Left: return {.held = 0x2000000, .stick = {-1, 0}};
    case MapAction::Right: return {.held = 0x4000000, .stick = {1, 0}};
    case MapAction::Up: return {.held = 0x800000, .stick = {0, 1}};
    case MapAction::Down: return {.held = 0x1000000, .stick = {0, -1}};
    case MapAction::ZoomOut: return {.held = 0x10, .triggers = {1, 0}};
    case MapAction::ZoomIn: return {.held = 0x20, .triggers = {0, 1}};
    case MapAction::Select: return {.held = MenuKit::ButtonBit(MenuKit::DecideButton)};
    case MapAction::Back: return {.held = MenuKit::ButtonBit(MenuKit::CancelButton)};
    case MapAction::Menu: return {.held = 0x8};
    case MapAction::World: return {.held = 0x1};
    case MapAction::Center:
    case MapAction::None: return {};
    }
    return {};
}

// Called on the guest thread with the input lock held until the pressed edge has been written.
MapAction PrepareMapTransition(VAddr page, unsigned& source_surface) {
    using namespace MenuKit;
    const auto source = transition.Source();
    const auto& shown = companion_map_projections[source.projection % MapProjectionHistory];
    const auto current = CurrentCompanionMapFrameStamp();
    source_surface = MapSurface(page);
    if (!source_surface ||
        source.page != shown.stamp.page_generation || source.view != shown.stamp.view_generation ||
        shown.surface != source_surface ||
        !ProjectionIsCurrent(shown.stamp, current, source.projection, MapBootMilliseconds())) {
        return MapAction::None;
    }
    if (transition_action != MapAction::None) return transition_action;
    if (!(source_surface & 4) || !CompanionMapInput(MapAction::Select).held) return MapAction::None;

    // Only the row drawn as eligible may be selected.
    const auto row = Detail::QuickMenuHit(transition_point[0], transition_point[1],
                                          QuickMenuAnchor, QuickMenuScale, QuickMenuRows);
    const VAddr quick = Read<VAddr>(page + MapPageQuickMenu);
    const VAddr entries = quick ? Read<VAddr>(quick + QuickMenuEntries) : 0;
    if (!entries || !row || !shown.selectable_quick_rows[*row] ||
        Read<VAddr>(entries + *row * QuickMenuRowSize) != shown.selectable_quick_rows[*row] ||
        !SelectQuickMenuRow(quick, *row)) {
        return MapAction::None;
    }
    return MapAction::Select;
}

MapAction AdvanceMapObjective(VAddr page, MapAction action, Clock::time_point now, u64& select_id) {
    using namespace MenuKit;
    std::lock_guard lock(objective_mutex);
    if (objective.result) return action;
    if (action != MapAction::None || objective.page != companion_map_page_generation ||
        (Read<u32>(page + MapPageFlags) & MapPageWorld)) {
        objective.result = ObjectiveInterrupted;
        return action;
    }
    if (now >= objective.expires) {
        objective.result = ObjectiveTimedOut;
        return action;
    }
    if (objective.phase == ObjectivePhase::Start) {
        if (CurrentCompanionMapFrameStamp().view_generation != objective.view ||
            Read<u32>(page + MapPageState) != DistrictMapActive || MapMenuOpen(page)) {
            objective.result = ObjectiveInterrupted;
            return action;
        }
        objective.phase = ObjectivePhase::AwaitMenu;
        return MapAction::Menu;
    }
    if (objective.phase != ObjectivePhase::AwaitMenu) return action;
    const VAddr quick = Read<VAddr>(page + MapPageQuickMenu);
    if (!quick || Read<u32>(quick + MapQuickMenuState) != 2) return action;
    if (!SelectQuickMenuRow(quick, QuickMenuObjectiveRow)) {
        objective.result = ObjectiveUnavailable;
        return MapAction::Back; // Close the menu we opened without selecting another row.
    }
    select_id = objective.id;
    objective.phase = ObjectivePhase::SelectIssued;
    return MapAction::Select;
}

// Only a Select edge actually delivered to UpdateMapPage can complete this command.
// A returned, drawable District acknowledges the guest action, not a proven objective position.
void ObserveObjectiveDraw(u64 select_id, const Scene::CompanionMapFrameStamp& stamp) {
    std::lock_guard lock(objective_mutex);
    if (objective.result) return;
    if (objective.page != stamp.page_generation ||
        (stamp.view_state & std::to_underlying(MapDisplay::World))) {
        objective.result = ObjectiveInterrupted;
        return;
    }
    if (Clock::now() >= objective.expires) {
        objective.result = ObjectiveTimedOut;
        return;
    }
    if (select_id == objective.id && objective.phase == ObjectivePhase::SelectIssued)
        objective.phase = ObjectivePhase::AwaitDistrict;
    if (objective.phase == ObjectivePhase::AwaitDistrict &&
        (stamp.view_state & std::to_underlying(MapDisplay::DistrictReady))) {
        objective.view = stamp.view_generation;
        objective.result = static_cast<s64>(stamp.projection_revision);
    }
}

u32 WriteMapInput(VAddr input, MapAction previous, MapAction action) {
    using namespace MenuKit;
    const MapInput control = CompanionMapInput(action);
    const u32 old_buttons = CompanionMapInput(previous).held;
    const u32 pressed = control.held & ~old_buttons;
    Write(input + InputPressed, pressed);
    Write(input + InputHeld, control.held);
    Write(input + 0x10, old_buttons & ~control.held);
    Write(input + InputRepeated, pressed);
    Write(input + 0x98, control.triggers);
    const auto [x, y] = control.stick;
    Write(input + 0xe4, std::array{std::max(y, 0.0f), std::max(-y, 0.0f),
                                  std::max(-x, 0.0f), std::max(x, 0.0f)});
    Write(input + 0xf8, std::array{x, y, 0.0f, 0.0f});
    Write<u8>(input + InputEnabled, 1);
    return pressed;
}

// Called only when the previous input is released. Once this returns true the guest update will
// consume the input object this tick. The row mutation and pressed edge are one irreversible
// operation with respect to both the map-input lock (cancel) and foreground epoch (pause).
bool DriveMapTransition(VAddr input, Clock::time_point now) {
    std::lock_guard lock(companion_drag_mutex);
    if (!transition.Pending(now)) return false;
    if (!transition.Queued(now)) {
        WriteMapInput(input, MapAction::None, MapAction::None);
        return true;
    }
    if (!ApplyCompanionInput(transition_session, false, [](void* data) {
            const VAddr slot = *static_cast<VAddr*>(data);
            const auto edge_time = Clock::now();
            unsigned surface = 0;
            companion_held_action = transition.Queued(edge_time)
                                        ? PrepareMapTransition(companion_map_page, surface)
                                        : MapAction::None;
            const u32 pressed = WriteMapInput(slot, MapAction::None, companion_held_action);
            if (pressed) {
                transition.Edge(surface, edge_time);
                companion_press_until = edge_time + std::chrono::milliseconds(140);
            } else {
                transition.Reject();
            }
        }, &input)) {
        transition.Cancel(transition.Current());
        WriteMapInput(input, MapAction::None, MapAction::None);
    }
    return true;
}

u64 UpdateCompanionMapInput(VAddr input, MapAction tapped_action, Clock::time_point now) {
    u64 objective_select_id = 0;
    using namespace MenuKit;
    const MapAction previous = companion_held_action;
    if (previous == MapAction::None) {
        if (DriveMapTransition(input, now)) return 0;
        const VAddr page = companion_map_page;
        companion_held_action = tapped_action != MapAction::None ? tapped_action :
            companion_map_action.exchange(MapAction::None, std::memory_order_relaxed);
        companion_held_action = AdvanceMapObjective(page, companion_held_action, now, objective_select_id);
        if (companion_held_action == MapAction::Center) {
            // Center never means Back, even when the source turned into World after the tap.
            if (MapSurface(page) == 1) {
                companion_follow_after = {};
                if (companion_follow.Center(ObserveMapFollowScope(page), MapFollow::Surface::District)) {
                    // An already queued drag must not immediately restore a hold after Center.
                    std::lock_guard lock(companion_drag_mutex);
                    companion_drag = {};
                }
            }
            companion_held_action = MapAction::None;
        } else if (companion_held_action >= MapAction::Left && companion_held_action <= MapAction::Down) {
            companion_follow_after = now + MapBrowseTime;
        } else if (Read<u32>(page + MapPageState) == DistrictMapActive &&
                   !MapMenuOpen(page)) {
            const float zoom = Read<float>(page + MapPageZoom);
            if (companion_held_action == MapAction::ZoomIn && zoom >= DistrictNormalZoom - .001f) {
                Write(page + MapPageZoom, std::min(DistrictMaxZoom, zoom * 1.25f));
                companion_held_action = MapAction::None;
            } else if (companion_held_action == MapAction::ZoomOut && zoom > DistrictNormalZoom) {
                Write(page + MapPageZoom, std::max(DistrictNormalZoom, zoom / 1.25f));
                companion_held_action = MapAction::None;
            }
        }
        companion_press_until = now + std::chrono::milliseconds(140);
    } else if (now >= companion_press_until) {
        companion_held_action = MapAction::None;
    }
    return WriteMapInput(input, previous, companion_held_action) ? objective_select_id : 0;
}

struct CandidateHeldPan {
    MapFollow::Scope scope;
    MapPoint before;
    MapPoint requested;
};

bool IsDisplayedPanSource(DisplayedMapDrag shown, MapFollow::Scope scope,
                          const Scene::CompanionMapFrameStamp& current, u64 now) {
    if (!shown.page || !shown.view || !shown.projection) return false;
    const auto& slot = companion_map_projections[shown.projection % MapProjectionHistory];
    // The guest controls thread is also this slot's sole writer.
    return slot.surface == 1 && slot.stamp.page_generation == shown.page &&
           slot.stamp.view_generation == shown.view && slot.follow_scope == scope &&
           ProjectionIsCurrent(slot.stamp, current, shown.projection, now);
}

bool CanApplyHeldPan(const MapDrag& drag, MapFollow::Scope scope) {
    if (!scope || !drag.first_follow.projection || !drag.last_follow.projection) return false;
    const auto current = CurrentCompanionMapFrameStamp();
    const auto now = MapBootMilliseconds();
    return IsDisplayedPanSource(drag.first_follow, scope, current, now) &&
           (drag.first_follow == drag.last_follow ||
            IsDisplayedPanSource(drag.last_follow, scope, current, now));
}

std::optional<CandidateHeldPan> UpdateCompanionMapView(VAddr page, VAddr controls, Clock::time_point now) {
    using namespace MenuKit;
    const VAddr marker = Read<VAddr>(page + MapPagePlayerMarker);
    const VAddr actor = Read<VAddr>(Game(PlayerActor));
    if (marker && actor && Read<u16>(actor + 0x80) == 5 &&
        Read<VAddr>(actor + 0x588) == controls && Read<u8>(marker + MapMarkerReady)) {
        Call<MapPageRoutine>(RefreshMapMarker)(marker);
    }

    const u32 state = Read<u32>(page + MapPageState);
    const u32 flags = Read<u32>(page + MapPageFlags);
    const bool world = flags & MapPageWorld;
    const bool menu_open = MapMenuOpen(page);
    const bool can_drag = !menu_open && state == (world ? WorldMapActive : DistrictMapActive);
    const auto hold_scope = ObserveMapFollowScope(page);
    companion_map_can_drag.store(can_drag, std::memory_order_relaxed);
    MapDrag drag;
    {
        std::lock_guard lock(companion_drag_mutex);
        drag = std::exchange(companion_drag, {.touching = can_drag && companion_drag.touching});
    }
    if (menu_open) companion_follow_after = now + MapBrowseTime;
    if (!can_drag) return {};
    if (drag.hold_motion && (world || !CanApplyHeldPan(drag, hold_scope))) {
        drag = {}; // Old/unstamped QA motion can neither move nor hold the new view.
        std::lock_guard lock(companion_drag_mutex);
        if (!companion_drag.has_motion) companion_drag.touching = false;
    }
    if (!world && companion_restore_view) {
        const auto view = std::exchange(companion_restore_view, {});
        if (view->pan) Write(page + DistrictPan, *view->pan);
        Write(page + MapPageZoom, view->zoom);
        companion_follow_after = view->follow_after;
    } else if (!world && std::exchange(companion_default_zoom_pending, false)) {
        Write(page + MapPageZoom, DistrictDefaultZoom);
    }
    const bool panning = drag.x != 0 || drag.y != 0;
    if (drag.touching || panning) companion_follow_after = now + MapBrowseTime;
    const bool held = hold_scope &&
        companion_follow.GetStatus(MapFollow::Surface::District, false, now) == MapFollow::Status::Held;
    if (!world && !held && marker && Read<u8>(marker + MapMarkerReady) &&
        now >= companion_follow_after) {
        const auto position = Read<MapPoint>(marker + MapMarkerPosition);
        const auto origin = Read<MapPoint>(page + MapPageOrigin);
        Write(page + DistrictPan, MapPoint{-origin[0] - position[0], -origin[1] - position[1]});
    }
    if (!panning) return {};

    const float zoom = Read<float>(page + MapPageZoom);
    const float scale = zoom * (world ? 9.0f : Read<float>(page + DistrictScale));
    if (!std::isfinite(scale) || scale <= 0) return {};
    // The game projects 20 map units across its 16:9 viewport at unit scale.
    const float units = MapViewportUnits / scale;
    const VAddr pan = page + (world ? WorldPan : DistrictPan);
    const auto offset = Read<MapPoint>(pan);
    const auto limits = Read<MapPoint>(page + (world ? WorldPanLimits : DistrictPanLimits));
    const MapPoint next{std::clamp(offset[0] + drag.x * units, -limits[0], limits[0]),
                        std::clamp(offset[1] - drag.y * units, -limits[1], limits[1])};
    Write(pan, next);
    Write(page + MapPageFlags, flags | MapPagePanning);
    if (drag.hold_motion && ObserveMapFollowScope(page) == hold_scope)
        return CandidateHeldPan{hold_scope, offset, next};
    return {};
}

void DrawCompanionMap(VAddr page) {
    using namespace MenuKit;
    companion_reticle = Read<VAddr>(page + MapPageReticle);
    const VAddr quick = Read<VAddr>(page + MapPageQuickMenu);
    const VAddr entries = quick && Read<u8>(quick + 0x38) ?
                              Read<VAddr>(quick + QuickMenuEntries) : 0;
    if (entries) {
        for (size_t i = 0; i < QuickMenuRows; ++i) {
            companion_quick_clips[i] = Read<VAddr>(entries + i * QuickMenuRowSize);
        }
    }
    Call<MapPageRoutine>(DrawMapPage)(page);
    companion_reticle = 0;
    companion_quick_clips = {};
}

void UpdateCompanionMap(VAddr controls) {
    using namespace MenuKit;
    const auto visit = companion_map_visit.load(std::memory_order_acquire);
    const bool wanted = companion_active.load(std::memory_order_relaxed) && MapVisit::Enabled(visit);
    if (!wanted && !companion_map_page) return;

    const VAddr menu = Read<VAddr>(Game(PauseMenu));
    const VAddr hud = Read<VAddr>(Game(HudMap));
    const VAddr manager = Read<VAddr>(Game(AreaManager));
    if (!wanted || !menu || !hud || !manager || Read<u32>(menu + MenuState) != MenuClosed ||
        (companion_map_page && (manager != companion_map_manager || hud != companion_map_hud))) {
        DestroyCompanionMap();
        return;
    }
    const auto now = Clock::now();
    const VAddr area = Read<u8>(manager + 0x348) ? 0 : Read<VAddr>(manager + 0x330);
    const MarkerRevision marker_revision{Read<u64>(hud + HudMarkerCount), live_marker_revision};
    // Flight can briefly clear or change the current area while the district is still loaded.
    const VAddr pending = area != companion_map_area ? area : 0;
    if (pending != companion_pending_area) {
        companion_pending_area = pending;
        companion_area_since = now;
    }
    if (marker_revision != companion_pending_markers) {
        companion_pending_markers = marker_revision;
        companion_markers_since = now;
    }
    // Scripts can register or reveal icons after the player and district are already active.
    const bool area_changed = pending && now - companion_area_since >= std::chrono::milliseconds(500);
    const bool markers_changed = area && !pending && marker_revision != companion_marker_revision &&
                                 now - companion_markers_since >= std::chrono::milliseconds(500);
    if ((area_changed || markers_changed) && companion_map_page && !companion_default_zoom_pending &&
        !companion_restore_view &&
        Read<u32>(companion_map_page + MapPageState) == DistrictMapActive &&
        !MapMenuOpen(companion_map_page)) {
        DistrictView view{.zoom = Read<float>(companion_map_page + MapPageZoom)};
        if (!area_changed) {
            view.pan = Read<MapPoint>(companion_map_page + DistrictPan);
            view.follow_after = companion_follow_after;
        }
        DestroyCompanionMap();
        companion_restore_view = view;
    }
    const VAddr input = Read<VAddr>(menu + PauseMenuInput);
    const u32 pool = Read<u32>(Game(ItemPool));
    if (!input || pool >= MapPoolCount) return;

    if (!companion_map_page) {
        if (!area) return;
        const auto refresh = Read<MapPageRoutine>(Read<VAddr>(hud));
        Core::Recompiled::Call(refresh, hud);
        companion_map_page = Call<PausePageFactory>(CreatePausePage)(menu, 1);
        companion_default_zoom_pending = !companion_restore_view.has_value();
        companion_map_manager = manager;
        companion_map_hud = hud;
        companion_map_area = area;
        companion_marker_revision = marker_revision;
        if (!companion_map_page) return;
        ++companion_map_page_generation;
    }

    // The page uses the pause menu's input object. Restore it before returning to gameplay.
    const auto input_data = Read<std::array<u8, 0x18d>>(input);
    const MapAction tap = companion_held_action == MapAction::None ?
                              ConsumeMapTap(companion_map_page, hud) : MapAction::None;
    const u64 objective_select_id = UpdateCompanionMapInput(input, tap, now);
    const auto candidate_hold = UpdateCompanionMapView(companion_map_page, controls, now);
    // The district-opening update starts the map tutorial in the shared caption HUD.
    // Its 0x118 gate at 0x12b57ea only starts it from zero. Use a temporary value outside
    // the two hint stages so the companion page cannot start or advance that tutorial.
    const VAddr tutorial = companion_map_page + MapPageTutorial;
    const bool bypass_tutorial =
        Read<u32>(companion_map_page + MapPageState) == DistrictMapOpening &&
        Read<u32>(tutorial) == MapTutorialInactive;
    if (bypass_tutorial)
        Write(tutorial, MapTutorialBypass);
    suppress_map_open_sound = companion_restore_view.has_value();
    Call<MapPageRoutine>(UpdateMapPage)(companion_map_page);
    suppress_map_open_sound = false;
    if (bypass_tutorial)
        Write(tutorial, MapTutorialInactive);
    const u32 state = Read<u32>(companion_map_page + MapPageState);
    if (state == MapPageClosed || companion_restore_view) {
        // Keep the last companion frame until the replacement page is ready to draw.
        Write(input, input_data);
        if (state == MapPageClosed) DestroyCompanionMap();
        return;
    }
    const VAddr taken = Game(ItemPoolTaken) + u64{pool} * sizeof(u32);
    const u32 first = Read<u32>(taken);
    const bool capture_pinch = district_pinch_metadata_requested.load(std::memory_order_relaxed);
    const u64 draw_session =
        (capture_pinch || state == DistrictMapActive) ? CompanionInputEpoch(false) : 0;
    const u64 before_target = map_clear_targets.Observe(state == DistrictMapActive && draw_session
                                                            ? ReadMapClearTarget() : std::nullopt);
    const auto before_follow = ObserveMapFollowScope(companion_map_page);
    DrawCompanionMap(companion_map_page);
    const u64 item_range = u64{first} << 32 | Read<u32>(taken);
    Write(input, input_data);
    const bool world = Read<u32>(companion_map_page + MapPageFlags) & MapPageWorld;
    const bool menu_open = MapMenuOpen(companion_map_page);
    const bool district_ready = !world && !menu_open && state == DistrictMapActive;
    const VAddr player = Read<VAddr>(companion_map_page + MapPagePlayerMarker);
    const unsigned surface = MapSurface(companion_map_page);
    const auto after_follow = ObserveMapFollowScope(companion_map_page);
    auto shown_follow = surface == 1 && before_follow == after_follow
                            ? after_follow : MapFollow::Scope{};
    // A draw can run guest code. Don't attach its successor's identity to the outgoing image.
    const u64 after_target = map_clear_targets.Observe(before_target && district_ready && surface == 1
                                                           ? ReadMapClearTarget() : std::nullopt);
    const u64 target = Detail::StableMapDrawTarget(before_target, after_target);
    u32 display;
    Scene::CompanionMapFrameStamp stamp;
    {
        std::lock_guard lock(companion_drag_mutex);
        std::unique_lock foreground(readiness_mutex, std::defer_lock);
        if (shown_follow) {
            // Give the bitmap's immutable stamp the same ordering as a host or policy edge.
            // The ordinary/default map path never takes this extra readiness lock.
            foreground.lock();
            const auto journal = journal_scope.Read();
            if (companion_map_visit.load(std::memory_order_acquire) != shown_follow.demand ||
                control_readiness.Epoch(false, MapBootMilliseconds()) != shown_follow.host ||
                !journal.Accepts(shown_follow.journal)) {
                shown_follow = {};
            } else if (candidate_hold && candidate_hold->scope == shown_follow) {
                const auto actual = Read<MapPoint>(companion_map_page + DistrictPan);
                if (actual == candidate_hold->requested)
                    companion_follow.HoldAfterAppliedPan(shown_follow, MapFollow::Surface::District,
                                                          candidate_hold->before, actual);
            }
        }
        const bool held = shown_follow && companion_follow.GetStatus(
            MapFollow::Surface::District, false, now) == MapFollow::Status::Held;
        const bool following = district_ready && !held && (!MapVisit::Hold(visit) || shown_follow) &&
                               player && Read<u8>(player + MapMarkerReady) &&
                               now >= companion_follow_after;
        display = (world ? std::to_underlying(MapDisplay::World) : 0) |
                  (following ? std::to_underlying(MapDisplay::Following) : 0) |
                  (menu_open ? std::to_underlying(MapDisplay::Menu) : 0) |
                  (district_ready ? std::to_underlying(MapDisplay::DistrictReady) : 0) |
                  (target ? std::to_underlying(MapDisplay::Waypoint) : 0) |
                  (held ? std::to_underlying(MapDisplay::BrowseHeld) : 0);
        stamp = PublishCompanionMapStamp(pool, item_range, display, surface);
        transition.Draw({stamp.page_generation, stamp.view_generation, stamp.projection_revision,
                         surface}, Clock::now());
    }
    ObserveObjectiveDraw(objective_select_id, stamp);
    RememberMapProjection(companion_map_page, stamp, surface, capture_pinch ? draw_session : 0,
                          {stamp.page_generation, stamp.view_generation, stamp.projection_revision,
                           draw_session, target}, shown_follow);
    companion_map_display.store(display, std::memory_order_relaxed);
    companion_map_seen.store(now.time_since_epoch().count(), std::memory_order_relaxed);
}

bool ValidPosition(float x, float z) {
    return std::isfinite(x) && std::isfinite(z) && std::abs(x) < 10000000 &&
           std::abs(z) < 10000000;
}

std::string ReadAreaName(VAddr node) {
    VAddr data = 0;
    if (!node || !ReadGuest(node + 0x90, data) || !data) return {};
    std::string name;
    for (size_t i = 0; i < 128; ++i) {
        char ch = 0;
        if (!ReadGuest(data + i, ch)) return {};
        if (!ch) return name;
        if (ch < 32 || ch > 126) return {};
        name += ch;
    }
    return {};
}

bool AreaPosition(VAddr area, const std::array<float, 4>& position, float& local_x,
                  float& local_y, float& local_z) {
    std::array<float, 4> rotation{}, translation{};
    if (!ReadGuest(area + 0x2b0, rotation) || !ReadGuest(area + 0x2c0, translation)) return false;
    float norm = 0;
    for (float component : rotation) norm += component * component;
    if (!std::isfinite(norm) || std::abs(norm - 1.0f) > 0.02f) return false;
    const float inverse_length = 1.0f / std::sqrt(norm);
    const float qx = -rotation[0] * inverse_length, qy = -rotation[1] * inverse_length;
    const float qz = -rotation[2] * inverse_length, qw = rotation[3] * inverse_length;
    const float x = position[0] - translation[0], y = position[1] - translation[1];
    const float z = position[2] - translation[2];
    const float tx = 2 * (qy * z - qz * y);
    const float ty = 2 * (qz * x - qx * z);
    const float tz = 2 * (qx * y - qy * x);
    local_x = x + qw * tx + qy * tz - qz * ty;
    local_y = y + qw * ty + qz * tx - qx * tz;
    local_z = z + qw * tz + qx * ty - qy * tx;
    return std::isfinite(local_x) && std::isfinite(local_y) && std::isfinite(local_z) &&
           std::abs(local_x) < 10000000 && std::abs(local_y) < 10000000 &&
           std::abs(local_z) < 10000000;
}

// GameDatabase tables use FNV-1a keys in an unsigned red-black tree. Values are tagged.
u32 DatabaseKey(std::string_view name) {
    u32 hash = 0x811c9dc5;
    for (unsigned char byte : name) hash = (hash ^ byte) * 0x1000193;
    return hash;
}

bool HasTag(VAddr value, u32 tag) {
    u32 flags = 0;
    return ReadGuest(value, flags) && (flags & 7) == tag;
}

VAddr FindKeyNode(VAddr head, u32 key) {
    VAddr node = 0;
    if (!ReadGuest(head + 8, node)) return 0;
    for (int depth = 0; node && node != head && depth < 64; ++depth) {
        u8 sentinel = 0;
        u32 candidate = 0;
        if (!ReadGuest(node + 0x19, sentinel) || sentinel ||
            !ReadGuest(node + 0x20, candidate)) return 0;
        if (candidate == key) return node;
        if (!ReadGuest(node + (key < candidate ? 0 : 0x10), node)) return 0;
    }
    return 0;
}

VAddr DatabaseValue(VAddr table, std::string_view name) {
    VAddr storage = 0, head = 0, value = 0;
    if (!HasTag(table, 0) || !ReadGuest(table + 0x28, storage) || !storage ||
        !ReadGuest(storage + 8, head) || !head) return 0;
    const VAddr node = FindKeyNode(head, DatabaseKey(name));
    return node && ReadGuest(node + 0x28, value) ? value : 0;
}

struct DatabaseNode {
    VAddr left, parent, right;
    u8 color, sentinel;
    u8 padding[6];
    u32 key, alignment;
    VAddr value;
};
static_assert(offsetof(DatabaseNode, value) == 0x28);

template <typename Visitor>
bool VisitTree(VAddr head, Visitor visitor, size_t limit) {
    VAddr root = 0;
    if (!head || !ReadGuest(head + 8, root)) return false;
    std::vector<VAddr> pending{root};
    size_t visited = 0;
    while (!pending.empty()) {
        const VAddr address = pending.back();
        pending.pop_back();
        if (address == head) continue;
        DatabaseNode node{};
        if (++visited > limit || !ReadGuest(address, node) || node.sentinel) return false;
        if (!visitor(address, node)) return false;
        pending.push_back(node.left);
        pending.push_back(node.right);
    }
    return true;
}

template <typename Visitor>
bool VisitDatabase(VAddr table, Visitor visitor, size_t limit) {
    VAddr storage = 0, head = 0;
    if (!HasTag(table, 0) || !ReadGuest(table + 0x28, storage) ||
        !ReadGuest(storage + 8, head)) return false;
    return VisitTree(head, [&](VAddr, const DatabaseNode& node) {
        return visitor(node.key, node.value);
    }, limit);
}

std::string MarkerKey(VAddr address) {
    std::array<char, 64> text{};
    if (!ReadGuest(address, text)) return {};
    std::string_view key(text.begin(), std::ranges::find(text, '\0'));
    if (key.size() == text.size() || key.find_first_not_of(
            "abcdefghijklmnopqrstuvwxyz0123456789_") != std::string_view::npos) return {};
    return std::string(key);
}

bool IsMissionId(std::string_view id) {
    const size_t prefix = id.starts_with("eps") ? 3 : 2;
    return id.size() == prefix + 2 &&
           (id.starts_with("ep") || id.starts_with("sm") || id.starts_with("cm") ||
            id.starts_with("dm")) &&
           id.substr(prefix).find_first_not_of("0123456789") == std::string_view::npos;
}

std::string_view MarkerMission(std::string_view title) {
    constexpr std::string_view prefix = "ui_map_msinfo_main_";
    if (!title.starts_with(prefix)) return {};
    title.remove_prefix(prefix.size());
    return IsMissionId(title) ? title : std::string_view{};
}

std::string RegisteredMission(VAddr node) {
    const std::string title = MarkerKey(node + 0xdc);
    if (auto mission = MarkerMission(title); !mission.empty()) return std::string(mission);
    return std::string(MarkerMission(MarkerKey(node + 0x11c)));
}

std::optional<std::string> SelectedMission(VAddr hud, VAddr hud_state) {
    VAddr target = 0, head = 0;
    u32 key = 0;
    if (!ReadGuest(hud_state + HudNavigationTarget, target)) {
        return std::nullopt;
    }
    if (!target) {
        return std::string{};
    }
    if (!ReadGuest(target + SceneObjectKey, key) || !ReadGuest(hud + 0x28, head) || !head) {
        return std::nullopt;
    }
    const VAddr node = FindKeyNode(head, key);
    return node ? std::optional{RegisteredMission(node)} : std::nullopt;
}

VAddr ReadHudState() {
    VAddr manager = 0, state = 0;
    return ReadGlobal(HudManager, manager) && ReadGuest(manager + 8, state) ? state : 0;
}

std::vector<MapMarker> SampleMapMarkers(const Metrics& player) {
    std::vector<MapMarker> result;
    VAddr manager = 0;
    u8 unavailable = 1;
    if (!player.position_valid || !ReadGlobal(AreaManager, manager) || !manager ||
        !ReadGuest(manager + 0x348, unavailable) || unavailable) return result;

    VAddr map = 0, head = 0;
    std::unordered_map<u32, VAddr> marker_nodes;
    bool marker_registry_read = false;
    if (ReadGlobal(HudMap, map) && map && ReadGuest(map + 0x28, head)) {
        // MapMarker registration stores the scene object name and its icon and title keys here.
        marker_registry_read = VisitTree(head, [&](VAddr address, const DatabaseNode& node) {
            marker_nodes.emplace(node.key, address);
            return true;
        }, 512);
        if (!marker_registry_read) marker_nodes.clear();
    }
    std::vector<u32> active_marker_keys;

    // Follow the same child and sibling links as Area.getActiveAreas and the game's map update.
    struct Children { VAddr next, end; };
    std::vector<Children> pending;
    VAddr child = 0;
    if (ReadGuest(manager + 0x1c0, child)) pending.push_back({child, manager + 0x1c8});
    for (size_t visited = 0; !pending.empty() && visited < 8192; ++visited) {
        auto& siblings = pending.back();
        VAddr object = 0;
        if (!siblings.next || siblings.next == siblings.end ||
            !ReadGuest(siblings.next + 0x20, object) || !object) {
            pending.pop_back();
            continue;
        }
        if (!ReadGuest(object + 0x198, siblings.next)) siblings.next = siblings.end;

        u32 name_hash = 0;
        if (!marker_nodes.empty() && ReadGuest(object + 0x98, name_hash)) {
            auto marker = marker_nodes.find(name_hash);
            if (marker != marker_nodes.end()) {
                // The original map uses this scene flag to decide whether to show the marker.
                u8 flags = 0;
                std::array<float, 4> position{};
                if (ReadGuest(object + 0x74, flags) && (flags & 2) &&
                    ReadGuest(object + 0x2c0, position) && ValidPosition(position[0], position[2])) {
                    active_marker_keys.push_back(name_hash);
                    auto mission = RegisteredMission(marker->second);
                    if (!mission.empty()) {
                        result.push_back({std::move(mission), position[0], position[2], name_hash});
                    }
                    marker_nodes.erase(marker);
                }
            }
        }
        if (pending.size() < 32 && ReadGuest(object + 0x1c0, child) &&
            child && child != object + 0x1c8) {
            pending.push_back({child, object + 0x1c8});
        }
    }
    if (marker_registry_read) {
        std::ranges::sort(active_marker_keys);
        if (active_marker_keys != live_marker_keys) {
            live_marker_keys = std::move(active_marker_keys);
            ++live_marker_revision;
        }
    }
    const auto distance = [&](const auto& item) {
        return std::hypot(item.x - player.world_x, item.z - player.world_z);
    };
    std::ranges::stable_sort(result, {}, distance);
    return result;
}

std::optional<int> DatabaseNumber(VAddr table, std::string_view name) {
    const VAddr value = DatabaseValue(table, name);
    float number = 0;
    if (!HasTag(value, 1) || !ReadGuest(value + 0x24, number) ||
        !std::isfinite(number) || number < 0 || number > 100000000 ||
        std::floor(number) != number) return std::nullopt;
    return static_cast<int>(number);
}

std::optional<std::string> DatabaseString(VAddr table, std::string_view name) {
    const VAddr value = DatabaseValue(table, name);
    u64 size = 0, capacity = 0;
    if (!HasTag(value, 3) || !ReadGuest(value + 0x40, size) ||
        !ReadGuest(value + 0x48, capacity) || size > 128 || size > capacity) return std::nullopt;
    VAddr data = value + 0x30;
    if (capacity >= 16 && !ReadGuest(data, data)) return std::nullopt;
    std::string result;
    for (u64 i = 0; i < size; ++i) {
        char byte = 0;
        if (!ReadGuest(data + i, byte) || byte < 32 || byte > 126) return std::nullopt;
        result += byte;
    }
    return result;
}

int NamedTalismanId(u32 packed) {
    VAddr head = 0, node = 0;
    if (!ReadGlobal(0x1ec3498, head) || !ReadGuest(head + 8, node)) return 0;
    const u32 key = packed & 0x0fffffff;
    for (int depth = 0; node && node != head && depth < 32; ++depth) {
        u8 sentinel = 0;
        u32 candidate = 0;
        if (!ReadGuest(node + 0x19, sentinel) || sentinel ||
            !ReadGuest(node + 0x1c, candidate)) return 0;
        if (candidate == key) {
            int id = 0;
            return ReadGuest(node + 0x20, id) && id >= 16 && id <= 255 ? id : 0;
        }
        if (!ReadGuest(node + (key < candidate ? 0 : 0x10), node)) return 0;
    }
    return 0;
}

const auto& MissionKeys() {
    static const auto keys = [] {
        std::unordered_map<u32, std::string> result;
        for (const char* prefix : {"ep", "eps", "sm", "cm", "dm"}) {
            for (int i = 0; i <= 99; ++i) {
                char name[8];
                std::snprintf(name, sizeof(name), "%s%02d", prefix, i);
                result.emplace(DatabaseKey(name), name);
            }
        }
        return result;
    }();
    return keys;
}

std::optional<std::vector<std::string>> AvailableMissions(VAddr states, VAddr locks,
                                                          VAddr finished,
                                                          std::optional<int> cleared_episodes) {
    // DatabaseValue returns zero both for a missing key and a failed tree lookup. Only
    // a complete VisitDatabase walk proves that a sparse auxiliary flag has no entry.
    const auto visit = [&](Detail::MissionTable table, const auto& visitor) {
        switch (table) {
        case Detail::MissionTable::States: return VisitDatabase(states, visitor, 256);
        case Detail::MissionTable::Finished: return VisitDatabase(finished, visitor, 1024);
        case Detail::MissionTable::Locks: return VisitDatabase(locks, visitor, 1024);
        }
        return false;
    };
    const auto number = [](VAddr value) -> std::optional<float> {
        float n = 0;
        if (!HasTag(value, 1) || !ReadGuest(value + 0x24, n)) return std::nullopt;
        return n;
    };
    const auto boolean = [](VAddr value) -> std::optional<bool> {
        u8 flag = 0;
        if (!HasTag(value, 4) || !ReadGuest(value + 0x21, flag) || flag > 1) return std::nullopt;
        return flag == 1;
    };
    return Detail::CollectAvailableMissions(MissionKeys(), visit, number, boolean, cleared_episodes);
}

std::string SampleMissionObjective(Core::MemoryManager* memory) {
    // The v1.11 map reads the key stored by HUD:setMainMenuObjectParam and resolves
    // it against the currently loaded text banks, including mission-specific banks.
    constexpr VAddr MenuSystem = 0x1eee178;
    constexpr VAddr TextBanks = 0x1f270a0;
    constexpr VAddr FindTextRecord = 0x15165c0;
    constexpr u64 KeyData = 0x58, KeySize = 0x68, KeyCapacity = 0x70;
    constexpr size_t InlineCapacity = 15;
    constexpr size_t TextHeaderSize = 0x1c;
    std::array<char, 129> key{};
    VAddr banks = 0;
    {
        Core::MemoryManager::GuestCopyScope guest_copy(memory);
        VAddr menu = 0;
        u64 size = 0, capacity = 0;
        if (!ReadGlobal(MenuSystem, menu) || !menu ||
            !ReadGuest(menu + KeySize, size) || !ReadGuest(menu + KeyCapacity, capacity) ||
            size == 0 || size >= key.size() || size > capacity ||
            !ReadGlobal(TextBanks, banks) || !banks) return {};
        VAddr data = menu + KeyData;
        if ((capacity > InlineCapacity && !ReadGuest(data, data)) ||
            !ReadGuestBytes(data, key.data(), size + 1) || key[size] != '\0') return {};
    }
    using FindText = VAddr PS4_SYSV_ABI (*)(VAddr, const char*);
    const VAddr record = MenuKit::Call<FindText>(FindTextRecord)(banks, key.data());
    Core::MemoryManager::GuestCopyScope guest_copy(memory);
    u16 size = 0;
    if (!record || !ReadGuest(record + sizeof(u16), size) || size == 0 || size > 1024) return {};
    std::string objective(size, '\0');
    if (!ReadGuestBytes(record + TextHeaderSize, objective.data(), objective.size())) return {};
    return objective;
}

std::string SampleJournal(std::string objective) {
    using nlohmann::json;
    json result = json::object();
    VAddr database = 0;
    if (!ReadGlobal(0x1ec28d0, database) || !database) return result.dump();
    const VAddr saved = DatabaseValue(database, "Savedata");
    if (!HasTag(saved, 0)) return result.dump();
    const VAddr event = DatabaseValue(saved, "EventManageFlags");
    for (const char* key : {"CurrentMissionName", "CurrentMissionType", "CurrentBgSet",
                            "ReadyMissionName", "ReadyMissionType", "CurrentFreeMode",
                            "EventCheckPoint", "MissionReplay", "ChallengeType"}) {
        if (auto value = DatabaseString(event, key)) result[key] = *value;
    }
    if (!objective.empty()) result["missionObjective"] = std::move(objective);
    for (const char* key : {"CurrentEpisodeNum", "ClearEpisodeNum", "ClearSideNum"}) {
        if (auto value = DatabaseNumber(event, key)) result[key] = *value;
    }
    const VAddr mission_menu = DatabaseValue(saved, "Menu");
    const VAddr mission_states = DatabaseValue(mission_menu, "EventStateFlags");
    const auto clear_count = result.find("ClearEpisodeNum");
    if (auto available = AvailableMissions(
            mission_states, DatabaseValue(mission_menu, "EventLockFlags"),
            DatabaseValue(saved, "EventFinishedFlags"),
            clear_count != result.end() ? std::optional{clear_count->get<int>()} : std::nullopt)) {
        result["availableMissions"] = std::move(*available);
    }
    VAddr hud = 0;
    if (const VAddr state = ReadHudState(); state && ReadGlobal(HudMap, hud) && hud) {
        if (auto selected = SelectedMission(hud, state)) {
            result["selectedMission"] = std::move(*selected);
            result["waypointRevision"] = ++waypoint_revision;
        }
    }
    const VAddr clears = DatabaseValue(saved, "EventClearFlags");
    if (HasTag(clears, 0)) {
        json groups = json::array();
        const auto current = result.value("CurrentMissionName", std::string{});
        const auto current_key = DatabaseKey(current);
        const auto& mission_keys = MissionKeys();
        const bool complete = VisitDatabase(
            clears, [&](u32 group_key, VAddr group) {
                const auto entry = mission_keys.find(group_key);
                if (entry == mission_keys.end()) return true;
                int marked = 0, total = 0;
                std::optional<bool> current_stage_marked;
                const bool stages_read = VisitDatabase(group, [&](u32 key, VAddr value) {
                    float flag = 0;
                    if (!HasTag(value, 1) || !ReadGuest(value + 0x24, flag) ||
                        !std::isfinite(flag)) return false;
                    ++total;
                    if (flag > 0) ++marked;
                    if (!current.empty() && key == current_key) current_stage_marked = flag > 0;
                    return true;
                }, 128);
                if (stages_read && total) {
                    const auto& name = entry->second;
                    groups.push_back({{"id", name}, {"marked", marked}, {"total", total}});
                    if (current_stage_marked.has_value()) {
                        result["activeMissionProgress"] = {{"id", name}, {"marked", marked},
                                                            {"total", total}, {"stageMarked", *current_stage_marked}};
                    }
                }
                return stages_read;
            }, 256);
        if (complete) {
            std::sort(groups.begin(), groups.end(), [](const json& a, const json& b) {
                return a.at("id").get_ref<const std::string&>() <
                       b.at("id").get_ref<const std::string&>();
            });
            result["missionFlags"] = std::move(groups);
        }
    }
    const VAddr player = DatabaseValue(saved, "Player");
    const VAddr levels = DatabaseValue(player, "PowerUp");
    const VAddr caps = DatabaseValue(player, "LevelCap");
    for (const char* key : {"Level", "Experience"}) {
        if (auto value = DatabaseNumber(player, key)) result[key] = *value;
    }
    for (const char* key : {"Combat", "Dodge", "GravityKick", "Grab", "Slider", "SpecialAtk"}) {
        if (auto value = DatabaseNumber(levels, key)) result["upgrades"][key]["level"] = *value;
        if (auto value = DatabaseNumber(caps, key)) result["upgrades"][key]["cap"] = *value;
    }
    const VAddr gems = DatabaseValue(DatabaseValue(saved, "GemInfo"), "PreciousGemNum");
    const auto gems_high = DatabaseNumber(gems, "Hi");
    const auto gems_low = DatabaseNumber(gems, "Lo");
    if (gems_high && gems_low && *gems_high <= 15 && *gems_low <= 65535) {
        result["gems"] = (*gems_high << 16) | *gems_low;
    }
    const VAddr inventory = DatabaseValue(saved, "Talisman");
    const VAddr equipped = DatabaseValue(saved, "TalismanEquipped");
    std::array<int, 3> slots{-1, -1, -1};
    for (int i = 0; i < 3; ++i) {
        const char* key = std::array{"Shape1", "Shape2", "Shape3"}[i];
        if (auto value = DatabaseNumber(equipped, key); value && *value <= 999) slots[i] = *value;
    }
    if (HasTag(equipped, 0)) result["equipped"] = slots;
    if (HasTag(inventory, 0)) {
        json items = json::array();
        int readable = 0;
        std::array<int, 4> loaded_thresholds{};
        std::array<int, 4> rarity_thresholds{20, 45, 65, 90};
        if (ReadGlobal(0x1ec34b0, loaded_thresholds) && loaded_thresholds.front() > 0 &&
            loaded_thresholds.back() <= 255 &&
            std::is_sorted(loaded_thresholds.begin(), loaded_thresholds.end())) {
            rarity_thresholds = loaded_thresholds;
        }
        static const auto slot_keys = [] {
            std::unordered_map<u32, int> keys;
            for (int slot = 1; slot <= 999; ++slot) {
                char name[8];
                std::snprintf(name, sizeof(name), "Slot%03d", slot);
                keys.emplace(DatabaseKey(name), slot);
            }
            return keys;
        }();
        const bool complete = VisitDatabase(inventory, [&](u32 key, VAddr value) {
            const auto found = slot_keys.find(key);
            if (found == slot_keys.end()) return false;
            const int slot = found->second;
            std::array<float, 4> lanes{};
            if (!HasTag(value, 2) || !ReadGuest(value + 0x30, lanes) ||
                !std::isfinite(lanes[0]) || !std::isfinite(lanes[1]) || !std::isfinite(lanes[2]) ||
                lanes[0] < -32768 || lanes[0] > 65535 || lanes[1] < 0 || lanes[1] > 65535 ||
                std::floor(lanes[0]) != lanes[0] || std::floor(lanes[1]) != lanes[1]) return false;
            ++readable;
            const u32 high = static_cast<u16>(static_cast<int>(lanes[0]));
            const u32 packed = (high << 16) | static_cast<u32>(lanes[1]);
            const u32 shape = (packed >> 24) & 15;
            if (!shape) return true;
            const u32 strongest_skill = std::max({(packed >> 16) & 255, (packed >> 8) & 255, packed & 255});
            const int color = static_cast<int>(std::lower_bound(
                rarity_thresholds.begin(), rarity_thresholds.end(), static_cast<int>(strongest_skill)) -
                rarity_thresholds.begin());
            items.push_back({{"slot", slot}, {"shape", shape}, {"nameId", NamedTalismanId(packed)},
                             {"color", color},
                             {"skills", {(packed >> 16) & 255, (packed >> 8) & 255, packed & 255}},
                             {"protected", lanes[2] != 0 || (packed & 0x10000000) != 0},
                             {"equipped", std::find(slots.begin(), slots.end(), slot) != slots.end()}});
            return true;
        }, 999);
        if (complete && readable == 999) {
            std::sort(items.begin(), items.end(), [](const json& a, const json& b) {
                return a["slot"].get<int>() < b["slot"].get<int>();
            });
            result["talismans"] = std::move(items);
        }
    }
    // nativeJournal passes this JSON through JNI's modified UTF-8 API.
    return result.dump(-1, ' ', true, json::error_handler_t::replace);
}

// The game's getEnergy/getEnergyMax Lua bindings read these fields from the active player.
Metrics SampleMetrics(VAddr controls, Detail::CompanionControlReadiness::Actor& ready_actor) {
    Metrics result;
    VAddr owner = 0, player = 0;
    u32 scene = 0, owner_scene = 0;
    u16 type = 0;
    if (!ReadGlobal(PlayerActor, owner) || !owner ||
        !ReadGuest(owner + 0x588, player) || !player ||
        !ReadGuest(player + 0x80, type) || type != 5 ||
        !ReadGlobal(0x1f2edfc, scene) || !ReadGuest(owner + 0x28, owner_scene) ||
        (player != controls && (!scene || scene != owner_scene))) return result;

    // The game's area query reads the active actor's translation from this transform.
    std::array<float, 4> position{};
    u16 actor_type = 0;
    const bool player_actor = ReadGuest(owner + 0x80, actor_type) && actor_type == 5;
    VAddr menu = 0;
    u32 menu_state = 0;
    // Sampling metrics may use another entry point for the same scene. Input may not: require
    // the active player's own control hook and the closed gameplay menu, not its last known style.
    if (player_actor && player == controls && ReadGlobal(MenuKit::PauseMenu, menu) && menu &&
        ReadGuest(menu + MenuState, menu_state) && menu_state == MenuClosed) {
        ready_actor = {owner, player, owner_scene};
    }
    if (player_actor && ReadGuest(owner + 0x2c0, position) &&
        std::all_of(position.begin(), position.begin() + 3, [](float coordinate) {
            return std::isfinite(coordinate) && std::abs(coordinate) < 10000000;
        })) {
        // Match getRecentAreaName and the game's inverse area transform.
        VAddr manager = 0, area = 0;
        u8 unavailable = 1;
        if (ReadGlobal(AreaManager, manager) && manager &&
            ReadGuest(manager + 0x348, unavailable) && !unavailable &&
            ReadGuest(manager + 0x330, area) && area) {
            result.area = ReadAreaName(area);
            result.position_valid = !result.area.empty() &&
                AreaPosition(area, position, result.x, result.y, result.z);
            result.world_x = position[0];
            result.world_z = position[2];
        }
    }

    // Player.getAbility reads this mask. Lunar (Mars internally) and Jupiter are bits 2 and 3.
    u64 abilities = 0;
    if (ReadGuest(player + 0x4910, abilities)) {
        result.styles = 1 | static_cast<u32>((abilities >> 1) & 6);
    }
    float health = 0, maximum = 0, gravity = 0;
    if (ReadGuest(player + 0x4920, health) && ReadGuest(player + 0x4928, maximum)) {
        if (std::isfinite(maximum) && maximum < 1.0f) {
            float base = 0, bonus = 0;
            if (ReadGuest(player + 0x4924, base) && ReadGlobal(0x1ec2864, bonus) &&
                std::isfinite(base) && std::isfinite(bonus)) {
                maximum = std::clamp(base + std::ceil(bonus), 0.0f, 1000.0f);
            } else {
                maximum = 0;
            }
        }
        if (std::isfinite(health) && std::isfinite(maximum) && maximum > 0 &&
            health >= 0 && health <= 1000.0f) {
            result.health = health;
            result.health_max = maximum;
        }
    }
    if (ReadGuest(player + 0x5460, gravity) && std::isfinite(gravity) &&
        gravity >= 0 && gravity <= 100.0f) result.gravity = gravity;

    VAddr energy_config = 0;
    u32 special = 0, special_max = 0;
    if (ReadGuest(player + 0x5364, special) && ReadGlobal(0x1f2ee68, energy_config) &&
        energy_config && ReadGuest(energy_config + 0xeeb8, special_max) &&
        special_max > 0 && special <= special_max) {
        result.special = static_cast<float>(special);
        result.special_max = static_cast<float>(special_max);
    }

    // The precious-gem getter combines two 16-bit values stored as floats.
    VAddr high = 0, low = 0;
    float high_value = 0, low_value = 0;
    if (ReadGlobal(0x1ec33e0, high) && ReadGlobal(0x1ec33f8, low) && high && low &&
        ReadGuest(high + 0x24, high_value) && ReadGuest(low + 0x24, low_value) &&
        std::isfinite(high_value) && std::isfinite(low_value) &&
        high_value >= 0 && high_value <= 15 && low_value >= 0 && low_value <= 65535) {
        const u32 gems = (static_cast<u32>(high_value) << 16) | static_cast<u32>(low_value);
        if (gems <= 999999) result.gems = static_cast<int>(gems);
    }
    return result;
}

// Opt-in QA only. Check ATrace once per admitted sampling batch, never on skipped hooks
// or UI reads of cached values. The slices exclude the outer gates and cache publication.
class GuestSampleTrace {
public:
    template <typename F>
    auto Measure([[maybe_unused]] const char* label, F&& sample) const {
#if defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
        if (enabled) ATrace_beginSection(label);
        struct EndSection {
            bool enabled;
            ~EndSection() {
                if (enabled) ATrace_endSection();
            }
        } end{enabled};
#endif
        return sample();
    }

private:
#if defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
    const bool enabled = ATrace_isEnabled();
#endif
};

void UpdateMetrics(VAddr controls, bool valid_control_style, u64 observed_epoch,
                   u64 generation, u64 session) {
    if (!generation || !session) return;
    const auto now = Clock::now();
    std::unique_lock lock(metrics_mutex, std::try_to_lock);
    if (!lock || now - sampled_at < std::chrono::milliseconds(100) ||
        journal_scope.Read().Observation() != generation) return;
    const auto produced_ms = MapBootMilliseconds();
    auto* memory = Core::Memory::Instance();
    if (!memory) return;
    const GuestSampleTrace trace;
    Detail::CompanionControlReadiness::Actor ready_actor{};
    {
        Core::MemoryManager::GuestCopyScope guest_copy(memory);
        auto next = trace.Measure("GR2GuestMetrics", [&] {
            return SampleMetrics(controls, ready_actor);
        });
        sampled_at = now;
        if (!valid_control_style) ready_actor = {};
        // Do not re-open a scope after title based on lingering Savedata/HUD globals alone.
        if (!journal_scope.ObservePlayer(generation, static_cast<bool>(ready_actor))) return;
        metrics = std::move(next);
        const bool first_sample = metrics_generation != generation;
        metrics_generation = generation;
        metrics_session = session;
        if (first_sample || !metrics.position_valid ||
            now - map_sampled_at >= std::chrono::milliseconds(750)) {
            scene_markers = trace.Measure("GR2GuestMarkers", [&] {
                return SampleMapMarkers(metrics);
            });
            map_sampled_at = now;
        }
    }
    {
        std::lock_guard ready_lock(readiness_mutex);
        control_readiness.Observe(observed_epoch, produced_ms, ready_actor);
    }
    if (journal_generation != generation || journal_session != session || journal_refresh_requested ||
        now - journal_sampled_at >= std::chrono::seconds(1)) {
        auto objective = companion_active.load(std::memory_order_relaxed) ?
            trace.Measure("GR2GuestObjective", [&] { return SampleMissionObjective(memory); }) :
            std::string{};
        Core::MemoryManager::GuestCopyScope guest_copy(memory);
        journal = trace.Measure("GR2GuestJournal", [&] {
            return SampleJournal(std::move(objective));
        });
        journal_generation = generation;
        journal_session = session;
        journal_sampled_at = now;
        journal_refresh_requested = false;
    }
}

enum class MissionWaypointStep { Wait, Reject, AlreadySelected, Set };
struct MissionWaypointPlan {
    MissionWaypointStep step;
    VAddr hud = 0;
    VAddr state = 0;
    u32 key = EmptyMarkerKey;
};

MissionWaypointPlan ResolveMissionWaypoint(const MissionMailbox::Request& request) {
    using namespace MenuKit;
    VAddr hud = 0;
    const VAddr hud_state = ReadHudState();
    if (!hud_state || !ReadGlobal(HudMap, hud) || !hud) return {MissionWaypointStep::Wait};
    if (request.clear) {
        if (SelectedMission(hud, hud_state) != request.mission) return {MissionWaypointStep::Reject};
        return {MissionWaypointStep::Set, hud, hud_state, EmptyMarkerKey};
    }
    if (SelectedMission(hud, hud_state) == request.mission) {
        return {MissionWaypointStep::AlreadySelected};
    }
    u32 key = EmptyMarkerKey;
    {
        std::lock_guard lock(metrics_mutex);
        const auto marker = std::ranges::find(scene_markers, request.mission, &MapMarker::mission);
        if (marker != scene_markers.end()) key = marker->key;
    }
    // Resolve the current registry identity before a setter that can replace existing navigation.
    VAddr head = 0;
    if (!ReadGuest(hud + 0x28, head) || !head) return {MissionWaypointStep::Wait};
    using NavigationNameRoutine = VAddr PS4_SYSV_ABI (*)(VAddr, u32);
    const auto name = Read<NavigationNameRoutine>(Read<VAddr>(hud) + HudNavigationNameMethod);
    const auto has_object = [&](u32 candidate) { return Core::Recompiled::Call(name, hud, candidate); };
    if (key != EmptyMarkerKey && Detail::IsExactMissionMarker(
            key, request.mission, [&](u32 candidate) { return FindKeyNode(head, candidate); },
            RegisteredMission, has_object)) {
        return {MissionWaypointStep::Set, hud, hud_state, key};
    }

    // Without a verified scene match, demand one unambiguous live registry key.
    Detail::UniqueMissionKey candidates;
    const bool complete = VisitTree(head, [&](VAddr address, const DatabaseNode& node) {
        if (node.key == EmptyMarkerKey || RegisteredMission(address) != request.mission ||
            !has_object(node.key)) return true;
        return candidates.Observe(node.key);
    }, 512);
    const auto found = candidates.Result(complete);
    return found ? MissionWaypointPlan{MissionWaypointStep::Set, hud, hud_state, *found}
                 : MissionWaypointPlan{MissionWaypointStep::Wait};
}

void UpdateMissionWaypoint() {
    std::optional<MissionMailbox::Request> request;
    {
        std::lock_guard lock(mission_waypoint_mutex);
        request = mission_waypoints.Pending(Clock::now());
    }
    if (!request) return;
    const auto plan = ResolveMissionWaypoint(*request); // Read-only; may call back into the guest.
    if (plan.step == MissionWaypointStep::Wait) return;
    if (!request->clear && plan.step == MissionWaypointStep::Set) {
        VAddr head = 0;
        const VAddr node = ReadGuest(plan.hud + 0x28, head) && head ? FindKeyNode(head, plan.key) : 0;
        if (!node || RegisteredMission(node) != request->mission) return;
    }
    {
        std::lock_guard lock(mission_waypoint_mutex);
        if (plan.step == MissionWaypointStep::Reject) {
            mission_waypoints.Cancel(request->id);
            return;
        }
        if (!mission_waypoints.Claim(request->id, Clock::now())) return;
    }
    const bool confirmed = plan.step == MissionWaypointStep::AlreadySelected ||
        (SetMapWaypoint(plan.hud, plan.key) &&
         (request->clear ? NavigationTarget() == VAddr{0}
                         : SelectedMission(plan.hud, plan.state) == request->mission));
    MissionWaypointReply reply{.status = confirmed ? 1 : -1};
    if (confirmed) {
        std::lock_guard lock(metrics_mutex);
        reply.revision = ++waypoint_revision;
        if (!request->clear) {
            reply.selected = request->mission;
        }
        journal_refresh_requested = true;
    }
    {
        std::lock_guard lock(mission_waypoint_mutex);
        mission_waypoints.Finish(request->id, std::move(reply));
    }
}
#endif

void PS4_SYSV_ABI OnControls(u32, const Hooks::Registers* registers, u64) {
#ifdef __ANDROID__
    const u64 observed_generation = journal_scope.Read().Observation();
    const auto [observed_epoch, session] =
        companion_active.load(std::memory_order_relaxed) ? [] {
            std::lock_guard lock(readiness_mutex);
            return std::pair{control_readiness.BeginObservation(), control_readiness.Epoch(false, 0)};
        }() : std::pair<u64, u64>{};
#endif
    const u32 type = *reinterpret_cast<const u32*>(g_base + ControlType - Hooks::CodeBase);
    const u32 style = *reinterpret_cast<const u32*>(registers->rdi + StyleOffset);
#ifdef __ANDROID__
    if (companion_active.load(std::memory_order_relaxed)) {
        UpdateMetrics(registers->rdi, type < Input::GameFunctions::TypeCount && style <= 2,
                      observed_epoch, observed_generation, session);
        UpdateMissionWaypoint();
    }
    UpdateCompanionMap(registers->rdi);
#endif
    if (type >= Input::GameFunctions::TypeCount || style > 2) {
        return;
    }
    Input::GameFunctions::SetGameState(type, static_cast<Input::GameFunctions::Style>(style));
    if (g_kept_type.exchange(type) != type) {
        Settings::Values values = Settings::Get();
        values.mouse.control_type = type;
        Settings::Set(values);
    }
}

} // namespace

#ifdef __ANDROID__
Metrics ReadMetrics() {
    std::lock_guard lock(metrics_mutex);
    if (!journal_scope.Read().Accepts(metrics_generation) ||
        Clock::now() - sampled_at > std::chrono::seconds(2)) return {};
    std::lock_guard ready_lock(readiness_mutex);
    if (!control_readiness.AcceptsSession(metrics_session)) return {};
    return metrics;
}

Journal ReadJournal() {
    std::lock_guard lock(metrics_mutex);
    const auto scope = journal_scope.Read();
    if (!scope.Accepts(journal_generation) || journal.empty() || journal == "{}")
        return {"{}", false, scope.generation};
    // A new JNI read can still see data sampled before pause. Keep that data recorded only.
    std::lock_guard ready_lock(readiness_mutex);
    const bool live = control_readiness.AcceptsSession(journal_session) &&
                      Clock::now() - journal_sampled_at <= std::chrono::seconds(3);
    return {journal, live, scope.generation};
}

u64 JournalGeneration() {
    return journal_scope.Read().generation;
}

void SetCompanionTitleActive(bool active) {
    using Phase = Detail::CompanionJournalScope::Phase;
    if ((journal_scope.Read().phase == Phase::Title) == active) return;
    std::scoped_lock lock(readiness_mutex, mission_waypoint_mutex);
    if (!journal_scope.SetTitle(active) || !active) return;
    // Cached samples are tagged with the old generation. Do not block title or re-enter
    // metrics_mutex while a journal sampler may be calling back into guest code.
    control_readiness.InvalidateControls();
    mission_waypoints.Stop(); // Only unclaimed work is canceled; never undo a guest setter.
}

void SetCompanionHostForeground(bool active) {
    std::scoped_lock lock(readiness_mutex, mission_waypoint_mutex);
    control_readiness.SetHost(active);
    // Serialize pause with command submission and claim, not with guest resolution.
    mission_waypoints.SetHostForeground(active);
}

u64 CompanionInputEpoch(bool needs_controls) {
    std::lock_guard lock(readiness_mutex);
    return control_readiness.Epoch(needs_controls, MapBootMilliseconds());
}

bool ApplyCompanionInput(u64 epoch, bool needs_controls, void (*apply)(void*), void* data) {
    // Serialize the one committed synthetic down edge with pause/teardown and actor replacement.
    // Release is never conditional, even if the session ends after the down edge.
    std::lock_guard lock(readiness_mutex);
    if (!epoch || epoch != control_readiness.Epoch(needs_controls, MapBootMilliseconds())) {
        return false;
    }
    apply(data);
    return true;
}

void SetCompanionActive(bool active) {
    {
        std::lock_guard lock(readiness_mutex);
        control_readiness.SetPresentation(active);
    }
    if (!active) InterruptMapObjective();
    std::lock_guard lock(mission_waypoint_mutex);
    companion_active.store(active, std::memory_order_relaxed);
    if (!active) mission_waypoints.Stop();
}

void SetCompanionMapRequested(bool requested) {
    {
        std::lock_guard lock(companion_drag_mutex);
        const auto previous = companion_map_visit.load(std::memory_order_relaxed);
        companion_map_visit.store(MapVisit::Request(previous, requested), std::memory_order_release);
    }
    if (!requested) {
        InterruptMapObjective();
        companion_map_seen.store(0, std::memory_order_relaxed);
        InvalidateCompanionMapStamp();
        companion_map_action.store(MapAction::None, std::memory_order_relaxed);
        std::lock_guard lock(companion_drag_mutex);
        companion_drag = {};
        companion_tap.reset();
        inspector_tickets.Retire();
        transition.Cancel(transition.Current());
        if (map_tap_result == 0) map_tap_result = -1;
    }
}

bool SetCompanionMapHoldAfterPan(bool hold) {
    std::lock_guard lock(companion_drag_mutex);
    const auto visit = companion_map_visit.load(std::memory_order_relaxed);
    if (!MapVisit::Enabled(visit) || (hold && !CompanionMapOpen())) return false;
    const auto next = MapVisit::SelectHold(visit, hold);
    if (next != visit) {
        companion_map_visit.store(next, std::memory_order_release);
        companion_drag.first_follow = companion_drag.last_follow = {};
    }
    return true;
}

bool CompanionMapOpen() {
    const auto seen = companion_map_seen.load(std::memory_order_relaxed);
    return companion_active.load(std::memory_order_relaxed) &&
           MapVisit::Enabled(companion_map_visit.load(std::memory_order_acquire)) && seen != 0 &&
           Clock::now() - Clock::time_point(Clock::duration(seen)) < std::chrono::seconds(1);
}

u32 CompanionMapDisplay() {
    return companion_map_display.load(std::memory_order_relaxed);
}

void SetDistrictPinchMetadataRequested(bool requested) {
    district_pinch_metadata_requested.store(requested, std::memory_order_relaxed);
}

std::optional<DisplayedDistrictPinchFrame> ReadDisplayedDistrictPinchFrame(
    u64 page, u64 view, u64 projection) {
    if (!page || !view || !projection ||
        !district_pinch_metadata_requested.load(std::memory_order_relaxed)) return {};
    std::optional<DisplayedDistrictPinchFrame> shown;
    {
        auto& slot = companion_map_projections[projection % MapProjectionHistory];
        std::unique_lock lock(slot.snapshot_mutex, std::try_to_lock);
        if (!lock || !slot.district_pinch) return {};
        shown = slot.district_pinch;
    }
    const auto current = MarkerFrameFromStamp(CurrentCompanionMapFrameStamp());
    if (!Detail::MatchesDistrictPinchFrame(*shown, current, page, view, projection,
                                            CompanionInputEpoch(false), MapBootMilliseconds()))
        return {};
    return shown;
}

std::optional<ProjectedMarkerSnapshot> ReadProjectedMapMarkers(u64 page, u64 view, u64 projection,
                                                               bool retain_inspector_ticket) {
    if (!page || !view || !projection) return {};
    const auto session = CompanionInputEpoch(false);
    if (!session) return {};
    const auto current = MarkerFrameFromStamp(CurrentCompanionMapFrameStamp());
    Detail::MarkerFrame shown{};
    std::array<ProjectedMapMarker, MaxMapMarkers> copy; // only [0,count) is copied and consumed
    std::array<Detail::InspectorMarker, MaxMapMarkers> original;
    size_t count;
    {
        auto& slot = companion_map_projections[projection % MapProjectionHistory];
        std::unique_lock lock(slot.snapshot_mutex, std::try_to_lock);
        // If the writer is producing/wrapping this slot, do not block or substitute a newer frame.
        if (!lock || slot.draw_session != session || !slot.readable || !slot.all_geometry_finite ||
            slot.surface != 1 || slot.count > copy.size()) return {};
        shown = MarkerFrameFromStamp(slot.stamp);
        if (!Detail::MatchesMarkerFrame(shown, current, page, view, projection, MapBootMilliseconds()))
            return {};
        count = slot.count;
        std::copy_n(slot.markers.begin(), count, copy.begin());
        if (retain_inspector_ticket)
            for (size_t i = 0; i < count; ++i)
                original[i] = {slot.markers[i].marker, slot.marker_addresses[i]};
    }
    auto result = Detail::SummarizeProjectedMarkers(shown, std::span{copy}.first(count));
    // Recheck after the copy/sort; a destroyed, changed or expired view is not an empty map.
    if (session != CompanionInputEpoch(false) ||
        !Detail::MatchesMarkerFrame(shown, MarkerFrameFromStamp(CurrentCompanionMapFrameStamp()),
                                    page, view, projection, MapBootMilliseconds())) return {};
    if (result && retain_inspector_ticket) {
        std::array<Detail::InspectorMarker, ProjectedMarkerSnapshot::Capacity> entries;
        size_t retained = 0;
        const auto source = std::span{original}.first(count);
        for (const auto& projected : std::span{result->markers}.first(result->count)) {
            const auto found = std::ranges::find(source, projected.marker, &Detail::InspectorMarker::marker);
            if (found != source.end() && found->address) entries[retained++] = *found;
        }
        std::lock_guard lock(companion_drag_mutex);
        if (!CompanionMapOpen() || transition.Pending(Clock::now())) return {};
        result->inspector_ticket = inspector_tickets.Open(shown, session, std::span{entries}.first(retained));
    }
    return result;
}

u64 RequestMapObjective(u64 page, u64 view) {
    std::lock_guard lock(objective_mutex);
    const auto stamp = CurrentCompanionMapFrameStamp();
    const auto now = Clock::now();
    if (!CompanionMapOpen() || !page || !view || stamp.page_generation != page ||
        stamp.view_generation != view || !(stamp.view_state & std::to_underlying(MapDisplay::DistrictReady)) ||
        (!objective.result && now < objective.expires)) return 0;
    objective = {.id = objective.id + 1, .page = page, .view = view,
                 .expires = now + std::chrono::seconds(2), .result = 0};
    return objective.id;
}

s64 MapObjectiveResult(u64 id) {
    std::lock_guard lock(objective_mutex);
    if (!id || id != objective.id) return ObjectiveInterrupted;
    if (objective.result > 0) {
        const auto stamp = CurrentCompanionMapFrameStamp();
        if (stamp.page_generation != objective.page || stamp.view_generation != objective.view)
            objective.result = ObjectiveInterrupted;
    }
    if (!objective.result && Clock::now() >= objective.expires) objective.result = ObjectiveTimedOut;
    return objective.result;
}

void CancelMapObjective(u64 id) {
    std::lock_guard lock(objective_mutex);
    if (id && id == objective.id && !objective.result) objective.result = ObjectiveInterrupted;
}

bool SendCompanionMapAction(MapAction action) {
    std::lock_guard lock(companion_drag_mutex);
    if (transition.Pending(Clock::now())) return false;
    auto pending = MapAction::None;
    return CompanionMapOpen() && companion_map_action.compare_exchange_strong(
                                     pending, action, std::memory_order_relaxed);
}

u64 RequestMapTransition(MapAction action, u64 page, u64 view, u64 projection, float x, float y) {
    if (action != MapAction::None && action != MapAction::Select && action != MapAction::Back &&
        action != MapAction::Menu && action != MapAction::World) return 0;
    if (action == MapAction::None &&
        (!std::isfinite(x) || !std::isfinite(y) || std::abs(x) > .5f || std::abs(y) > .5f)) return 0;
    std::lock_guard lock(companion_drag_mutex);
    const auto stamp = CurrentCompanionMapFrameStamp();
    const u64 session = CompanionInputEpoch(false);
    if (!session || !page || page != stamp.page_generation || view != stamp.view_generation ||
        !projection || projection > stamp.projection_revision ||
        (action == MapAction::None && !(stamp.view_state & std::to_underlying(MapDisplay::Menu))) ||
        companion_map_action.load(std::memory_order_relaxed) != MapAction::None || map_tap_result == 0) {
        return 0;
    }
    const u64 id = transition.Begin({page, view, projection}, Clock::now());
    if (id) {
        transition_action = action;
        transition_point = {x, y};
        transition_session = session;
        companion_drag = {};
        InterruptMapObjective();
    }
    return id;
}

MapTransitionReply MapTransitionResult(u64 request) {
    std::lock_guard lock(companion_drag_mutex);
    if (!CompanionMapOpen() || CompanionInputEpoch(false) != transition_session) {
        transition.Cancel(request);
        return {};
    }
    const auto reply = transition.Result(request, Clock::now());
    if (reply.frame.page) {
        const auto current = CurrentCompanionMapFrameStamp();
        if (reply.frame.page != current.page_generation || reply.frame.view != current.view_generation)
            return {};
    }
    return {reply.status, reply.frame.page, reply.frame.view, reply.frame.projection};
}

void CancelMapTransition(u64 request) {
    std::lock_guard lock(companion_drag_mutex);
    transition.Cancel(request);
}

bool DragCompanionMap(float x, float y, bool active, u64 page, u64 view, u64 projection) {
    if (!std::isfinite(x) || !std::isfinite(y)) return false;
    std::lock_guard lock(companion_drag_mutex);
    if (!CompanionMapOpen() || !companion_map_can_drag.load(std::memory_order_relaxed) ||
        transition.Pending(Clock::now())) {
        if (!active) companion_drag = {};
        return false;
    }
    if (x != 0.f || y != 0.f) {
        const DisplayedMapDrag source{page, view, projection};
        companion_drag.hold_motion |= projection != 0;
        if (!companion_drag.has_motion) {
            companion_drag.first_follow = source;
            companion_drag.has_motion = true;
        } else if (!projection || page != companion_drag.first_follow.page ||
                   view != companion_drag.first_follow.view) {
            // The combined motion must stay in an exact, uninterrupted displayed view.
            companion_drag.first_follow = {};
        }
        if (!companion_drag.last_follow.projection ||
            projection >= companion_drag.last_follow.projection)
            companion_drag.last_follow = source;
        else companion_drag.first_follow = {}; // Reordered samples cannot bracket the batch.
    }
    companion_drag.x = std::clamp(companion_drag.x + x, -1.0f, 1.0f);
    companion_drag.y = std::clamp(companion_drag.y + y, -1.0f, 1.0f);
    companion_drag.touching = active;
    return true;
}

void CancelCompanionMapDrag() {
    std::lock_guard lock(companion_drag_mutex);
    companion_drag = {};
}

static u64 QueueMapTapLocked(MapTap tap) {
    if (!CompanionMapOpen() || transition.Pending(Clock::now())) return 0;
    tap.id = ++last_map_tap;
    tap.expires = Clock::now() + std::chrono::seconds(3);
    companion_tap = tap;
    map_tap_result = 0;
    return tap.id;
}

static u64 QueueMapTap(MapTap tap) {
    std::lock_guard lock(companion_drag_mutex);
    return QueueMapTapLocked(tap);
}

u64 SetCompanionInspectorMarker(u64 ticket, u64 page, u64 view, u64 projection,
                                MapMarkerIdentity marker) {
    if (!ticket || !page || !view || !projection) return 0;
    const auto session = CompanionInputEpoch(false);
    Detail::MarkerFrame shown{};
    VAddr address = 0;
    {
        auto& slot = companion_map_projections[projection % MapProjectionHistory];
        std::unique_lock lock(slot.snapshot_mutex, std::try_to_lock);
        if (!session || !lock || slot.draw_session != session) return 0;
        shown = MarkerFrameFromStamp(slot.stamp);
        if (shown.page != page || shown.view != view || shown.projection != projection) return 0;
        address = UniqueInspectorAddress(slot, marker);
    }
    const Detail::InspectorSetSource source{ticket, session, shown, {marker, address}};
    if (!Detail::AcceptsInspectorSet(source, MarkerFrameFromStamp(CurrentCompanionMapFrameStamp()),
                                     CompanionInputEpoch(false), MapBootMilliseconds())) return 0;
    std::lock_guard lock(companion_drag_mutex);
    if (map_tap_result == 0 ||
        inspector_tickets.Resolve(ticket, session, page, view, marker) != source.candidate)
        return 0;
    return QueueMapTapLocked({.inspector = source, .projection_revision = projection});
}

void CloseCompanionMarkerInspector(u64 ticket) {
    if (!ticket) return;
    std::lock_guard lock(companion_drag_mutex);
    inspector_tickets.Retire(ticket);
    if (companion_tap && companion_tap->inspector && companion_tap->inspector->ticket == ticket) {
        companion_tap.reset();
        if (map_tap_result == 0) map_tap_result = -1;
    }
}

u64 TapCompanionMap(u64 projection_revision, float x, float y, float radius) {
    if (!projection_revision || !std::isfinite(x) || !std::isfinite(y) || !std::isfinite(radius) ||
        std::abs(x) > .5f || std::abs(y) > .5f || radius <= 0) return 0;
    return QueueMapTap({.position = {x, y}, .radius = std::min(radius, .06f),
                        .projection_revision = projection_revision});
}

u64 ClearCompanionMapWaypoint(u64 page, u64 view, u64 projection) {
    if (!page || !view || !projection) return 0;
    Detail::MapClearSource source;
    Detail::MarkerFrame shown;
    {
        auto& slot = companion_map_projections[projection % MapProjectionHistory];
        std::unique_lock lock(slot.snapshot_mutex, std::try_to_lock);
        if (!lock || slot.surface != 1) return 0;
        source = slot.clear_source;
        shown = MarkerFrameFromStamp(slot.stamp);
    }
    if (source.page != page || source.view != view || source.projection != projection ||
        !Detail::AcceptsMapClear(source, shown, MarkerFrameFromStamp(CurrentCompanionMapFrameStamp()),
                                CompanionInputEpoch(false), source.target, MapBootMilliseconds())) return 0;
    return QueueMapTap({.clear = source, .projection_revision = projection});
}

int MapWaypointResult(u64 request) {
    std::lock_guard lock(companion_drag_mutex);
    return request && request == last_map_tap ? map_tap_result : -1;
}

u64 RequestMissionWaypoint(std::string mission, bool clear) {
    if (!IsMissionId(mission)) return 0;
    std::lock_guard lock(mission_waypoint_mutex);
    if (!companion_active.load(std::memory_order_relaxed) ||
        journal_scope.Read().phase != Detail::CompanionJournalScope::Phase::Gameplay) return 0;
    return mission_waypoints.Submit(std::move(mission), clear, Clock::now());
}

void CancelMissionWaypoint(u64 request) {
    std::lock_guard lock(mission_waypoint_mutex);
    mission_waypoints.Cancel(request);
}

MissionWaypointReply MissionWaypointResult(u64 request) {
    std::lock_guard lock(mission_waypoint_mutex);
    return mission_waypoints.Result(request, Clock::now());
}

bool DrawCompanionMapClip(VAddr handle, VAddr context, void PS4_SYSV_ABI (*draw)(u64, u64)) {
    using namespace MenuKit;
    if (!handle) return false;
    if (handle == companion_reticle) return true;
    if (!context || std::ranges::find(companion_quick_clips, handle) == companion_quick_clips.end()) {
        return false;
    }

    using Matrix = std::array<float, 16>;
    const auto original = Read<Matrix>(context);
    auto enlarged = original;
    for (size_t i = 0; i < enlarged.size(); i += 4) {
        enlarged[i] = original[i] * QuickMenuScale +
                      original[i + 3] * (1 - QuickMenuScale) * QuickMenuAnchor;
        enlarged[i + 1] = original[i + 1] * QuickMenuScale;
    }

    // Attached labels are drawn separately in 1920x1080 canvas coordinates.
    constexpr float anchor_x = (1.0f + QuickMenuAnchor) * 960.0f;
    constexpr float anchor_y = 540.0f;
    struct TextTransform {
        VAddr matrix;
        Matrix original;
    };
    std::array<TextTransform, 2> labels{};
    const auto* first = Read<const AttachedText*>(handle + HandleFirstText);
    const auto* last = Read<const AttachedText*>(handle + HandleLastText);
    size_t count = 0;
    for (auto* text = first; text != last && count < labels.size(); ++text) {
        if (!text->text) continue;
        const VAddr matrix = text->text + TextCanvasMatrix;
        const auto placement = Read<Matrix>(matrix);
        labels[count++] = {matrix, placement};
        auto scaled = placement;
        for (size_t i = 0; i < 12; i += 4) {
            scaled[i] *= QuickMenuScale;
            scaled[i + 1] *= QuickMenuScale;
        }
        scaled[12] = anchor_x + (placement[12] - anchor_x) * QuickMenuScale;
        scaled[13] = anchor_y + (placement[13] - anchor_y) * QuickMenuScale;
        Write(matrix, scaled);
    }

    Write(context, enlarged);
    Core::Recompiled::Call(draw, handle, context);
    Write(context, original);
    for (size_t i = 0; i < count; ++i) {
        Write(labels[i].matrix, labels[i].original);
    }
    return true;
}

Scene::CompanionMapFrameStamp CompanionMapItemStamp(u32 pool, VAddr item) {
    if (pool >= MapPoolCount) return {};
    const u64 range = companion_map_items[pool].load(std::memory_order_acquire);
    if (!range) return {};
    const VAddr base = MenuKit::Read<VAddr>(MenuKit::Game(ItemPools) + u64{pool} * sizeof(VAddr));
    const auto contains = [base, item](u64 candidate) {
        return item >= base + (candidate >> 32) && item < base + static_cast<u32>(candidate);
    };
    if (!contains(range)) return {};
    std::lock_guard lock(companion_map_stamp_mutex);
    return contains(companion_map_items[pool].load(std::memory_order_relaxed))
               ? companion_map_stamps[pool]
               : Scene::CompanionMapFrameStamp{};
}

Scene::CompanionMapFrameStamp CurrentCompanionMapFrameStamp() {
    std::lock_guard lock(companion_map_stamp_mutex);
    return CompanionMapOpen() ? companion_map_current_stamp : Scene::CompanionMapFrameStamp{};
}

void ForgetCompanionMapItems(u32 pool) {
    if (pool >= MapPoolCount) return;
    std::lock_guard lock(companion_map_stamp_mutex);
    companion_map_items[pool].store(0, std::memory_order_relaxed);
    companion_map_stamps[pool] = {};
}

bool NativeMapOpen() {
    if (!companion_active.load(std::memory_order_relaxed) || !g_base) return false;
    auto* memory = Core::Memory::Instance();
    if (!memory) return false;
    Core::MemoryManager::GuestCopyScope guest_copy(memory);
    VAddr menu = 0, current = 0, pending = 0;
    s32 page = -1;
    u32 state = 0;
    // The pause menu's current page, active page object and transition state in v1.11.
    return ReadGlobal(MenuKit::PauseMenu, menu) && menu &&
           ReadGuest(menu + 0xc8, page) && page == 1 &&
           ReadGuest(menu + 0xe0, current) && current &&
           ReadGuest(menu + 0xe8, pending) && !pending &&
           ReadGuest(menu + 0x110, state) && (state & ~1u) == 4;
}

#endif

bool Install(VAddr module_base, Xbyak::CodeGenerator& c, size_t capacity) {
    g_base = module_base;
    const u32 type = Settings::Get().mouse.control_type;
    g_kept_type.store(type);
    Input::GameFunctions::SetControlType(type);
    const Hooks::Result result =
        Hooks::ObserveEntry(module_base, Controls, c, capacity, &OnControls, 0);
    if (!Hooks::Hooked(result)) {
        LOG_ERROR(Render_Vulkan, "GR2port: the player's controls are not the expected code");
        return false;
    }
#ifdef __ANDROID__
    if (!Hooks::Hooked(
            Hooks::ObserveEntry(module_base, OpenPauseMenu, c, capacity, &OnOpenPauseMenu, 0))) {
        LOG_ERROR(Render_Vulkan, "GR2port: the native map's pause entry is not the expected code");
        return false;
    }
    const void* original = nullptr;
    if (!Hooks::Hooked(Hooks::Replace(module_base, PlayMenuSound, c, capacity,
                                      Hooks::HostTarget(&PlayCompanionMapSound), &original))) {
        LOG_ERROR(Render_Vulkan, "GR2port: the native map's sound entry is not the expected code");
        return false;
    }
    play_menu_sound = reinterpret_cast<MenuSoundRoutine>(const_cast<void*>(original));
#endif
    return true;
}

} // namespace Gr2Port::PlayerControl
