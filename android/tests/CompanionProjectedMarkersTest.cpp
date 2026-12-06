// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_projected_markers.h"

#include <cassert>
#include <limits>

using namespace Gr2Port::PlayerControl;
using namespace Gr2Port::PlayerControl::Detail;

int main() {
    const MarkerFrame shown{5, 7, 11, 1000, true};
    const MarkerFrame latest{5, 7, 13, 1010, true};
    const auto matches = [&](MarkerFrame current, std::uint64_t now = 1015) {
        return MatchesMarkerFrame(shown, current, 5, 7, 11, now);
    };
    assert(matches(latest) && matches(latest, 1499) && !matches(latest, 1500));
    assert(!matches(latest, 1009) && !matches({5, 7, 13, 999, true}));
    assert(!matches({6, 7, 13, 1010, true}) && !matches({5, 8, 13, 1010, true}));
    assert(!matches({5, 7, 13, 1010, false}) && !matches({5, 7, 10, 1010, true}));
    assert(!MatchesMarkerFrame(shown, latest, 5, 7, 12, 1015));
    assert(!MatchesMarkerFrame({5, 7, 11, 1000, false}, latest, 5, 7, 11, 1015));
    assert(!MatchesMarkerFrame({5, 7, 11, 0, true}, latest, 5, 7, 11, 1015));
    assert(!MatchesMarkerFrame({}, {}, 0, 0, 0, 1));

    const auto empty = SummarizeProjectedMarkers(shown, {});
    assert(empty && !empty->count && !empty->ambiguous && !empty->truncated);
    assert(empty->page == 5 && empty->view == 7 && empty->projection == 11 &&
           empty->produced_at_ms == 1000);
    ProjectedMapMarker values[] = {{{3, 9}, {1.f, -2.f}}, {{2, 9}, {.2f, .3f}},
                                    {{3, 9}, {0.f, 0.f}}, {{2, 1}, {-.05f, .4f}}};
    const auto filtered = SummarizeProjectedMarkers(shown, values);
    assert(filtered && filtered->count == 2 && filtered->ambiguous && !filtered->truncated);
    assert((filtered->markers[0].marker == MapMarkerIdentity{2, 1}));
    assert((filtered->markers[1].marker == MapMarkerIdentity{2, 9}));
    assert(filtered->markers[0].point[0] == -.05f && filtered->markers[0].point[1] == .4f);
    ProjectedMapMarker invalid[] = {{{0, 0}, {0.f, std::numeric_limits<float>::infinity()}}};
    assert(!SummarizeProjectedMarkers(shown, invalid));
    invalid[0].point = {std::numeric_limits<float>::quiet_NaN(), 0.f};
    assert(!SummarizeProjectedMarkers(shown, invalid));
    std::array<ProjectedMapMarker, ProjectedMarkerSourceLimit + 1> many{};
    assert(!SummarizeProjectedMarkers(shown, many));
    for (std::size_t i = 0; i < many.size(); ++i) many[i].marker = {0, static_cast<std::uint32_t>(i)};
    auto full = std::span{many}.first(ProjectedMarkerSourceLimit);
    full.back().marker = full.front().marker; // duplicate beyond the output cap
    const auto capped = SummarizeProjectedMarkers(shown, full);
    assert(capped && capped->truncated && capped->ambiguous && capped->count == capped->Capacity);
    assert(capped->markers[0].marker.second == 1 && capped->markers.back().marker.second == capped->Capacity);
    const auto all_duplicates = SummarizeProjectedMarkers(shown, full.first(2));
    assert(all_duplicates && !all_duplicates->count && all_duplicates->ambiguous && !all_duplicates->truncated);
}
