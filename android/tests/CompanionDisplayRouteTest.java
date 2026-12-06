// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import static org.gr2port.android.CompanionDisplayRoute.Sink.*;

public final class CompanionDisplayRouteTest {
    private static int checks;

    private static CompanionDisplayRoute.Panel<String> panel(int id, String token,
            CompanionDisplayRoute.Sink sink, boolean on, boolean thorMode) {
        // Deliberately give every panel the same user-visible name, including a cast twin.
        return new CompanionDisplayRoute.Panel<>(token, id, "Display", sink, on, thorMode);
    }

    private static void check(Object expected, Object actual) {
        checks++;
        if (!Objects.equals(expected, actual))
            throw new AssertionError("expected " + expected + ", got " + actual);
    }

    public static void main(String[] args) {
        var route = new CompanionDisplayRoute();
        var internal = panel(2, "lower", BUILT_IN, true, false);
        var external = panel(3, "HDMI", EXTERNAL, true, true);
        var unknown = panel(4, "legacy", UNKNOWN, true, true);
        var other = panel(5, "unrelated", UNKNOWN, true, false);
        for (boolean thor : new boolean[]{true, false}) {
            check("lower", route.discover(Arrays.asList(external, unknown, internal), thor));
            check("lower", route.discover(Arrays.asList(internal, unknown, external), thor));
            check(null, route.discover(List.of(external), thor));
            check(null, route.discover(List.of(other), thor));
            check(null, route.discover(List.of(internal, panel(6, "another", BUILT_IN, false, true)), thor));
            check(null, route.discover(List.of(panel(2, "asleep", BUILT_IN, false, false), unknown), thor));
        }
        check("legacy", route.discover(List.of(unknown), true));
        check(null, route.discover(List.of(unknown), false));
        check(null, route.discover(List.of(unknown, panel(5, "clone", UNKNOWN, true, true)), true));
        check(null, route.discover(List.of(unknown, panel(5, "off", UNKNOWN, false, true)), true));
        check(null, route.discover(List.of(panel(4, "off", UNKNOWN, false, true)), true));
        check(null, route.discover(List.of(panel(3, "HDMI lost product info", UNKNOWN, true, true)), true));
        check(null, route.discover(List.of(panel(3, "conflicting sink type", BUILT_IN, true, true)), true));
        check(false, route.removed(3));  // Withdraws negative evidence for this attachment.
        check("physically new panel", route.discover(List.of(panel(3, "physically new panel", BUILT_IN, true, false)), true));
        check(null, route.retained(unknown));
        route.bound(4, "Display");
        check("legacy", route.retained(unknown));
        check("mode changed", route.retained(panel(4, "mode changed", UNKNOWN, true, false)));
        check(null, route.retained(panel(4, "off", UNKNOWN, false, false)));
        check(null, route.retained(null));
        check(null, route.discover(List.of(internal, external), true));
        check(null, route.retained(new CompanionDisplayRoute.Panel<>("other", 4, "Changed", UNKNOWN, true, true)));
        check(false, route.removed(3));
        check("legacy", route.retained(unknown));
        check(null, route.retained(panel(4, "HDMI reused id", EXTERNAL, true, true)));
        check(null, route.retained(panel(4, "now unknown", UNKNOWN, true, true)));
        check(null, route.retained(panel(4, "contradicts external", BUILT_IN, true, true)));
        check(true, route.removed(4));
        check(null, route.retained(unknown));
        check(false, route.removed(4));
        check(null, route.discover(List.of(unknown), true)); // same ID, name, size are insufficient
        check(null, route.discover(List.of(panel(6, "new legacy id", UNKNOWN, true, true)), true));
        check(null, route.discover(List.of(external), true));
        check("lower", route.discover(List.of(internal, external), true));
        check("proven new id", route.discover(List.of(panel(9, "proven new id", BUILT_IN, true, false)), true));
        route.bound(internal.id, internal.name);
        check(null, route.retained(external));
        check("lower", route.retained(internal));
        check("same attachment", route.retained(panel(2, "same attachment", UNKNOWN, true, false)));
        // A new GameActivity starts cold; a full restart doesn't preserve ephemeral display IDs.
        check("legacy", new CompanionDisplayRoute().discover(List.of(unknown), true));
        System.out.println("CompanionDisplayRouteTest: " + checks + " checks passed");
    }
}
