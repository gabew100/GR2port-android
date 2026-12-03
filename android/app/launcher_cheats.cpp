// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#include <algorithm>
#include <exception>
#include <jni.h>
#include <nlohmann/json.hpp>
#include <pugixml.hpp>
#include <string>
#include <string_view>

#include "core/game_check/game_check.h"
#include "core/game_check/game_patches.h"
#include "graphics/gr2port/settings.h"

namespace {

using nlohmann::json;

std::string CheatSettings(const char* path, const char* changes) {
    const json edits = json::parse(changes, nullptr, false);
    if (!edits.is_object()) {
        return {};
    }

    pugi::xml_document doc;
    const auto xml = Gr2Port::GameCheck::PatchXml();
    if (!doc.load_buffer(xml.data(), xml.size())) {
        return {};
    }

    json rows = json::array();
    for (const auto& patch : doc.child("Patch").children("Metadata")) {
        if (std::string_view{patch.attribute("Category").value()} != "Cheats and unlocks") {
            continue;
        }
        const std::string name = patch.attribute("Name").value();
        const std::string label = name == "Infinite Special Attck" ? "Infinite Special Attack" : name;
        rows.push_back({{"name", name},
                        {"label", label},
                        {"note", patch.attribute("Note").value()},
                        {"enabled", patch.attribute("isEnabled").as_bool()}});
    }

    for (const auto& [name, enabled] : edits.items()) {
        if (!enabled.is_boolean() ||
            std::ranges::none_of(rows, [&](const json& row) { return row["name"] == name; })) {
            return {};
        }
    }

    if (!Gr2Port::Settings::EditFile(path, [&](Gr2Port::Settings::Values& values) {
            auto& game = values.game;
            for (auto& row : rows) {
                const auto& name = row["name"].get_ref<const std::string&>();
                const bool listed_on = row["enabled"].get<bool>();
                const auto edit = edits.find(name);
                if (name == Gr2Port::GamePatches::DlcPatch) {
                    if (edit != edits.end()) {
                        game.dlc_entitlements = edit->get<bool>();
                    }
                    row["enabled"] = game.dlc_entitlements;
                    continue;
                }
                if (edit != edits.end()) {
                    if (edit->get<bool>() == listed_on) {
                        game.extras.erase(name);
                    } else {
                        game.extras.insert_or_assign(name, edit->get<bool>());
                    }
                }
                const auto chosen = game.extras.find(name);
                row["enabled"] = chosen != game.extras.end() ? chosen->second : listed_on;
            }
            return !edits.empty();
        })) {
        return {};
    }
    return rows.dump(-1, ' ', true);
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_org_gr2port_android_LauncherCheats_cheatSettings(JNIEnv* env, jclass, jstring path,
                                                     jstring edits) {
    const char* config = env->GetStringUTFChars(path, nullptr);
    if (!config) {
        return nullptr;
    }
    const char* changes = env->GetStringUTFChars(edits, nullptr);
    std::string result;
    if (changes) {
        try {
            result = CheatSettings(config, changes);
        } catch (const std::exception&) {
        }
        env->ReleaseStringUTFChars(edits, changes);
    }
    env->ReleaseStringUTFChars(path, config);
    return result.empty() ? nullptr : env->NewStringUTF(result.c_str());
}
