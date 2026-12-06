// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <cstddef>
#ifdef __ANDROID__
#include <string>
#include "graphics/gr2port/companion_district_pinch_frame.h"
#include "graphics/gr2port/companion_projected_markers.h"
#endif

#include "common/types.h"

#ifdef __ANDROID__
namespace Gr2Port::Scene {
struct CompanionMapFrameStamp;
}
#endif

namespace Xbyak {
class CodeGenerator;
}

// The player's controls. FUN_008f6430 runs them each frame, with the control type of the game's
// Controls option and the gravity style the player has. The keyboard's game functions follow both,
// and the control type seen last is kept for the keyboard prompts of the next start.
namespace Gr2Port::PlayerControl {

/// Observes the player's controls.
bool Install(VAddr module_base, Xbyak::CodeGenerator& c, size_t capacity);

#ifdef __ANDROID__
struct Metrics {
    float health = -1.0f;
    float health_max = -1.0f;
    float gravity = -1.0f;
    float special = -1.0f;
    float special_max = -1.0f;
    int gems = -1;
    u32 styles = 0;
    bool position_valid = false;
    std::string area;
    float x = 0, y = 0, z = 0;
    float world_x = 0, world_z = 0;
};

Metrics ReadMetrics();
struct Journal {
    std::string data;
    bool live = false;
    u64 generation = 0; // Anonymous process-local title generation, not a save/slot identity.
};

Journal ReadJournal();
u64 JournalGeneration();
void SetCompanionTitleActive(bool active);
enum class MapAction : u32 {
    None,
    Left,
    Right,
    Up,
    Down,
    ZoomOut,
    ZoomIn,
    Select,
    Back,
    Menu,
    World,
    Center,
    // Objective selection uses a page-scoped, acknowledged request, not a button action.
};

enum class MapDisplay : u32 {
    World = 1,
    Following = 2,
    Menu = 4,
    DistrictReady = 8,
    Waypoint = 16,
    BrowseHeld = 32,
};

void SetCompanionHostForeground(bool active);
void SetCompanionActive(bool active);
u64 CompanionInputEpoch(bool needs_controls);
bool ApplyCompanionInput(u64 epoch, bool needs_controls, void (*apply)(void*), void* data);
void SetCompanionMapRequested(bool requested);
bool SetCompanionMapHoldAfterPan(bool hold);
bool CompanionMapOpen();
u32 CompanionMapDisplay();
// Reads only host-owned geometry of the requested displayed district frame. nullopt is
// unavailable/stale, not a verified empty list; duplicate IDs and truncation are explicit.
std::optional<ProjectedMarkerSnapshot> ReadProjectedMapMarkers(u64 page, u64 view, u64 projection,
                                                               bool retain_inspector_ticket);
u64 SetCompanionInspectorMarker(u64 ticket, u64 page, u64 view, u64 projection,
                                MapMarkerIdentity marker);
void CloseCompanionMarkerInspector(u64 ticket);
// Value-only; query the image actually displayed. Unavailable for other map modes or zooms.
// A future opt-in gesture consumer can turn on metadata capture before requesting a fresh frame.
void SetDistrictPinchMetadataRequested(bool requested);
std::optional<DisplayedDistrictPinchFrame> ReadDisplayedDistrictPinchFrame(
    u64 page, u64 view, u64 projection);
bool SendCompanionMapAction(MapAction action);
// None means a hit-tested Quick Menu tap at (x,y); buttons use World/Menu/Back/Select.
u64 RequestMapTransition(MapAction action, u64 page, u64 view, u64 projection, float x, float y);
struct MapTransitionReply {
    int status = -2;
    u64 page = 0, view = 0, projection = 0;
};
MapTransitionReply MapTransitionResult(u64 request);
void CancelMapTransition(u64 request);
bool DragCompanionMap(float x, float y, bool active, u64 page = 0, u64 view = 0,
                      u64 projection = 0);
void CancelCompanionMapDrag();
u64 TapCompanionMap(u64 projection_revision, float x, float y, float radius);
// Clear only the waypoint actually displayed in this District frame, never its replacement.
u64 ClearCompanionMapWaypoint(u64 page, u64 view, u64 projection);
int MapWaypointResult(u64 request);
u64 RequestMapObjective(u64 page, u64 view);
// 0 = pending, positive = first resulting district projection, negative = non-success.
s64 MapObjectiveResult(u64 id);
void CancelMapObjective(u64 id);
u64 RequestMissionWaypoint(std::string mission, bool clear);
void CancelMissionWaypoint(u64 request);
struct MissionWaypointReply {
    int status = 0;
    u64 revision = 0;
    std::string selected;
};
MissionWaypointReply MissionWaypointResult(u64 request);
bool DrawCompanionMapClip(VAddr handle, VAddr context, void PS4_SYSV_ABI (*draw)(u64, u64));
Scene::CompanionMapFrameStamp CompanionMapItemStamp(u32 pool, VAddr item);
Scene::CompanionMapFrameStamp CurrentCompanionMapFrameStamp();
void ForgetCompanionMapItems(u32 pool);
bool NativeMapOpen();
#endif

} // namespace Gr2Port::PlayerControl
