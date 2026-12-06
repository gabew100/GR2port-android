// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.util.Arrays;
import static org.gr2port.android.CompanionNavOwnership.Route.*;

/** Host JVM tests; no Android input, focus changes or physical device required. */
public final class CompanionNavOwnershipTest {
    private static int checks;

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static void keys(int[] actual, int... expected) {
        check(Arrays.equals(actual, expected), "cancelled keys: got " + Arrays.toString(actual)
                + ", expected " + Arrays.toString(expected));
    }

    public static void main(String[] args) {
        CompanionNavOwnership nav = new CompanionNavOwnership();
        CompanionNavOwnership.Device pad = new CompanionNavOwnership.Device(9);
        CompanionNavOwnership.Device keyboard = new CompanionNavOwnership.Device(-1);
        check(!nav.owns(null) && !nav.owns(pad), "no default claim");
        check(nav.down(pad, 19, 0) == PASS, "initial gameplay down");
        keys(nav.claim(pad));
        check(nav.down(pad, 19, 1) == PASS && nav.down(pad, 19, 0) == PASS,
                "a held gameplay key must never transfer, including duplicate down");
        check(nav.up(pad, 19, false) == PASS, "SDL must see its original up");
        check(nav.up(pad, 20, false) == PASS, "unknown up must not be stolen");
        check(nav.down(pad, 21, 3) == PASS && nav.up(pad, 21, false) == PASS,
                "first observed repeat belongs to original route");
        for (int key : new int[] {19, 20, 21, 22, 23, 66, 160, 111, 96, 97}) {
            check(nav.down(pad, key, 0) == PRESS, "fresh press " + key);
            check(nav.down(pad, key, 0) == CONSUME, "suppress duplicate down " + key);
            check(nav.down(pad, key, 1) == (key <= 22 ? REPEAT : CONSUME),
                    "only directions should auto-repeat " + key);
            check(nav.up(pad, key, false) == RELEASE, "paired normal release " + key);
        }
        for (int key : new int[] {3, 4, 24, 26, 29, 61, 102, 108, -1, 9999}) {
            check(nav.down(pad, key, 0) == PASS && nav.up(pad, key, false) == PASS,
                    "unclaimed system/gameplay/typing key " + key);
        }
        check(nav.down(pad, 66, 0) == PRESS && nav.up(pad, 66, true) == CANCEL,
                "cancelled confirm must not activate");
        check(nav.down(pad, 66, 0) == PRESS && nav.down(pad, 23, 0) == PRESS,
                "distinct physical confirm keys can be held");
        check(nav.down(keyboard, 66, 0) == PASS, "same key on other device remains with SDL");
        keys(nav.claim(pad)); // No cancellation or ownership transfer for redundant claim.
        keys(nav.claim(keyboard), 23, 66);
        check(nav.owns(keyboard) && !nav.owns(pad), "explicit swap");
        check(nav.down(keyboard, 66, 1) == PASS && nav.up(keyboard, 66, false) == PASS,
                "held key on newly claimed device still belongs to game");
        check(nav.down(pad, 23, 1) == CONSUME && nav.up(pad, 23, true) == CONSUME,
                "late repeats/cancelled release don't leak after swap");
        keys(nav.claim(pad));
        check(nav.down(pad, 66, 1) == CONSUME && nav.up(pad, 66, false) == CONSUME,
                "rapid reclaim does not resurrect old logical hold");
        check(nav.down(pad, 66, 0) == PRESS && nav.up(pad, 66, false) == RELEASE,
                "fresh press after drain works normally");
        check(nav.down(pad, 19, 0) == PRESS, "direction held at end");
        keys(nav.end(), 19);
        keys(nav.end());
        check(nav.up(pad, 19, false) == CONSUME && nav.down(pad, 19, 0) == PASS,
                "ended companion consumes last paired up and relinquishes new downs");
        check(nav.up(pad, 19, false) == PASS, "host receives its paired up");
        keys(nav.claim(pad));
        keys(nav.disconnect(keyboard));
        keys(nav.claim(keyboard));
        check(nav.owns(pad), "unrelated disconnect/stale claim cannot steal focus");
        check(nav.down(pad, 20, 0) == PRESS, "held at disconnect");
        keys(nav.disconnect(pad), 20);
        keys(nav.disconnect(pad));
        keys(nav.claim(pad));
        CompanionNavOwnership.Device replugged = new CompanionNavOwnership.Device(pad.androidId);
        check(!nav.owns(pad) && !nav.owns(replugged), "hotplug never implicitly claims");
        keys(nav.claim(replugged));
        check(nav.down(replugged, 20, 0) == PRESS, "new lifetime starts without old hold");
        check(nav.up(pad, 20, false) == CONSUME, "old queued release drains old lifetime only");
        check(nav.up(replugged, 20, false) == RELEASE, "new lifetime's hold survives");
        keys(nav.claim(null));
        check(nav.owns(replugged) && nav.down(null, 19, 0) == PASS
                && nav.up(null, 19, false) == PASS, "unknown device cannot take over");
        System.out.println("CompanionNavOwnershipTest: " + checks + " checks passed");
    }
}
