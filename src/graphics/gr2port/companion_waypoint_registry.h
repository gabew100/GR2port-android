// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <cstdint>
#include <optional>
#include <string_view>

namespace Gr2Port::PlayerControl::Detail {

// Navigation keys can be reused across areas. A resolvable key isn't proof that it is ours.
template <typename Lookup, typename MissionAt, typename HasObject>
bool IsExactMissionMarker(std::uint32_t key, std::string_view mission, Lookup lookup,
                          MissionAt mission_at, HasObject has_object) {
    const auto node = lookup(key);
    return node && mission_at(node) == mission && has_object(key);
}

class UniqueMissionKey {
public:
    bool Observe(std::uint32_t key) {
        if (selected && *selected != key) {
            ambiguous = true;
            return false;
        }
        selected = key;
        return true;
    }

    std::optional<std::uint32_t> Result(bool visited_completely) const {
        return visited_completely && !ambiguous ? selected : std::nullopt;
    }

private:
    std::optional<std::uint32_t> selected;
    bool ambiguous = false;
};

} // namespace Gr2Port::PlayerControl::Detail
