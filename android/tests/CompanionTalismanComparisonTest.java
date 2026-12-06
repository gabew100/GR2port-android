// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

import static org.gr2port.android.CompanionTalismanComparison.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class CompanionTalismanComparisonTest {
    private static JSONObject item(int slot, int shape, int... ids) throws JSONException {
        JSONArray skills = new JSONArray();
        for (int id : ids) skills.put(id);
        return new JSONObject().put("slot", slot).put("shape", shape)
                .put("protected", false).put("skills", skills);
    }

    private static CompanionTalismanInventory inventory(JSONObject... rows) throws JSONException {
        JSONArray items = new JSONArray();
        for (JSONObject row : rows) items.put(row);
        return CompanionTalismanInventory.fromJournal(new JSONObject().put("talismans", items));
    }

    @Test public void sparseDifferentShapesAndUnknownLabelsStillCompareObservedIds() throws Exception {
        // Omit first name; invalid second name must not discard an observed skill with ID 255.
        CompanionTalismanInventory inv = inventory(item(999, 3, 255, 8, 2).put("nameId", "bad"),
                item(57, 1, 12, 255, 7));
        CompanionTalismanComparison c = compare(inv, 57, 999);
        assertEquals(Status.AVAILABLE, c.status);
        assertEquals(57, c.first.slot);
        assertEquals(999, c.second.slot);
        assertEquals(ShapeRelation.DIFFERENT, c.shapeRelation);
        assertEquals(Collections.singletonList(255), c.shared);
        assertEquals(Arrays.asList(7, 12), c.lost);
        assertEquals(Arrays.asList(2, 8), c.gained);
        assertEquals(Arrays.asList(12, 255, 7), c.first.skills);
        assertEquals(Arrays.asList(255, 8, 2), c.second.skills);
    }

    @Test public void duplicateIdsAreConsumedOnceEachEvenWhenLaneOrderDiffers() throws Exception {
        CompanionTalismanInventory inv = inventory(item(1, 2, 12, 3, 12), item(2, 2, 3, 12, 3));
        CompanionTalismanComparison c = compare(inv, 1, 2);
        assertEquals(Arrays.asList(3, 12), c.shared);
        assertEquals(Collections.singletonList(12), c.lost);
        assertEquals(Collections.singletonList(3), c.gained);
        assertEquals(ShapeRelation.SAME, c.shapeRelation);
        CompanionTalismanComparison reverse = compare(inv, 2, 1);
        assertEquals(c.shared, reverse.shared);
        assertEquals(c.lost, reverse.gained);
        assertEquals(c.gained, reverse.lost);
    }

    @Test public void identicalMultisetsAndKnownEmptyAreNotUnavailable() throws Exception {
        CompanionTalismanInventory inv = inventory(item(1, 1, 8, 1, 8), item(2, 1, 8, 8, 1),
                item(3, 1, 0, 0, 0));
        CompanionTalismanComparison c = compare(inv, 1, 2);
        assertEquals(Arrays.asList(1, 8, 8), c.shared);
        assertTrue(c.lost.isEmpty());
        assertTrue(c.gained.isEmpty());
        CompanionTalismanComparison empty = compare(inv, 3, 3);
        assertEquals(Status.AVAILABLE, empty.status);
        assertTrue(empty.shared.isEmpty() && empty.lost.isEmpty() && empty.gained.isEmpty());
        assertEquals(Arrays.asList(1, 8, 8), compare(inv, 3, 1).gained);
    }

    @Test public void comparisonDoesNotInventCategoryForUnknownShapeCode() throws Exception {
        CompanionTalismanComparison c = compare(inventory(item(1, 15, 0, 0, 0),
                item(2, 2, 100, 0, 0)), 1, 2);
        assertEquals(Status.AVAILABLE, c.status);
        assertEquals(ShapeRelation.UNKNOWN, c.shapeRelation);
        assertEquals(15, c.first.shape);
        assertEquals(Collections.singletonList(100), c.gained);
    }

    @Test public void unreadableMissingOrInvalidIsNeverATrustworthyEmptyComparison() throws Exception {
        assertEquals(Status.UNAVAILABLE, compare(null, 1, 2).status);
        assertEquals(Status.UNAVAILABLE, compare(CompanionTalismanInventory.fromJournal(
                new JSONObject()), 1, 2).status);
        assertEquals(Status.INVALID, compare(inventory(item(1, 1, 0, 0)), 1, 2).status);
        assertEquals(Status.INVALID, compare(inventory(item(1, 1, 0, 256, 0)), 1, 2).status);
        assertEquals(Status.ITEM_MISSING, compare(inventory(), 1, 2).status);
        assertEquals(Status.ITEM_MISSING, compare(inventory(item(1, 1, 0, 0, 0)), 1, 2).status);
        assertEquals(Status.INVALID, compare(inventory(), -1, 1000).status);
    }
}
