// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** An ID denotes one logical attachment, never a permanent hardware identity. */
final class CompanionDisplayRoute {
    enum Sink { BUILT_IN, UNKNOWN, EXTERNAL }
    static final int NONE = -1;
    private int pinnedId = NONE;
    private String pinnedName;
    private boolean wasBound;
    // A temporary missing product report must never turn a known HDMI/cast sink into a
    // legacy candidate. This negative evidence expires on removal, not on a mode change.
    private final HashSet<Integer> externalAttachments = new HashSet<>();

    static final class Panel<T> {
        final T display;
        final int id;
        final String name;
        final Sink sink;
        final boolean on, thorMode;

        Panel(T display, int id, String name, Sink sink, boolean on, boolean thorMode) {
            this.display = display;
            this.id = id;
            this.name = name;
            this.sink = sink;
            this.on = on;
            this.thorMode = thorMode;
        }
    }

    int pinnedId() { return pinnedId; }

    void bound(int id, String name) {
        pinnedId = id;
        pinnedName = name;
        wasBound = true;
    }

    boolean removed(int id) {
        externalAttachments.remove(id);
        if (pinnedId == NONE || id != pinnedId) return false;
        pinnedId = NONE;
        pinnedName = null;
        return true;
    }

    <T> T retained(Panel<T> panel) {
        if (panel != null && panel.sink == Sink.EXTERNAL) externalAttachments.add(panel.id);
        return pinnedId != NONE && panel != null && panel.id == pinnedId && panel.on &&
                !externalAttachments.contains(panel.id) && Objects.equals(pinnedName, panel.name)
                ? panel.display : null;
    }

    <T> T discover(List<Panel<T>> eligible, boolean thorHost) {
        if (pinnedId != NONE) return null;  // Never divert around an attached but sleeping panel.
        Panel<T> builtin = null, fallback = null;
        boolean ambiguousFallback = false;
        int builtins = 0;
        for (Panel<T> panel : eligible) {
            if (panel.sink == Sink.EXTERNAL) externalAttachments.add(panel.id);
            if (externalAttachments.contains(panel.id)) continue;
            if (panel.sink == Sink.BUILT_IN) {
                // Sleeping built-ins still count: do not redirect to another screen while off.
                ++builtins;
                builtin = panel;
            } else if (panel.sink == Sink.UNKNOWN && panel.thorMode) {
                if (fallback != null) ambiguousFallback = true;
                fallback = panel;
            }
        }
        if (builtin != null) return builtins == 1 && builtin.on ? builtin.display : null;
        // The v1 Thor fallback is a heuristic for firmware not publishing product information.
        // Do not repeat it after removal: a new connection can reuse the old ID/name/size.
        return !wasBound && thorHost && !ambiguousFallback && fallback != null && fallback.on
                ? fallback.display : null;
    }
}
