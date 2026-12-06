// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Read-only projection of SampleJournal's v1.11 Talisman and TalismanEquipped sample. */
final class CompanionTalismanInventory {
    static final int MAX_SLOTS = 999;
    static final int UNKNOWN = -1;
    enum Status { UNAVAILABLE, INVALID, AVAILABLE }
    enum Worn { UNKNOWN, EQUIPPED, NOT_EQUIPPED }

    static final class Item {
        final int slot;
        // Raw guest shape (1–15); only shapes 1–3 have known art and names.
        final int shape;
        final int color, nameId;
        final List<Integer> skills;
        final boolean protectedItem;
        final Worn worn;
        final int socket; // 0–2 only when a unique equipped entry identifies this item.
        // Retain selection only within the same save/session and with this observed identity.
        // The guest provides no permanent instance ID; an identical replacement is indistinguishable.
        final long fingerprint;

        private Item(int slot, int shape, int color, int nameId, List<Integer> skills,
                     boolean protectedItem, Worn worn, int socket, long fingerprint) {
            this.slot = slot;
            this.shape = shape;
            this.color = color;
            this.nameId = nameId;
            this.skills = Collections.unmodifiableList(skills);
            this.protectedItem = protectedItem;
            this.worn = worn;
            this.socket = socket;
            this.fingerprint = fingerprint;
        }

        boolean hasKnownShape() { return shape >= 1 && shape <= 3; }
    }

    final Status status;
    final List<Item> items; // Sorted by actual inventory slot, independent of guest enumeration order.

    private CompanionTalismanInventory(Status status, List<Item> items) {
        this.status = status;
        this.items = Collections.unmodifiableList(items);
    }

    static CompanionTalismanInventory fromJournal(JSONObject journal) {
        if (journal == null || !journal.has("talismans") || journal.isNull("talismans")) {
            return noItems(Status.UNAVAILABLE);
        }
        JSONArray rows = journal.optJSONArray("talismans");
        if (rows == null || rows.length() > MAX_SLOTS) return noItems(Status.INVALID);
        int[] sockets = readSockets(journal.optJSONArray("equipped"));
        Item[] bySlot = new Item[MAX_SLOTS + 1];
        for (int n = 0; n < rows.length(); n++) {
            JSONObject row = rows.optJSONObject(n);
            if (row == null) return noItems(Status.INVALID);
            int slot = integer(row.opt("slot"), 1, MAX_SLOTS);
            int shape = integer(row.opt("shape"), 1, 15);
            JSONArray ids = row.optJSONArray("skills");
            if (slot == UNKNOWN || bySlot[slot] != null || shape == UNKNOWN ||
                    ids == null || ids.length() != 3 || !(row.opt("protected") instanceof Boolean)) {
                // Do not present a damaged purportedly complete snapshot as a partial inventory.
                return noItems(Status.INVALID);
            }

            List<Integer> skills = new ArrayList<>(3);
            long fingerprint = ((long) slot << 4) | shape;
            for (int k = 0; k < ids.length(); k++) {
                int id = integer(ids.opt(k), 0, 255);
                if (id == UNKNOWN) return noItems(Status.INVALID);
                fingerprint = (fingerprint << 8) | id;
                if (id > 0) skills.add(id); // Keep duplicates; zero is an unused lane.
            }

            int socket = UNKNOWN;
            boolean allReadable = true;
            for (int k = 0; k < sockets.length; k++) {
                if (sockets[k] == slot) socket = k;
                if (sockets[k] == UNKNOWN) allReadable = false;
            }
            Worn worn = socket != UNKNOWN ? Worn.EQUIPPED :
                    allReadable ? Worn.NOT_EQUIPPED : Worn.UNKNOWN;
            int name = integer(row.opt("nameId"), 16, 255);
            bySlot[slot] = new Item(slot, shape, integer(row.opt("color"), 0, 4),
                    name == UNKNOWN ? 0 : name, skills, row.optBoolean("protected"), worn, socket,
                    fingerprint);
        }
        List<Item> items = new ArrayList<>(rows.length());
        for (Item item : bySlot) if (item != null) items.add(item);
        return new CompanionTalismanInventory(Status.AVAILABLE, items);
    }

    /** shape 0 = all, skill 0 = all. No localized text or guessed skill effects are used. */
    List<Item> filter(int shape, int skill) {
        if (shape < 0 || shape > 15 || skill < 0 || skill > 255) return Collections.emptyList();
        if (shape == 0 && skill == 0) return items;
        List<Item> selected = new ArrayList<>();
        for (Item item : items) {
            if ((shape == 0 || item.shape == shape) && (skill == 0 || item.skills.contains(skill))) {
                selected.add(item);
            }
        }
        return Collections.unmodifiableList(selected);
    }

    private static int[] readSockets(JSONArray equipped) {
        int[] slots = {UNKNOWN, UNKNOWN, UNKNOWN};
        if (equipped == null || equipped.length() != slots.length) return slots;
        for (int i = 0; i < slots.length; i++) slots[i] = integer(equipped.opt(i), 0, MAX_SLOTS);
        // Two sockets cannot own the same inventory item. Do not guess which socket to name.
        for (int i = 0; i < slots.length; i++) {
            for (int j = i + 1; j < slots.length; j++) {
                if (slots[i] > 0 && slots[i] == slots[j]) {
                    return new int[]{UNKNOWN, UNKNOWN, UNKNOWN};
                }
            }
        }
        return slots;
    }

    private static int integer(Object raw, int min, int max) {
        // Native nlohmann JSON emits integral fields as JSON integers (not strings or booleans).
        if (!(raw instanceof Integer || raw instanceof Long)) return UNKNOWN;
        long value = ((Number) raw).longValue();
        return value < min || value > max ? UNKNOWN : (int) value;
    }

    private static CompanionTalismanInventory noItems(Status status) {
        return new CompanionTalismanInventory(status, Collections.emptyList());
    }
}
