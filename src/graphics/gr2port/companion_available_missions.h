// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <optional>
#include <string>
#include <unordered_map>
#include <vector>

namespace Gr2Port::PlayerControl::Detail {

enum class MissionTable { States, Finished, Locks };

// The optional describes the LIST, not an individual mission: nullopt means no
// trustworthy enumeration, an engaged empty vector is an observed empty list.
template <class Keys, class Visit, class Number, class Boolean>
std::optional<std::vector<std::string>> CollectAvailableMissions(
    const Keys& keys, Visit visit, Number number, Boolean boolean, std::optional<int> cleared) {
    struct Entry {
        bool ready, opened;
        std::optional<bool> finished, locked;
    };
    std::unordered_map<std::uint32_t, Entry> entries;
    std::vector<std::string> result;
    bool need_flags = false;
    if (!visit(MissionTable::States, [&](auto key, auto value) {
        const auto name = keys.find(key);
        if (name == keys.end()) return true;
        const auto state = number(value);
        if (!state || !std::isfinite(*state)) return false;
        // v1.11 changes 1 to 2 on selecting a waypoint; clearing it need not reset the state.
        const bool ready = *state == 1 || *state == 2;
        need_flags |= ready;
        return entries.emplace(key, Entry{ready, *state == 2, {}, {}}).second;
    })) return std::nullopt;
    if (!need_flags) return result;

    // Only decode values for candidates. Failed walks discard partial output, not
    // just the bad row. Missing entries in a verified sparse table stay disengaged.
    if (!visit(MissionTable::Finished, [&](auto key, auto value) {
        auto it = entries.find(key);
        if (it == entries.end() || !it->second.ready) return true;
        const auto n = number(value);
        if (it->second.finished || !n || !std::isfinite(*n) || *n < 0 ||
            *n > 100000000 || std::floor(*n) != *n) return false;
        it->second.finished = *n != 0;
        return true;
    })) return std::nullopt;
    bool need_locks = false;
    for (auto& [key, entry] : entries) {
        if (entry.finished == true || (entry.opened && !entry.finished.has_value())) entry.ready = false;
        const auto& id = keys.at(key);
        if (entry.ready && cleared && id.starts_with("ep")) {
            const int episode = (id[id.size() - 2] - '0') * 10 + id.back() - '0';
            if (episode < *cleared) entry.ready = false;
        }
        need_locks |= entry.ready;
    }
    if (!need_locks) return result;

    if (!visit(MissionTable::Locks, [&](auto key, auto value) {
        auto it = entries.find(key);
        if (it == entries.end() || !it->second.ready) return true;
        const auto flag = boolean(value);
        if (it->second.locked || !flag.has_value()) return false;
        it->second.locked = *flag;
        return true;
    })) return std::nullopt;
    for (const auto& [key, entry] : entries) {
        if (!entry.ready || entry.locked == true) continue;
        const auto& id = keys.at(key);
        if (id.starts_with("ep") && !cleared) return std::nullopt;
        result.push_back(id);
    }
    std::sort(result.begin(), result.end());
    return result;
}

} // namespace Gr2Port::PlayerControl::Detail
