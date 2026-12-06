// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <memory>
#include <mutex>
#include <vector>
#include <time.h>
#include <SDL3/SDL_timer.h>
#include "core/libraries/pad/pad.h"
#include "graphics/gr2port/companion_camera_commands.h"
#include "graphics/gr2port/photo_ui.h"
#include "graphics/gr2port/player_control.h"
#include "graphics/gr2port/settings.h"
#if defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
#include "graphics/gr2port/companion_map_ticket_trace.h"
#endif
#include "input/controller.h"
#include "input/game_functions.h"
#include "companion_game_text.h"
#include <jni.h>
#include <SDL3/SDL_init.h>
#include "graphics/gr2port/screenshot.h"
#include "common/stb.h"
#include <nlohmann/json.hpp>
#include "common/singleton.h"
#include "core/game_check/trophy_list.h"
#include "core/language/language.h"
#include "core/prompt_packs/prompt_packs.h"
#include "core/prompt_packs/gnf.h"

namespace {

using Input::GameController;
using Input::GameFunctions::Style;
using Button = Libraries::Pad::OrbisPadButtonDataOffset;
using Gr2Port::PlayerControl::MapAction;

std::atomic<bool> companion_busy{false};

// The viewfinder has its own request lifetime; previews and pad presses are independent.
constexpr u64 ViewfinderTimeoutMs = 1500;
enum ViewfinderResult : int { ViewfinderPending, ViewfinderHidden, ViewfinderShown,
                              ViewfinderUnavailable = -1, ViewfinderTimedOut = -2 };
struct ViewfinderRequest {
    u64 id = 0;
    u64 started = 0;
    u64 tab_session = 0;
    u64 foreground = 0;
    bool hide = false;
    ViewfinderResult result = ViewfinderPending;
};
std::mutex viewfinder_mutex;
Gr2Port::CompanionCameraCommands camera_commands; // Access only under viewfinder_mutex.
u64 next_viewfinder_request = 0;
ViewfinderRequest viewfinder_request;

u64 ViewfinderClockMs() {
    timespec now{};
    if (clock_gettime(CLOCK_BOOTTIME, &now) != 0) return 0;
    return static_cast<u64>(now.tv_sec) * 1000 + static_cast<u64>(now.tv_nsec) / 1000000;
}

bool ViewfinderExpired() {
    const u64 now = ViewfinderClockMs();
    return now < viewfinder_request.started ||
           now - viewfinder_request.started >= ViewfinderTimeoutMs;
}

void SDLCALL ApplyViewfinderRequest(void* userdata) {
    const std::unique_ptr<u64> id(static_cast<u64*>(userdata));
    const std::lock_guard lock(viewfinder_mutex);
    if (!camera_commands.Active() || viewfinder_request.id != *id ||
        viewfinder_request.result != ViewfinderPending) return;
    if (ViewfinderExpired()) {
        viewfinder_request.result = ViewfinderTimedOut;
        return;
    }
    const bool committed = camera_commands.Commit(
        viewfinder_request.tab_session, viewfinder_request.foreground, [](u64 foreground) {
            return Gr2Port::PlayerControl::ApplyCompanionInput(
                foreground, false, [](void*) {
                    using namespace Gr2Port::PhotoUi;
                    if (CameraOut() && Hidden() != viewfinder_request.hide) ToggleHidden();
                    viewfinder_request.result = CameraOut() && Hidden() == viewfinder_request.hide
                        ? (viewfinder_request.hide ? ViewfinderHidden : ViewfinderShown)
                        : ViewfinderUnavailable;
                }, nullptr);
        });
    if (!committed) viewfinder_request.result = ViewfinderUnavailable;
}

enum class CompanionAction : int {
    Normal, Lunar, Jupiter, Map, Menu, Camera, HideUi, Collection, PictureRoll, Capture,
    MapLeft, MapRight, MapUp, MapDown, MapZoomOut, MapZoomIn, MapSelect, MapBack,
    MapMenu, MapWorld, MapCenter
};
static_assert(static_cast<int>(CompanionAction::MapCenter) -
                  static_cast<int>(CompanionAction::MapLeft) + 1 ==
              static_cast<int>(MapAction::Center));

bool IsCameraPress(CompanionAction action) {
    return action == CompanionAction::Camera || action == CompanionAction::Collection ||
           action == CompanionAction::PictureRoll;
}

bool IsStyle(CompanionAction action) {
    return action <= CompanionAction::Jupiter;
}

Button ActionButton(CompanionAction action) {
    switch (action) {
    case CompanionAction::Map: return Button::Right;
    case CompanionAction::Menu: return Button::Options;
    case CompanionAction::Camera: return Button::Up;
    case CompanionAction::MapZoomOut: return Button::L2;
    case CompanionAction::MapZoomIn: return Button::R2;
    case CompanionAction::MapSelect: return Button::Cross;
    case CompanionAction::MapBack: return Button::Circle;
    case CompanionAction::MapMenu: return Button::Square;
    case CompanionAction::MapWorld: return Button::Triangle;
    default: return Button::None;
    }
}

struct CompanionPress {
    GameController* controller;
    CompanionAction action;
};

void ApplyCompanionPress(const CompanionPress& press, bool down) {
    using namespace Input::GameFunctions;
    auto* controller = press.controller;
    if (press.action >= CompanionAction::MapLeft && press.action <= CompanionAction::MapDown) {
        const bool horizontal = press.action <= CompanionAction::MapRight;
        const bool negative = press.action == CompanionAction::MapLeft ||
                              press.action == CompanionAction::MapUp;
        const auto axis = horizontal ? Input::Axis::LeftX : Input::Axis::LeftY;
        const int value = negative ? 0 : 255;
        if (down || controller->ReadState().axes[std::to_underlying(axis)] == value)
            controller->Axis(axis, down ? value : 128, false);
    } else if (press.action == CompanionAction::MapZoomOut ||
               press.action == CompanionAction::MapZoomIn) {
        const auto axis = press.action == CompanionAction::MapZoomOut
                              ? Input::Axis::TriggerLeft : Input::Axis::TriggerRight;
        controller->Axis(axis, down ? 255 : 0, false);
        controller->Button(ActionButton(press.action), down);
    } else if (IsStyle(press.action)) {
        const auto state = controller->ReadState();
        ChangeStyle(controller, static_cast<Style>(press.action), down,
                    static_cast<s16>(state.axes[1] - 128),
                    static_cast<s16>(state.axes[3] - 128));
    } else if (press.action == CompanionAction::Collection ||
               press.action == CompanionAction::PictureRoll) {
        PhotoCorner(controller, press.action == CompanionAction::PictureRoll, down);
    } else {
        controller->Button(ActionButton(press.action), down);
    }
}

u32 SDLCALL ReleaseCompanionPress(void* userdata, SDL_TimerID, u32) {
    std::unique_ptr<CompanionPress> press(static_cast<CompanionPress*>(userdata));
    ApplyCompanionPress(*press, false);
    companion_busy.store(false);
    return 0;
}

struct QueuedCompanionPress {
    CompanionAction action;
    u64 epoch;
    bool needs_controls;
    bool camera_was_out;
    u64 camera_session;
};

void SDLCALL StartCompanionPress(void* userdata) {
    const std::unique_ptr<QueuedCompanionPress> request(static_cast<QueuedCompanionPress*>(userdata));
    const auto action = request->action;
    auto finish = [] { companion_busy.store(false); };
    if (Gr2Port::PlayerControl::CompanionInputEpoch(request->needs_controls) != request->epoch) {
        finish();
        return;
    }
    const bool camera = Gr2Port::PhotoUi::CameraOut();
    const bool map_action = action >= CompanionAction::MapLeft;
    if ((action == CompanionAction::Camera && camera != request->camera_was_out) ||
        (map_action && !Gr2Port::PlayerControl::NativeMapOpen()) ||
        (!map_action && action >= CompanionAction::Collection && !camera) ||
        (IsStyle(action) && camera)) {
        finish();
        return;
    }
    auto* controller = (*Common::Singleton<Input::GameControllers>::Instance())[0];
    const auto state = controller->ReadState();
    if (state.buttonsState != Button::None || state.touchpad[0].state || state.touchpad[1].state ||
        state.axes[4] > 16 || state.axes[5] > 16) {
        finish();
        return;
    }
    if (IsStyle(action) &&
        (std::abs(state.axes[1] - 128) > 30 || std::abs(state.axes[3] - 128) > 30)) {
        finish();
        return;
    }
    if (map_action && (std::abs(state.axes[0] - 128) > 16 ||
                       std::abs(state.axes[1] - 128) > 16 ||
                       std::abs(state.axes[2] - 128) > 16 ||
                       std::abs(state.axes[3] - 128) > 16)) {
        finish();
        return;
    }
    auto press = std::make_unique<CompanionPress>(CompanionPress{controller, action});
    const auto apply = [&] {
        return Gr2Port::PlayerControl::ApplyCompanionInput(
            request->epoch, request->needs_controls,
            [](void* data) { ApplyCompanionPress(*static_cast<CompanionPress*>(data), true); },
            press.get());
    };
    const bool applied = [&] {
        if (!IsCameraPress(action)) return apply();
        const std::lock_guard lock(viewfinder_mutex);
        return camera_commands.Accepts(request->camera_session) && apply();
    }();
    if (!applied) {
        finish();
        return;
    }
    const u32 delay = IsStyle(action) && Input::GameFunctions::ControlType() == 1 ? 550 : 140;
    if (SDL_AddTimer(delay, ReleaseCompanionPress, press.get())) {
        press.release();
    } else {
        ApplyCompanionPress(*press, false);
        finish();
    }
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_org_gr2port_android_GameActivity_nativeCompanionEnabled(JNIEnv*, jclass) {
    return Gr2Port::Settings::Get().display.second_screen_companion;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_gr2port_android_GameActivity_nativeToggleCompanion(JNIEnv*, jclass) {
    return Gr2Port::Settings::Update([](Gr2Port::Settings::Values& values) {
        values.display.second_screen_companion = !values.display.second_screen_companion;
    });
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_GameActivity_nativeSetCompanionHostForeground(JNIEnv*, jclass,
                                                                      jboolean active) {
    Gr2Port::PlayerControl::SetCompanionHostForeground(active);
}

extern "C" JNIEXPORT jint JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeState(JNIEnv*, jclass) {
    const int style = Input::GameFunctions::ObservedStyle();
    if (!Gr2Port::PlayerControl::CompanionInputEpoch(false)) return -1;
    const bool companion_map = Gr2Port::PlayerControl::CompanionMapOpen();
    const bool native_map = companion_map || Gr2Port::PlayerControl::NativeMapOpen();
    if (style < 0 && !native_map) return -1;
    // A retained style is still displayable but is not permission to send player input.
    return std::max(0, style) | (Gr2Port::PhotoUi::CameraOut() ? 4 : 0) |
           (Gr2Port::PhotoUi::Hidden() ? 8 : 0) | (companion_busy.load() ? 16 : 0) |
           (native_map ? 32 : 0) | (companion_map ? 64 : 0) |
           (Gr2Port::PlayerControl::CompanionInputEpoch(true) ? 128 : 0) |
           (companion_map ? Gr2Port::PlayerControl::CompanionMapDisplay() << 8 : 0);
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMetrics(JNIEnv* env, jclass) {
    const auto metrics = Gr2Port::PlayerControl::ReadMetrics();
    const auto payload = nlohmann::json{
        {"area", metrics.area},
        {"values", {metrics.health, metrics.health_max, metrics.gravity, metrics.special,
                    metrics.special_max, metrics.gems}},
    }.dump();
    return env->NewStringUTF(payload.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeJournalGeneration(JNIEnv*, jclass) {
    return static_cast<jlong>(Gr2Port::PlayerControl::JournalGeneration());
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeJournal(JNIEnv* env, jclass) {
    const auto journal = Gr2Port::PlayerControl::ReadJournal();
    const auto payload = (journal.live ? "1:" : "0:") + std::to_string(journal.generation) +
                         ":" + journal.data;
    return env->NewStringUTF(payload.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeSetActive(JNIEnv*, jclass, jboolean active) {
    Gr2Port::PlayerControl::SetCompanionActive(active);
}

namespace {

u32 ReadWord(std::span<const u8> bytes, size_t offset) {
    u32 value = 0;
    if (offset <= bytes.size() && bytes.size() - offset >= sizeof(value)) {
        std::memcpy(&value, bytes.data() + offset, sizeof(value));
    }
    return value;
}

jbyteArray ByteArray(JNIEnv* env, std::span<const u8> bytes) {
    if (bytes.empty()) return nullptr;
    auto data = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (data) env->SetByteArrayRegion(data, 0, static_cast<jsize>(bytes.size()),
                                    reinterpret_cast<const jbyte*>(bytes.data()));
    return data;
}

bool EncodeTexture(std::span<const u8> gnf, std::vector<u8>& png) {
    const auto texture = PromptPacks::Gnf::Parse(gnf);
    if (!texture || texture->width > 2048 || texture->height > 2048) return false;
    const auto pixels = PromptPacks::Gnf::Decode(gnf, *texture);
    return stbi_write_png_to_func([](void* context, void* data, int size) {
        auto& output = *static_cast<std::vector<u8>*>(context);
        const auto* start = static_cast<const u8*>(data);
        output.insert(output.end(), start, start + size);
    }, &png, texture->width, texture->height, 4, pixels.data(), texture->width * 4) != 0;
}

// These scene containers hold texture data in file order, separate from their animation records.
std::span<const u8> FindMenuTexture(std::span<const u8> data, int index) {
    for (size_t offset = 0; offset + 256 <= data.size(); offset += 4) {
        if (std::memcmp(data.data() + offset, "GNF ", 4) != 0) continue;
        const size_t length = ReadWord(data, offset + 12);
        if (length < 256 || length > data.size() - offset) continue;
        const auto gnf = data.subspan(offset, length);
        if (index-- == 0) return gnf;
        offset += length - 4;
    }
    return {};
}

struct MapTile {
    std::array<float, 4> bounds;
    std::span<const u8> gnf;
};

std::optional<MapTile> FindMapTile(std::span<const u8> layout, std::span<const u8> data,
                                   std::string_view area) {
    if (layout.size() < 16 || std::memcmp(layout.data(), "gcdL", 4) != 0) return {};
    const size_t texture_base = ReadWord(layout, 8);
    const size_t count = ReadWord(layout, 12);
    if (texture_base > data.size() || count > (layout.size() - 16) / 16) return {};
    u32 name = 2166136261u;
    for (unsigned char character : area) name = (name ^ character) * 16777619u;

    auto find = [&](u32 type, size_t size, auto match) -> std::span<const u8> {
        for (size_t i = 0; i < count; ++i) {
            const auto entry = layout.subspan(16 + i * 16, 16);
            if (ReadWord(entry, 0) != type || ReadWord(entry, 8) < size) continue;
            const size_t offset = ReadWord(entry, 4);
            if (offset > layout.size() || size > layout.size() - offset) continue;
            const auto record = layout.subspan(offset, size);
            if (match(record)) return record;
        }
        return {};
    };
    // The GCD node names are the scene area names. Only the surface mesh carries the map artwork.
    const auto node = find(0, 0x4c, [&](auto record) {
        return ReadWord(record, 0x14) == name && ReadWord(record, 0x40) == 1 &&
               ReadWord(record, 0x44) == 2;
    });
    if (node.empty()) return {};
    const auto mesh = find(2, 0x54, [&](auto record) {
        return ReadWord(record, 8) == ReadWord(node, 0x48) &&
               ReadWord(record, 0x10) == ReadWord(node, 8);
    });
    if (mesh.empty() || !ReadWord(mesh, 0x18)) return {};
    const auto texture = find(4, 0x38, [&](auto record) {
        return ReadWord(record, 8) == ReadWord(mesh, 0x18) - 1 && ReadWord(record, 0x34) == 1;
    });
    if (texture.empty()) return {};
    const size_t offset = ReadWord(texture, 0x24), size = ReadWord(texture, 0x28);
    if (offset > data.size() - texture_base || size > data.size() - texture_base - offset) {
        return {};
    }
    MapTile tile{{}, data.subspan(texture_base + offset, size)};
    std::memcpy(tile.bounds.data(), mesh.data() + 0x3c, sizeof(tile.bounds));
    const auto [left, right, bottom, top] = tile.bounds;
    if (!std::all_of(tile.bounds.begin(), tile.bounds.end(), [](float v) { return std::isfinite(v); }) ||
        right <= left || top <= bottom) return {};
    return tile;
}

} // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMenuArt(JNIEnv* env, jclass, jint missing_slots) {
    try {
        // Order shared with CompanionPresentation.MenuArt. Upgrade sprites are in menu order.
        constexpr std::array upgrade_sprites{6, 3, 0, 4, 5, 7};
        constexpr int stone_count = 15;
        const auto byte_array = env->FindClass("[B");
        if (!byte_array) return nullptr;
        // Java only decodes the Gear slots starting at 2. The map is a native render.
        constexpr int gear_end = 2 + stone_count + upgrade_sprites.size();
        static_assert(gear_end < 31); // Positive slot mask shared with Java.
        const auto wanted = [missing_slots](int slot) { return (missing_slots & (1 << slot)) != 0; };
        const auto result = env->NewObjectArray(gear_end, byte_array, nullptr);
        if (!result) return nullptr;
        auto write = [&](int slot, std::span<const u8> texture) {
            std::vector<u8> png;
            if (!EncodeTexture(texture, png)) return;
            const auto bytes = ByteArray(env, png);
            if (!bytes) return;
            env->SetObjectArrayElement(result, slot, bytes);
            env->DeleteLocalRef(bytes);
        };
        for (int i = 0; i < stone_count; ++i) {
            if (!wanted(2 + i)) continue;
            char path[40];
            std::snprintf(path, sizeof(path), "gcd/talisman_color_%d_%d.gnf", i / 5 + 1, i % 5 + 1);
            if (const auto stone = PromptPacks::ReadGameResource(path)) {
                write(2 + i, *stone);
            }
        }
        constexpr int upgrade_mask = (1 << gear_end) - (1 << (2 + stone_count));
        if ((missing_slots & upgrade_mask) != 0) {
            if (const auto upgrades = PromptPacks::ReadGameResource("gcd/power_up_category.gcdv")) {
                for (size_t i = 0; i < upgrade_sprites.size(); ++i) {
                    const int slot = 2 + stone_count + static_cast<int>(i);
                    if (wanted(slot)) write(slot, FindMenuTexture(*upgrades, upgrade_sprites[i]));
                }
            }
        }
        return result;
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMenuFonts(JNIEnv* env, jclass) {
    try {
        constexpr std::array paths{"font/DINRoundOffcPro.ttf", "font/DINRoundOffcPro-Bold.ttf",
                                   "font/GillSansStd-UltraBold.otf"};
        const auto byte_array = env->FindClass("[B");
        if (!byte_array) return nullptr;
        const auto result = env->NewObjectArray(static_cast<jsize>(paths.size()), byte_array, nullptr);
        if (!result) return nullptr;
        for (size_t i = 0; i < paths.size(); ++i) {
            if (const auto font = PromptPacks::ReadGameResource(paths[i])) {
                const auto bytes = ByteArray(env, *font);
                if (!bytes) return nullptr;
                env->SetObjectArrayElement(result, static_cast<jsize>(i), bytes);
                env->DeleteLocalRef(bytes);
                if (env->ExceptionCheck()) return nullptr;
            }
        }
        return result;
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeTalismanText(JNIEnv* env, jclass) {
    try {
        const Gr2Port::CompanionText::GameTable localized("talisman", Gr2Port::Language::Current(),
                                                            PromptPacks::ReadGameResource);
        auto skills = nlohmann::json::object();
        auto names = nlohmann::json::object();
        for (int skill = 1; skill <= 255; ++skill) {
            char key[64];
            std::snprintf(key, sizeof(key), "ui_talisman_spec_name_%03d", skill);
            if (auto name = localized.Text(key); !name.empty()) {
                names[std::to_string(skill)] = std::move(name);
            }
            std::snprintf(key, sizeof(key), "ui_talisman_list_skill_%03d", skill);
            auto name = localized.Text(key);
            if (name.empty()) continue;
            std::snprintf(key, sizeof(key), "ui_talisman_spec_skill_cnt_%03d", skill);
            skills[std::to_string(skill)] = {{"name", std::move(name)}, {"detail", localized.Text(key)}};
        }
        if (skills.empty() && names.empty()) return nullptr;
        const auto result = nlohmann::json{{"skills", std::move(skills)}, {"names", std::move(names)}};
        const auto json = result.dump(-1, ' ', false, nlohmann::json::error_handler_t::replace);
        return ByteArray(env, {reinterpret_cast<const u8*>(json.data()), json.size()});
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMissionText(JNIEnv* env, jclass) {
    try {
        const Gr2Port::CompanionText::GameTable localized("UI", Gr2Port::Language::Current(),
                                                            PromptPacks::ReadGameResource);
        auto result = nlohmann::json::object();
        for (const char* prefix : {"ep", "eps", "sm", "cm", "dm"}) {
            for (int number = 0; number <= 99; ++number) {
                char id[8], key[64];
                std::snprintf(id, sizeof(id), "%s%02d", prefix, number);
                std::snprintf(key, sizeof(key), "ui_map_msinfo_main_%s", id);
                auto name = localized.Text(key);
                if (!name.empty()) result[id] = std::move(name);
            }
        }
        constexpr std::pair<const char*, const char*> map_labels[]{
            {"bu", "ui_map_header_bu_01"}, {"go", "ui_map_header_area_21"},
            {"up", "ui_map_header_area_22"}, {"po", "ui_map_header_area_23"},
            {"lo", "ui_map_header_area_24"}, {"mi", "ui_map_header_gp_06"},
            {"cc", "ui_map_header_area_31"}, {"ed", "ui_map_header_area_32"},
            {"dt", "ui_map_header_area_33"}, {"id", "ui_map_header_area_34"}};
        for (const auto& [code, key] : map_labels) {
            if (auto label = localized.Text(key); !label.empty()) {
                result[std::string("area.") + code] = std::move(label);
            }
        }
        if (result.empty()) return nullptr;
        const auto json = result.dump(-1, ' ', false, nlohmann::json::error_handler_t::replace);
        return ByteArray(env, {reinterpret_cast<const u8*>(json.data()), json.size()});
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapTile(JNIEnv* env, jclass, jstring area) {
    if (!area) return nullptr;
    const char* chars = env->GetStringUTFChars(area, nullptr);
    if (!chars) return nullptr;
    const std::string name(chars);
    env->ReleaseStringUTFChars(area, chars);
    const auto code = name.substr(0, name.find('_'));
    if (code.size() < 2 || code.size() > 3 || name.size() > 128 ||
        name.find_first_not_of("abcdefghijklmnopqrstuvwxyz0123456789_") != std::string::npos) {
        return nullptr;
    }
    try {
        const std::string path = "gcd/map_" + code;
        const auto layout = PromptPacks::ReadGameResource(path + ".gcdm");
        const auto data = PromptPacks::ReadGameResource(path + ".gcdv");
        if (!layout || !data) return nullptr;
        const auto tile = FindMapTile(*layout, *data, name);
        if (!tile) return nullptr;
        std::vector<u8> png(sizeof(tile->bounds));
        std::memcpy(png.data(), tile->bounds.data(), png.size());
        if (!EncodeTexture(tile->gnf, png)) return nullptr;
        return ByteArray(env, png);
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeAction(JNIEnv*, jclass, jint action) {
    if (action < 0 || action > static_cast<int>(CompanionAction::MapCenter)) return JNI_FALSE;
    if (action == static_cast<int>(CompanionAction::HideUi) ||
        action == static_cast<int>(CompanionAction::Capture)) return JNI_FALSE;
    const int first_map_action = static_cast<int>(CompanionAction::MapLeft);
    if (!Gr2Port::PlayerControl::CompanionInputEpoch(false)) return JNI_FALSE;
    if (action >= first_map_action && Gr2Port::PlayerControl::CompanionMapOpen()) {
        return Gr2Port::PlayerControl::SendCompanionMapAction(
            static_cast<MapAction>(action - first_map_action + 1));
    }
    const auto command = static_cast<CompanionAction>(action);
    const bool camera = Gr2Port::PhotoUi::CameraOut();
    const bool map_action = action >= first_map_action;
    const bool camera_command = command == CompanionAction::Collection ||
                                command == CompanionAction::PictureRoll;
    // Putting away an open camera and driving the ordinary pause map do not require a control
    // heartbeat. Starting the camera or changing style does, even if a style was observed earlier.
    const bool needs_controls = !map_action && !camera_command &&
                                !(command == CompanionAction::Camera && camera);
    const u64 epoch = Gr2Port::PlayerControl::CompanionInputEpoch(needs_controls);
    const u64 camera_session = [&]() -> u64 {
        if (!IsCameraPress(command)) return 0;
        const std::lock_guard lock(viewfinder_mutex);
        return camera_commands.Current();
    }();
    if (!epoch || (IsCameraPress(command) && !camera_session) ||
        action >= static_cast<int>(CompanionAction::MapCenter) ||
        (map_action && !Gr2Port::PlayerControl::NativeMapOpen()) || (camera_command && !camera) ||
        (IsStyle(command) && camera) || companion_busy.exchange(true)) {
        return JNI_FALSE;
    }
    auto request = std::make_unique<QueuedCompanionPress>(
        QueuedCompanionPress{command, epoch, needs_controls, camera, camera_session});
    if (!SDL_RunOnMainThread(StartCompanionPress, request.get(), false)) {
        companion_busy.store(false);
        return JNI_FALSE;
    }
    request.release();
    return JNI_TRUE;
}

namespace {

u64 CurrentPictureEpoch() {
    using namespace Gr2Port;
    const u64 epoch = PlayerControl::CompanionInputEpoch(false);
    if (!epoch) return 0;
    const u64 produced = CompanionPicture::ProducedAtMs(epoch);
    const u64 now = ViewfinderClockMs();
    return produced && now >= produced && now - produced < 1500 &&
            epoch == PlayerControl::CompanionInputEpoch(false) ? epoch : 0;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeGamePictureEpoch(JNIEnv*, jclass) {
    return static_cast<jlong>(CurrentPictureEpoch());
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRequestScreenshot(JNIEnv*, jclass) {
    const std::lock_guard lock(viewfinder_mutex);
    return camera_commands.Active()
        ? static_cast<jlong>(Gr2Port::Screenshot::RequestCompanionSave(CurrentPictureEpoch())) : 0;
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeLatestScreenshot(JNIEnv*, jclass) {
    return static_cast<jlong>(Gr2Port::Screenshot::LatestCompanionSave());
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeScreenshotResult(JNIEnv* env, jclass,
                                                                     jlong request) {
    const auto result = Gr2Port::Screenshot::CompanionSaveResult(static_cast<u64>(request));
    return result ? env->NewStringUTF(result->c_str()) : nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeSetViewfinderCommandsActive(
    JNIEnv*, jclass, jboolean active) {
    const std::lock_guard lock(viewfinder_mutex);
    camera_commands.SetActive(active);
    if (!active) viewfinder_request = {};
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRequestViewfinder(
    JNIEnv*, jclass, jboolean hide) {
    const u64 started = ViewfinderClockMs();
    if (!started) return 0;
    u64 id;
    {
        const std::lock_guard lock(viewfinder_mutex);
        const u64 tab = camera_commands.Current();
        if (!tab || viewfinder_request.id != 0) return 0;
        const u64 foreground = Gr2Port::PlayerControl::CompanionInputEpoch(false);
        if (!foreground) return 0;
        id = ++next_viewfinder_request;
        viewfinder_request = {id, started, tab, foreground, bool(hide), ViewfinderPending};
    }
    // Do not hold the mutex across SDL: it can invoke directly on the SDL thread.
    auto* data = new u64(id);
    if (SDL_RunOnMainThread(ApplyViewfinderRequest, data, false)) return static_cast<jlong>(id);
    delete data;
    const std::lock_guard lock(viewfinder_mutex);
    if (viewfinder_request.id == id) viewfinder_request = {};
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeTakeViewfinderResult(
    JNIEnv*, jclass, jlong request) {
    const std::lock_guard lock(viewfinder_mutex);
    if (request <= 0 || viewfinder_request.id != static_cast<u64>(request)) return ViewfinderUnavailable;
    if (!camera_commands.AcceptsResult(viewfinder_request.tab_session, viewfinder_request.foreground,
                                       Gr2Port::PlayerControl::CompanionInputEpoch(false))) {
        // The mutation may already have completed, but its acknowledgement belongs to the
        // retired session. Do not show it as a change made in the replacement session.
        viewfinder_request = {};
        return ViewfinderUnavailable;
    }
    auto result = viewfinder_request.result;
    if (result == ViewfinderPending && ViewfinderExpired())
        result = ViewfinderTimedOut;
    if (result != ViewfinderPending) viewfinder_request = {};
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapDrag(JNIEnv*, jclass, jfloat x, jfloat y,
                                                            jboolean active) {
    return Gr2Port::PlayerControl::DragCompanionMap(x, y, active);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapHoldDrag(
    JNIEnv*, jclass, jfloat x, jfloat y, jlong page, jlong view, jlong projection) {
    if (page <= 0 || view <= 0 || projection <= 0) return false;
    return Gr2Port::PlayerControl::DragCompanionMap(x, y, true, page, view, projection);
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapTap(JNIEnv*, jclass, jlong projection,
                                                           jfloat x, jfloat y, jfloat radius) {
    return static_cast<jlong>(Gr2Port::PlayerControl::TapCompanionMap(
        static_cast<u64>(projection), x, y, radius));
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeCancelMapDrag(JNIEnv*, jclass) {
    Gr2Port::PlayerControl::CancelCompanionMapDrag();
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRequestMapTransition(
    JNIEnv*, jclass, jint action, jlong page, jlong view, jlong projection, jfloat x, jfloat y) {
    auto map_action = MapAction::None;
    switch (action) {
    case -1:
        if (!std::isfinite(x) || !std::isfinite(y)) return 0;
        break;
    case static_cast<int>(CompanionAction::MapWorld): map_action = MapAction::World; break;
    case static_cast<int>(CompanionAction::MapMenu): map_action = MapAction::Menu; break;
    case static_cast<int>(CompanionAction::MapBack): map_action = MapAction::Back; break;
    case static_cast<int>(CompanionAction::MapSelect): map_action = MapAction::Select; break;
    default: return 0;
    }
    if (page <= 0 || view <= 0 || projection <= 0 ||
        !Gr2Port::PlayerControl::CompanionInputEpoch(false)) return 0;
    return Gr2Port::PlayerControl::RequestMapTransition(map_action, page, view, projection, x, y);
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapTransitionResult(JNIEnv* env, jclass,
                                                                         jlong request) {
    const auto reply = Gr2Port::PlayerControl::MapTransitionResult(request);
    if (!reply.status) return nullptr;
    const jlong fields[]{reply.status, static_cast<jlong>(reply.page), static_cast<jlong>(reply.view),
                         static_cast<jlong>(reply.projection)};
    const auto result = env->NewLongArray(4);
    if (result) env->SetLongArrayRegion(result, 0, 4, fields);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeCancelMapTransition(JNIEnv*, jclass,
                                                                         jlong request) {
    Gr2Port::PlayerControl::CancelMapTransition(request);
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRequestMapObjective(JNIEnv*, jclass, jlong page,
                                                                       jlong view) {
    return Gr2Port::PlayerControl::RequestMapObjective(page, view);
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapObjectiveResult(JNIEnv*, jclass, jlong id) {
    return Gr2Port::PlayerControl::MapObjectiveResult(id);
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeCancelMapObjective(JNIEnv*, jclass, jlong id) {
    Gr2Port::PlayerControl::CancelMapObjective(id);
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeClearMapWaypoint(
    JNIEnv*, jclass, jlong page, jlong view, jlong projection) {
    if (page <= 0 || view <= 0 || projection <= 0) return 0;
    return static_cast<jlong>(Gr2Port::PlayerControl::ClearCompanionMapWaypoint(page, view, projection));
}

extern "C" JNIEXPORT jint JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapWaypointResult(JNIEnv*, jclass,
                                                                      jlong request) {
    return Gr2Port::PlayerControl::MapWaypointResult(static_cast<u64>(request));
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRequestMissionWaypoint(JNIEnv* env, jclass,
                                                                          jstring mission, jboolean clear) {
    if (!mission) return 0;
    const char* code = env->GetStringUTFChars(mission, nullptr);
    if (!code) return 0;
    std::string id(code);
    env->ReleaseStringUTFChars(mission, code);
    return static_cast<jlong>(Gr2Port::PlayerControl::RequestMissionWaypoint(std::move(id), clear));
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMissionWaypointResult(JNIEnv* env, jclass, jlong request) {
    const auto reply = Gr2Port::PlayerControl::MissionWaypointResult(static_cast<u64>(request));
    if (reply.status == 0) return nullptr;
    if (reply.status < 0) return env->NewStringUTF("");
    const auto json = nlohmann::json{
        {"revision", reply.revision}, {"selectedMission", reply.selected},
    }.dump();
    return env->NewStringUTF(json.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeCancelMissionWaypoint(JNIEnv*, jclass, jlong request) {
    Gr2Port::PlayerControl::CancelMissionWaypoint(static_cast<u64>(request));
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRequestPreview(JNIEnv*, jclass) {
    using namespace Gr2Port::Screenshot;
    return CurrentPictureEpoch() ? RequestPreview(PreviewOwner::Camera) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeCancelCameraPreviews(JNIEnv*, jclass) {
    using namespace Gr2Port::Screenshot;
    CancelPreview(PreviewOwner::Camera);
}

namespace {
void CancelMapPreviews() {
    using namespace Gr2Port::Screenshot;
    CancelPreview(PreviewOwner::CompanionMap);
    CancelPreview(PreviewOwner::PauseMap);
}
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeCancelMapPreviews(JNIEnv*, jclass) {
    CancelMapPreviews();
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeSetMapRequested(JNIEnv*, jclass, jboolean requested) {
    Gr2Port::PlayerControl::SetCompanionMapRequested(requested);
    if (!requested) CancelMapPreviews();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeSetMapHoldAfterPan(JNIEnv*, jclass, jboolean hold) {
    return Gr2Port::PlayerControl::SetCompanionMapHoldAfterPan(hold);
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRequestMapFrame(
    JNIEnv*, jclass, jint width, jint height, jboolean crop_header) {
    using namespace Gr2Port::Screenshot;
    const auto enqueue = [](PreviewOwner owner, MapPreviewSizeHint hint = {}) {
#if defined(GR2_COMPANION_GUEST_TRACE) && GR2_COMPANION_GUEST_TRACE
        // Start before enqueue. The renderer may observe its fence before the
        // newly assigned ID can be emitted as an exact child on this thread.
        const Detail::ScopedMapTicketTrace trace(Detail::MapQueueSection(owner));
        const auto id = RequestPreview(owner, hint);
        if (trace.Active()) Detail::TraceMapTicket("GR2MapTicket=", id);
        return id;
#else
        return RequestPreview(owner, hint);
#endif
    };
    if (Gr2Port::PlayerControl::CompanionMapOpen())
        return enqueue(PreviewOwner::CompanionMap, {width, height, crop_header == JNI_TRUE});
    return Gr2Port::PlayerControl::NativeMapOpen() ? enqueue(PreviewOwner::PauseMap) : 0;
}

namespace {

jobject PreviewBitmap(JNIEnv* env, jclass presentation, Gr2Port::Screenshot::Preview& frame) {
    const size_t count = frame.rgba.size();
    if (!frame.width || !frame.height || count % 4 != 0 ||
        count / 4 != u64{frame.width} * frame.height || count > 64 * 1024 * 1024) {
        return nullptr;
    }
    for (size_t i = 3; i < count; i += 4) frame.rgba[i] = 255;
    const auto make_bitmap = env->GetStaticMethodID(presentation, "makePreviewBitmap",
        "(IILjava/nio/ByteBuffer;)Landroid/graphics/Bitmap;");
    if (!make_bitmap) return nullptr;
    // Java copies the pixels before this frame releases the backing storage.
    const auto pixels = env->NewDirectByteBuffer(frame.rgba.data(), static_cast<jlong>(count));
    return pixels ? env->CallStaticObjectMethod(presentation, make_bitmap,
                                                static_cast<jint>(frame.width),
                                                static_cast<jint>(frame.height), pixels)
                  : nullptr;
}

bool IsCurrentMapPreview(const Gr2Port::Screenshot::Preview& frame) {
    using namespace Gr2Port;
    const u64 now_ms = ViewfinderClockMs();
    constexpr u64 MaxAgeMs = 500; // Keep in step with CompanionUiState.MAP_INPUT_MS.
    if (!frame.companion_map_stamp) {
        // A stamped game-picture write is not yet proof of the exact pause-map draw.
        const auto source = frame.picture_source;
        return source.epoch && source.produced_at_ms && now_ms >= source.produced_at_ms &&
               now_ms - source.produced_at_ms < MaxAgeMs &&
               !PlayerControl::CompanionMapOpen() && PlayerControl::NativeMapOpen() &&
               source.epoch == PlayerControl::CompanionInputEpoch(false);
    }
    const auto& captured = *frame.companion_map_stamp;
    const auto current = PlayerControl::CurrentCompanionMapFrameStamp();
    return captured.page_generation != 0 && captured.view_generation != 0 &&
           captured.page_generation == current.page_generation &&
           captured.view_generation == current.view_generation && captured.produced_at_ms != 0 &&
           now_ms >= captured.produced_at_ms && now_ms - captured.produced_at_ms < MaxAgeMs;
}

} // namespace

extern "C" JNIEXPORT jobject JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapFrame(JNIEnv* env, jclass presentation,
                                                               jlong request, jlongArray stamp) {
    using namespace Gr2Port::Screenshot;
    auto frame = TakePreview(PreviewOwner::CompanionMap, static_cast<u64>(request));
    if (!frame) frame = TakePreview(PreviewOwner::PauseMap, static_cast<u64>(request));
    if (!frame || !IsCurrentMapPreview(*frame) || !stamp || env->GetArrayLength(stamp) != 5)
        return nullptr;
    if (frame->companion_map_stamp) {
        const auto& captured = *frame->companion_map_stamp;
        const jlong values[]{static_cast<jlong>(captured.produced_at_ms),
                             static_cast<jlong>(captured.page_generation),
                             static_cast<jlong>(captured.view_generation),
                             static_cast<jlong>(captured.projection_revision),
                             static_cast<jlong>(captured.view_state) << 8}; // Same bits as nativeState.
        env->SetLongArrayRegion(stamp, 0, 5, values);
    } else {
        const jlong produced = static_cast<jlong>(frame->picture_source.produced_at_ms);
        env->SetLongArrayRegion(stamp, 0, 1, &produced);
    }
    return env->ExceptionCheck() ? nullptr : PreviewBitmap(env, presentation, *frame);
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeProjectedMarkers(
    JNIEnv* env, jclass, jlong page, jlong view, jlong projection, jboolean retain_ticket) {
    if (page <= 0 || view <= 0 || projection <= 0) return nullptr;
    const auto snapshot =
        Gr2Port::PlayerControl::ReadProjectedMapMarkers(page, view, projection, retain_ticket);
    if (!snapshot) return nullptr;
    try {
        auto entries = nlohmann::json::array();
        for (size_t i = 0; i < snapshot->count; ++i) {
            const auto& marker = snapshot->markers[i];
            entries.push_back({marker.marker.first, marker.marker.second,
                               marker.point[0], marker.point[1]});
        }
        const auto json = nlohmann::json{{"producedAt", snapshot->produced_at_ms},
                                        {"ticket", snapshot->inspector_ticket},
                                        {"ambiguous", snapshot->ambiguous},
                                        {"truncated", snapshot->truncated},
                                        {"entries", std::move(entries)}}.dump();
        return env->NewStringUTF(json.c_str());
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeSetInspectorWaypoint(
    JNIEnv*, jclass, jlong ticket, jlong page, jlong view, jlong projection, jlong first, jlong second) {
    if (ticket <= 0 || page <= 0 || view <= 0 || projection <= 0 ||
        first < 0 || first > UINT32_MAX || second < 0 || second > UINT32_MAX) return 0;
    return static_cast<jlong>(Gr2Port::PlayerControl::SetCompanionInspectorMarker(
        ticket, page, view, projection, {static_cast<u32>(first), static_cast<u32>(second)}));
}

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeRetireInspector(
    JNIEnv*, jclass, jlong ticket) {
    if (ticket > 0) Gr2Port::PlayerControl::CloseCompanionMarkerInspector(ticket);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeMapFrameIsCurrent(JNIEnv*, jclass,
                                                                       jlong page, jlong view) {
    const auto current = Gr2Port::PlayerControl::CurrentCompanionMapFrameStamp();
    return current.page_generation != 0 && current.page_generation == static_cast<u64>(page) &&
           current.view_generation == static_cast<u64>(view);
}

extern "C" JNIEXPORT jobject JNICALL
Java_org_gr2port_android_CompanionPresentation_nativePreview(JNIEnv* env, jclass presentation,
                                                              jlong request, jlongArray stamp) {
    using namespace Gr2Port;
    using namespace Screenshot;
    if (!stamp || env->GetArrayLength(stamp) < 2) return nullptr;
    auto frame = TakePreview(PreviewOwner::Camera, static_cast<u64>(request));
    if (!frame) return nullptr;
    const auto source = frame->picture_source;
    const auto now = ViewfinderClockMs();
    if (!source.epoch || !source.produced_at_ms || now < source.produced_at_ms ||
        now - source.produced_at_ms >= 3000 ||
        source.epoch != PlayerControl::CompanionInputEpoch(false)) return nullptr;
    const jlong values[]{static_cast<jlong>(source.epoch),
                         static_cast<jlong>(source.produced_at_ms)};
    env->SetLongArrayRegion(stamp, 0, 2, values);
    return env->ExceptionCheck() ? nullptr : PreviewBitmap(env, presentation, *frame);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_gr2port_android_CompanionPresentation_nativeTrophies(JNIEnv* env, jclass) {
    if (!Input::GameFunctions::HasObservedStyle()) return nullptr;
    try {
        auto result = nlohmann::json::array();
        for (const auto& list : Gr2Port::Trophies::Read(Gr2Port::Language::Current())) {
            for (const auto& trophy : list.trophies) {
                result.push_back({
                    {"name", trophy.hidden && !trophy.earned ? "Hidden trophy" : trophy.name},
                    {"detail", trophy.hidden && !trophy.earned ? "" : trophy.detail},
                    {"grade", std::string(1, trophy.grade)},
                    {"earned", trophy.earned}
                });
            }
        }
        const auto json = result.dump(-1, ' ', false, nlohmann::json::error_handler_t::replace);
        auto data = env->NewByteArray(static_cast<jsize>(json.size()));
        if (data) env->SetByteArrayRegion(data, 0, static_cast<jsize>(json.size()),
                                        reinterpret_cast<const jbyte*>(json.data()));
        return data;
    } catch (...) {
        return nullptr;
    }
}
