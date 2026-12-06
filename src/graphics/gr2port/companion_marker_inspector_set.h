// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include "graphics/gr2port/companion_projected_markers.h"

namespace Gr2Port::PlayerControl::Detail {

// All addresses in this record are private to the host. A marker's guest address is
// not a persistent ID; an entirely unobserved same-address/same-pair reuse is indistinguishable.
struct InspectorMarker {
    MapMarkerIdentity marker;
    std::uint64_t address;
    bool operator==(const InspectorMarker&) const = default;
};

struct InspectorSetSource {
    std::uint64_t ticket, session;
    MarkerFrame shown;
    InspectorMarker candidate;
};

class InspectorMarkerTickets {
public:
    std::uint64_t Open(MarkerFrame frame, std::uint64_t session,
                       std::span<const InspectorMarker> markers) {
        Retire();
        if (!frame.page || !frame.view || !frame.projection || !frame.produced_at_ms ||
            !frame.district || !session || markers.size() > entries.size()) return 0;
        if (!++sequence) ++sequence;
        ticket = sequence;
        page = frame.page;
        view = frame.view;
        epoch = session;
        count = markers.size();
        std::ranges::copy(markers, entries.begin());
        return ticket;
    }

    void Retire(std::uint64_t expected = 0) {
        if (!expected || expected == ticket) ticket = 0;
    }

    std::optional<InspectorMarker> Resolve(std::uint64_t expected, std::uint64_t session,
                                           std::uint64_t frame_page, std::uint64_t frame_view,
                                           MapMarkerIdentity identity) const {
        if (!ticket || expected != ticket || session != epoch ||
            frame_page != page || frame_view != view) return {};
        std::optional<InspectorMarker> match;
        for (const auto& entry : std::span{entries}.first(count)) {
            if (entry.marker != identity) continue;
            if (!entry.address || match) return {};
            match = entry;
        }
        return match;
    }

private:
    std::array<InspectorMarker, ProjectedMarkerSnapshot::Capacity> entries;
    std::uint64_t sequence{}, ticket{}, epoch{}, page{}, view{};
    std::size_t count{};
};

inline bool AcceptsInspectorSet(const InspectorSetSource& source, MarkerFrame current,
                                std::uint64_t session, std::uint64_t now) {
    return source.ticket && source.candidate.address && session && session == source.session &&
           MatchesMarkerFrame(source.shown, current, source.shown.page, source.shown.view,
                              source.shown.projection, now);
}

template <typename MatchesLive, typename ResolveKey, typename Claim, typename Set, typename Verify>
bool ApplyInspectorSet(const InspectorSetSource& source, MatchesLive matches, ResolveKey resolve,
                       Claim claim, Set set, Verify verify) {
    if (!matches(source.candidate)) return false;
    const auto key = resolve(source.candidate.marker);
    if (!key || !matches(source.candidate) || !claim()) return false;
    return set(*key) && verify(*key);
}

} // namespace Gr2Port::PlayerControl::Detail
