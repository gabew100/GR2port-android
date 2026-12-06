// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <cassert>
#include <initializer_list>
#include <optional>
#include <string>
#include <unordered_map>
#include <utility>
#include <vector>

#include "../app/companion_game_text.h"

using namespace Gr2Port::CompanionText;

static void Put(Bytes& bytes, std::size_t offset, std::uint32_t value) {
    for (int i = 0; i < 4; ++i) {
        bytes.at(offset + i) = static_cast<std::uint8_t>(value >> (i * 8));
    }
}

static Bytes Table(std::initializer_list<std::pair<std::string_view, std::string_view>> entries) {
    const auto count = entries.size();
    Bytes bytes(40 + count * 8, 0);
    bytes[0] = 't';
    bytes[1] = 'x';
    bytes[2] = 'b';
    bytes[3] = 'L';
    Put(bytes, 12, static_cast<std::uint32_t>(count));
    std::size_t i = 0;
    for (const auto& [key, text] : entries) {
        Put(bytes, 40 + i * 4, Hash(key));
        Put(bytes, 40 + (count + i++) * 4,
            static_cast<std::uint32_t>(bytes.size() - (40 + count * 8)));
        const auto begin = bytes.size();
        bytes.resize(begin + 28);
        Put(bytes, begin, static_cast<std::uint32_t>(text.size()));
        bytes.insert(bytes.end(), text.begin(), text.end());
    }
    return bytes;
}

int main() {
    std::unordered_map<std::string, Bytes> resources;
    resources["txb/UI_CA.txb"] = Table({{"title", "Qu\xc3\xa9" "bec"}, {"empty", ""}});
    resources["txb/UI_FR.txb"] = Table({{"title", "France"}, {"district", "Quartier"}});
    resources["txb/UI_EN.txb"] =
        Table({{"title", "English"}, {"district", "District"}, {"empty", "Fallback"}});
    resources["txb/talisman_EN.txb"] = Table({{"name", "Gem"}});
    std::vector<std::string> reads;
    const auto load = [&](const std::string& path) -> std::optional<Bytes> {
        reads.push_back(path);
        const auto found = resources.find(path);
        return found != resources.end() ? std::optional<Bytes>{found->second} : std::nullopt;
    };
    const GameTable regional("UI", 22, load);
    assert((reads == std::vector<std::string>{"txb/UI_CA.txb", "txb/UI_FR.txb", "txb/UI_EN.txb"}));
    assert(regional.Text("title") == "Qu\xc3\xa9" "bec");
    assert(regional.Text("district") == "Quartier");
    assert(regional.Text("empty") == "Fallback");
    assert(regional.Text("missing").empty());
    reads.clear();
    resources["txb/UI_CA.txb"].resize(51);
    assert(GameTable("UI", 22, load).Text("title") == "France");
    Put(resources["txb/UI_FR.txb"], 48, 0xffffffffu);
    assert(GameTable("UI", 22, load).Text("title") == "English");
    reads.clear();
    assert(GameTable("UI", 23, load).Text("title") == "English");
    assert((reads == std::vector<std::string>{"txb/UI_EN.txb"}));
    assert(GameTable("talisman", 11, load).Text("name") == "Gem");
    assert(Suffixes(10)[0] == "CT" && Suffixes(11)[0] == "CS");
    assert(Suffixes(17)[0] == "BP" && Suffixes(17)[1] == "PT");
    assert(Suffixes(20)[0] == "MX" && Suffixes(20)[1] == "ES");
    resources.clear();
    assert(GameTable("UI", 2, load).Text("title").empty());
    resources["txb/UI_FR.txb"] = Table({{"title", "Mounted"}});
    assert(GameTable("UI", 2, load).Text("title") == "Mounted");
}
