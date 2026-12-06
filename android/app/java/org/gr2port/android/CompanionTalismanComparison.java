// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Read-only comparison of observed skills on two inventory slots in the same journal sample. */
final class CompanionTalismanComparison {
    enum Status { AVAILABLE, UNAVAILABLE, INVALID, ITEM_MISSING }
    enum ShapeRelation { SAME, DIFFERENT, UNKNOWN }

    final Status status;
    final CompanionTalismanInventory.Item first, second;
    final ShapeRelation shapeRelation;
    // Relative to first -> second. IDs are ascending, one entry per observed occurrence.
    // Only AVAILABLE results can indicate "no skills" or "no differences".
    final List<Integer> shared, lost, gained;

    private CompanionTalismanComparison(Status status, CompanionTalismanInventory.Item first,
            CompanionTalismanInventory.Item second, ShapeRelation shapeRelation,
            List<Integer> shared, List<Integer> lost, List<Integer> gained) {
        this.status = status;
        this.first = first;
        this.second = second;
        this.shapeRelation = shapeRelation;
        this.shared = Collections.unmodifiableList(shared);
        this.lost = Collections.unmodifiableList(lost);
        this.gained = Collections.unmodifiableList(gained);
    }

    static CompanionTalismanComparison compare(CompanionTalismanInventory inventory,
            int firstSlot, int secondSlot) {
        if (inventory == null || inventory.status == CompanionTalismanInventory.Status.UNAVAILABLE)
            return noComparison(Status.UNAVAILABLE);
        if (inventory.status != CompanionTalismanInventory.Status.AVAILABLE ||
                firstSlot < 1 || firstSlot > CompanionTalismanInventory.MAX_SLOTS ||
                secondSlot < 1 || secondSlot > CompanionTalismanInventory.MAX_SLOTS)
            return noComparison(Status.INVALID);

        CompanionTalismanInventory.Item first = null, second = null;
        for (CompanionTalismanInventory.Item item : inventory.items) {
            if (item.slot == firstSlot) first = item;
            if (item.slot == secondSlot) second = item;
            if (first != null && second != null) break;
        }
        if (first == null || second == null) return noComparison(Status.ITEM_MISSING);

        // The guest has three lanes per item. Match each occurrence once, regardless of lane.
        List<Integer> shared = new ArrayList<>(), lost = new ArrayList<>();
        List<Integer> gained = new ArrayList<>(second.skills);
        for (Integer id : first.skills) {
            if (gained.remove(id)) shared.add(id); // remove the Integer value, not a list index
            else lost.add(id);
        }
        Collections.sort(shared);
        Collections.sort(lost);
        Collections.sort(gained);
        // Raw shape codes remain available on each item. Only documented shapes have labels.
        ShapeRelation shapes = !first.hasKnownShape() || !second.hasKnownShape()
                ? ShapeRelation.UNKNOWN
                : first.shape == second.shape ? ShapeRelation.SAME : ShapeRelation.DIFFERENT;
        return new CompanionTalismanComparison(Status.AVAILABLE, first, second, shapes,
                shared, lost, gained);
    }

    private static CompanionTalismanComparison noComparison(Status status) {
        List<Integer> empty = Collections.emptyList();
        return new CompanionTalismanComparison(status, null, null, ShapeRelation.UNKNOWN,
                empty, empty, empty);
    }
}
