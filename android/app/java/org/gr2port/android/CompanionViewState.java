// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.os.Bundle;

/** Navigation preferences only. Restoring one must never replay a guest action. */
final class CompanionViewState {
    private static final String PREFIX = "org.gr2port.android.companion.ui.v1.";
    // These keys (not translated labels or enum ordinals) are the saved UI contract.
    enum GearSection { EQUIPPED, INVENTORY, UPGRADES }
    static final CompanionViewState DEFAULT = new CompanionViewState(0,
            CompanionUiState.MissionFilter.ALL, GearSection.EQUIPPED, 0, 0);

    final int tab, socket, upgrade;
    final CompanionUiState.MissionFilter filter;
    final GearSection gear;

    CompanionViewState(int tab, CompanionUiState.MissionFilter filter, GearSection gear,
                       int socket, int upgrade) {
        this.tab = validIndex(tab, 4);
        this.filter = filter == null ? CompanionUiState.MissionFilter.ALL : filter;
        this.gear = gear == null ? GearSection.EQUIPPED : gear;
        this.socket = validIndex(socket, 3);
        this.upgrade = validIndex(upgrade, 6);
    }

    private static int validIndex(int index, int count) {
        return index >= 0 && index < count ? index : 0;
    }

    private static <E extends Enum<E>> E enumKey(Object key, Class<E> type, E fallback) {
        if (key instanceof String) {
            try { return Enum.valueOf(type, (String) key); }
            catch (IllegalArgumentException ignored) { /* unknown key */ }
        }
        return fallback;
    }

    void writeTo(Bundle out) {
        out.putInt(PREFIX + "tab", tab);
        out.putString(PREFIX + "filter", filter.name());
        out.putString(PREFIX + "gear", gear.name());
        out.putInt(PREFIX + "socket", socket);
        out.putInt(PREFIX + "upgrade", upgrade);
    }

    static CompanionViewState readFrom(Bundle in) {
        if (in == null) return DEFAULT;
        try {
            return new CompanionViewState(in.getInt(PREFIX + "tab", 0),
                    enumKey(in.getString(PREFIX + "filter"), CompanionUiState.MissionFilter.class, DEFAULT.filter),
                    enumKey(in.getString(PREFIX + "gear"), GearSection.class, DEFAULT.gear),
                    in.getInt(PREFIX + "socket", 0), in.getInt(PREFIX + "upgrade", 0));
        } catch (RuntimeException malformed) {
            // Android may reject unparcelling a stale saved bundle; keep the UI usable.
            return DEFAULT;
        }
    }
}
