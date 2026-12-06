// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <array>
#include <cassert>
#include <cstdio>
#include <limits>
#include <utility>

#include "graphics/gr2port/companion_available_missions.h"

using Gr2Port::PlayerControl::Detail::CollectAvailableMissions;
using Gr2Port::PlayerControl::Detail::MissionTable;

namespace {
struct Value {
    int tag;
    float n;
};
struct Table {
    bool readable = true;
    bool complete = true;
    std::vector<std::pair<unsigned, Value>> rows;
};
struct Fixture {
    std::array<Table, 3> tables;
    std::unordered_map<unsigned, std::string> keys{{1, "sm01"}, {2, "ep02"}, {3, "cm03"}};
    auto& table(MissionTable t) { return tables[static_cast<unsigned>(t)]; }
    auto sample(std::optional<int> cleared = 0) {
        auto visit = [&](MissionTable t, const auto& emit) {
            const auto& section = table(t);
            if (!section.readable) return false;
            for (const auto& [k, v] : section.rows) if (!emit(k, v)) return false;
            return section.complete;
        };
        auto number = [](Value v) -> std::optional<float> {
            return v.tag == 1 ? std::optional{v.n} : std::nullopt;
        };
        auto boolean = [](Value v) -> std::optional<bool> {
            if (v.tag != 4 || (v.n != 0 && v.n != 1)) return std::nullopt;
            return v.n == 1;
        };
        return CollectAvailableMissions(keys, visit, number, boolean, cleared);
    }
};
}

int main() {
    Fixture f;
    auto& states = f.table(MissionTable::States);
    auto& done = f.table(MissionTable::Finished);
    auto& locks = f.table(MissionTable::Locks);
    states.readable = false;
    assert(!f.sample()); // absent root, not an empty tree
    states.readable = true;
    done.readable = locks.readable = false;
    assert(f.sample() && f.sample()->empty()); // valid sentinel-only tree; no dependencies needed
    states.rows = {{1, {1, 1}}};
    states.complete = false;
    assert(!f.sample()); // truncated after a plausible row
    states.complete = true;
    assert(!f.sample()); // missing Finished table is not known unfinished
    done.readable = true;
    assert(!f.sample()); // missing Locks table is not known unlocked
    locks.readable = true;
    assert((f.sample() == std::vector<std::string>{"sm01"})); // sparse tables, state 1
    states.rows = {{1, {1, 2}}, {2, {1, 1}}, {3, {1, 1}}, {41, {-1, 0}}};
    assert((f.sample() == std::vector<std::string>{"cm03", "ep02"})); // state 2 needs an explicit zero
    assert(!f.sample(std::nullopt)); // missing clear episode number must not become zero
    done.rows = {{1, {1, 0}}, {3, {1, 9}}};
    assert((f.sample(3) == std::vector<std::string>{"sm01"}));
    locks.rows = {{1, {4, 1}}};
    assert(f.sample(3) && f.sample(3)->empty());
    locks.rows = {{1, {4, 0}}};
    assert((f.sample(3) == std::vector<std::string>{"sm01"}));
    locks.complete = false;
    assert(!f.sample(3));
    locks.complete = true;
    done.complete = false;
    assert(!f.sample(3));
    done.complete = true;
    locks.rows = {{1, {4, 7}}};
    assert(!f.sample(3)); // malformed lock, not a known unlocked mission
    locks.rows.clear();
    done.rows = {{1, {1, 0.5f}}};
    assert(!f.sample(3)); // corrupt recognized completion
    done.rows.clear();
    states.rows = {{1, {1, 1}}, {2, {4, 1}}};
    assert(!f.sample()); // don't publish a partial list if a recognized state is corrupt
    states.rows[1].second = {1, std::numeric_limits<float>::quiet_NaN()};
    assert(!f.sample());
    states.rows[1] = {1, {1, 1}};
    assert(!f.sample()); // duplicate recognized state
    states.rows = {{1, {1, 2}}};
    done.rows = {{1, {1, 0}}, {1, {1, 0}}};
    assert(!f.sample());
    done.rows.pop_back();
    locks.rows = {{1, {4, 0}}, {1, {4, 0}}};
    assert(!f.sample());
    states.rows = {{1, {1, 0}}, {2, {1, 3}}};
    assert(f.sample(std::nullopt) && f.sample(std::nullopt)->empty());
    std::puts("Companion mission list completeness tests passed.");
}
