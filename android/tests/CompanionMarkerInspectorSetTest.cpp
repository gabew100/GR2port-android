// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_marker_inspector_set.h"

#include <cassert>

using namespace Gr2Port::PlayerControl;
using namespace Gr2Port::PlayerControl::Detail;

int main() {
    constexpr InspectorMarker first{{1, 4}, 100}, second{{2, 4}, 200}, replacement{{1, 4}, 300};
    constexpr InspectorMarker entries[]{first, second};
    constexpr MarkerFrame original{2, 3, 5, 1000, true}, fresh{2, 3, 15, 2200, true},
        latest{2, 3, 16, 2201, true};
    InspectorMarkerTickets tickets;
    const auto id = tickets.Open(original, 7, entries);
    assert(id && tickets.Resolve(id, 7, 2, 3, first.marker) == first);
    assert(tickets.Resolve(id, 7, 2, 3, second.marker) == second);
    assert(tickets.Resolve(id, 7, 2, 3, first.marker) != replacement);
    assert(!tickets.Resolve(id, 6, 2, 3, first.marker));
    assert(!tickets.Resolve(id, 7, 1, 3, first.marker));
    assert(!tickets.Resolve(id, 7, 2, 4, first.marker));
    assert(!tickets.Resolve(id + 1, 7, 2, 3, first.marker));
    assert(!tickets.Resolve(id, 7, 2, 3, {8, 9}));
    tickets.Retire(id + 1);
    assert(tickets.Resolve(id, 7, 2, 3, first.marker));

    const InspectorSetSource current{id, 7, fresh, first};
    assert(AcceptsInspectorSet(current, latest, 7, 2250));
    assert(!AcceptsInspectorSet({id, 7, original, first}, latest, 7, 2250));
    assert(!AcceptsInspectorSet(current, latest, 7, 2700));
    assert(!AcceptsInspectorSet(current, latest, 7, 2200));
    assert(!AcceptsInspectorSet(current, latest, 8, 2250));
    assert(!AcceptsInspectorSet(current, {2, 4, 16, 2201, true}, 7, 2250));
    assert(!AcceptsInspectorSet(current, {2, 3, 16, 2201, false}, 7, 2250));

    const auto check = [&](bool initial, bool final, bool key_observed, bool claim_ok,
                           bool setter_ok, bool verified, int sets_expected, bool outcome) {
        int calls = 0, set_calls = 0, ack_calls = 0;
        assert(ApplyInspectorSet(
                   current,
                   [&](InspectorMarker candidate) {
                       assert(candidate == first);
                       return ++calls == 1 ? initial : final;
                   },
                   [&](MapMarkerIdentity identity) -> std::optional<unsigned> {
                       assert(identity == first.marker);
                       return key_observed ? std::optional{99u} : std::nullopt;
                   },
                   [&] { return claim_ok; },
                   [&](unsigned key) { assert(key == 99); ++set_calls; return setter_ok; },
                   [&](unsigned key) { assert(key == 99); ++ack_calls; return verified; }) == outcome);
        assert(set_calls == sets_expected && ack_calls == (setter_ok ? sets_expected : 0));
    };
    check(false, true, true, true, true, true, 0, false); // Original address absent.
    check(true, false, true, true, true, true, 0, false); // Changed during key lookup.
    check(true, true, false, true, true, true, 0, false); // No trusted key.
    check(true, true, true, false, true, true, 0, false); // Inspector closed before claim.
    check(true, true, true, true, false, true, 1, false);
    check(true, true, true, true, true, false, 1, false); // Setter alone is not confirmation.
    check(true, true, true, true, true, true, 1, true);

    tickets.Retire(id);
    assert(!tickets.Resolve(id, 7, 2, 3, first.marker));
    const auto reopened = tickets.Open(fresh, 7, entries);
    assert(reopened && reopened != id && !tickets.Resolve(id, 7, 2, 3, first.marker));
    assert(tickets.Resolve(reopened, 7, 2, 3, first.marker) == first);
    constexpr InspectorMarker duplicates[]{first, replacement, second};
    const auto ambiguous = tickets.Open(fresh, 7, duplicates);
    assert(ambiguous && !tickets.Resolve(ambiguous, 7, 2, 3, first.marker));
    assert(tickets.Resolve(ambiguous, 7, 2, 3, second.marker) == second);
    tickets.Retire();
    assert(!tickets.Resolve(ambiguous, 7, 2, 3, second.marker));
}
