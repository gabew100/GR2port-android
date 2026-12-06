// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

/**
 * Key-pair ownership policy, not an input listener. No device is claimed on startup, on
 * connection, or on an input event. Feed both edges, even when unclaimed, on one UI thread.
 * Use a Device for one connected lifetime; never carry a claim across reuse of an Android ID.
 *
 * A future adapter must filter sources, preserve unhandled events for SDL, and cancel logical UI
 * presses returned by claim/end/disconnect (never synthesize an Android or SDL key-up).
 * Some controllers emit AXIS_HAT_X/Y, not keys, or emit both. Those axes belong to joystick
 * motion events: do not intercept the whole event (it may also contain gameplay sticks).
 * Integrating hats needs neutral/release tracking, hysteresis and duplicate-axis/key tests.
 */
final class CompanionNavOwnership {
    // Stable Android KeyEvent values. System BACK, volume, triggers and typing keys are not ours.
    private static final int[] KEYS = {19, 20, 21, 22, 23, 66, 160, 111, 96, 97};
    // DPAD up/down/left/right are repeatable; center, Enter, keypad Enter, Esc, A/B are not.
    private static final int DIRECTION_BITS = 0xf;
    private static final int[] NONE = {};

    enum Route {
        PASS,       // Return the original event to its normal route.
        PRESS, REPEAT, RELEASE, CANCEL, // Logical companion events; CANCEL must not activate.
        CONSUME     // Swallow a paired edge/repeat without triggering another UI action.
    }

    static final class Device {
        final int androidId;
        private boolean disconnected;
        // One bit per physical key, not per logical action (e.g. Enter and center are distinct).
        private int hostHeld, companionHeld, draining;

        Device(int androidId) {
            this.androidId = androidId;
        }
    }

    private Device claimed;

    boolean owns(Device device) {
        return claimed != null && claimed == device;
    }

    /** Explicit opt-in only. Reclaiming the same device is idempotent. */
    int[] claim(Device device) {
        if (device == null || device.disconnected || owns(device)) return NONE;
        int[] cancelled = end();
        claimed = device;
        return cancelled;
    }

    /** Immediately cancel local holds, but still consume their matching physical ups. */
    int[] end() {
        if (claimed == null) return NONE;
        int held = claimed.companionHeld;
        claimed.draining |= held;
        claimed.companionHeld = 0;
        claimed = null;
        if (held == 0) return NONE;
        int[] cancelled = new int[Integer.bitCount(held)];
        int n = 0;
        for (int i = 0; i < KEYS.length; i++) {
            if ((held & (1 << i)) != 0) cancelled[n++] = KEYS[i];
        }
        return cancelled;
    }

    int[] disconnect(Device device) {
        if (device == null) return NONE;
        device.disconnected = true;
        // Late paired releases may still arrive on this lifetime. A new connection gets a fresh
        // Device, even for the same androidId. The router does not retain disconnected devices.
        return owns(device) ? end() : NONE;
    }

    private static int bit(int keyCode) {
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i] == keyCode) return 1 << i;
        }
        return 0;
    }

    Route down(Device device, int keyCode, int repeatCount) {
        int bit = bit(keyCode);
        if (device == null || bit == 0) return Route.PASS;
        if ((device.draining & bit) != 0) return Route.CONSUME;
        if ((device.hostHeld & bit) != 0) return Route.PASS;
        if ((device.companionHeld & bit) != 0) {
            return repeatCount > 0 && (bit & DIRECTION_BITS) != 0 ? Route.REPEAT : Route.CONSUME;
        }
        // A first-observed repeat implies someone else got the original down.
        if (!owns(device) || repeatCount != 0) {
            device.hostHeld |= bit;
            return Route.PASS;
        }
        device.companionHeld |= bit;
        return Route.PRESS;
    }

    Route up(Device device, int keyCode, boolean cancelled) {
        int bit = bit(keyCode);
        if (device == null || bit == 0) return Route.PASS;
        if ((device.draining & bit) != 0) {
            device.draining &= ~bit;
            return Route.CONSUME;
        }
        if ((device.companionHeld & bit) != 0) {
            device.companionHeld &= ~bit;
            return cancelled ? Route.CANCEL : Route.RELEASE;
        }
        device.hostHeld &= ~bit;
        return Route.PASS; // Includes orphan ups: prior down may have reached SDL before us.
    }
}
