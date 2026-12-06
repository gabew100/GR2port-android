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

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class CompanionTalismanInventoryTest {
    private static JSONObject item(int slot, int shape, int first, int second) throws JSONException {
        return new JSONObject().put("slot", slot).put("shape", shape).put("color", 3)
                .put("nameId", 16).put("skills", new JSONArray().put(first).put(second).put(0))
                .put("protected", false).put("equipped", false);
    }

    private static JSONObject sample(JSONArray rows, JSONArray equipped) throws JSONException {
        return new JSONObject().put("talismans", rows).put("equipped", equipped);
    }

    private static CompanionTalismanInventory read(JSONObject json) {
        return CompanionTalismanInventory.fromJournal(json);
    }

    @Test public void distinguishesMissingMalformedAndAuthoritativeEmpty() throws Exception {
        assertEquals(CompanionTalismanInventory.Status.UNAVAILABLE, read(null).status);
        assertEquals(CompanionTalismanInventory.Status.UNAVAILABLE, read(new JSONObject()).status);
        assertEquals(CompanionTalismanInventory.Status.UNAVAILABLE,
                read(new JSONObject().put("talismans", JSONObject.NULL)).status);
        assertEquals(CompanionTalismanInventory.Status.INVALID,
                read(new JSONObject().put("talismans", "not a list")).status);
        CompanionTalismanInventory empty = read(sample(new JSONArray(), null));
        assertEquals(CompanionTalismanInventory.Status.AVAILABLE, empty.status);
        assertTrue(empty.items.isEmpty());
    }

    @Test public void respectsFullAndSparseSlotsAndUsesExactSkillIds() throws Exception {
        JSONArray full = new JSONArray();
        for (int slot = 999; slot > 0; slot--) full.put(item(slot, 2, 5, 0));
        CompanionTalismanInventory all = read(sample(full, new JSONArray().put(0).put(0).put(0)));
        assertEquals(999, all.items.size());
        for (int i = 0; i < 999; i++) assertEquals(i + 1, all.items.get(i).slot);
        CompanionTalismanInventory sparse = read(sample(new JSONArray()
                .put(item(999, 14, 102, 102).put("color", 7)).put(item(4, 1, 10, 20)), null));
        assertEquals(4, sparse.items.get(0).slot);
        assertEquals(999, sparse.filter(14, 102).get(0).slot);
        assertEquals(Arrays.asList(102, 102), sparse.items.get(1).skills);
        assertFalse(sparse.items.get(1).hasKnownShape());
        assertEquals(CompanionTalismanInventory.UNKNOWN, sparse.items.get(1).color);
        assertTrue(sparse.filter(2, 10).isEmpty());
        assertTrue(sparse.filter(0, 1).isEmpty());
        assertEquals(1, sparse.filter(0, 20).size());
        assertEquals(2, sparse.filter(0, 0).size());
        assertTrue(sparse.filter(-1, 0).isEmpty());
        assertTrue(sparse.filter(0, 256).isEmpty());
    }

    @Test public void equippedUsesSocketEvidenceNotConvenienceFlag() throws Exception {
        JSONArray rows = new JSONArray().put(item(17, 1, 1, 0))
                .put(item(42, 2, 2, 0).put("equipped", true));
        CompanionTalismanInventory partial = read(sample(rows, new JSONArray().put(17).put(-1).put(0)));
        assertEquals(CompanionTalismanInventory.Worn.EQUIPPED, partial.items.get(0).worn);
        assertEquals(0, partial.items.get(0).socket);
        assertEquals(CompanionTalismanInventory.Worn.UNKNOWN, partial.items.get(1).worn);
        for (JSONArray bad : Arrays.asList(null, new JSONArray().put(0),
                new JSONArray().put(17).put(17).put(0))) {
            assertEquals(CompanionTalismanInventory.Worn.UNKNOWN,
                    read(sample(rows, bad)).items.get(1).worn);
        }
        CompanionTalismanInventory known = read(sample(rows, new JSONArray().put(17).put(0).put(0)));
        assertEquals(CompanionTalismanInventory.Worn.NOT_EQUIPPED, known.items.get(1).worn);
    }

    @Test public void damagedSnapshotsDoNotReportACrediblePartialList() throws Exception {
        JSONObject first = item(1, 1, 4, 0);
        for (Object bad : Arrays.asList(first, item(1000, 1, 0, 0), item(0, 1, 0, 0),
                item(2, 0, 0, 0), item(2, 1, 256, 0), item(2, 1, 0, 0).put("slot", "2"),
                item(2, 1, 0, 0).put("slot", 4294967298L),
                item(2, 1, 0, 0).put("skills", new JSONArray().put(1).put(2).put(3).put(4)),
                "bad")) {
            CompanionTalismanInventory rejected = read(sample(new JSONArray().put(first).put(bad), null));
            assertEquals(CompanionTalismanInventory.Status.INVALID, rejected.status);
            assertTrue(rejected.items.isEmpty());
        }
        JSONArray oversize = new JSONArray();
        for (int i = 0; i < 1000; i++) oversize.put(first);
        assertEquals(CompanionTalismanInventory.Status.INVALID, read(sample(oversize, null)).status);
    }

    @Test public void selectionIdentityIgnoresMutableFlagsButRejectsSlotReuse() throws Exception {
        JSONObject row = item(12, 2, 0, 255);
        JSONArray rows = new JSONArray().put(row);
        long fingerprint = read(sample(rows, null)).items.get(0).fingerprint;
        row.put("protected", true).put("color", 0).put("nameId", 0);
        assertEquals(fingerprint,
                read(sample(rows, new JSONArray().put(0).put(12).put(0))).items.get(0).fingerprint);
        row.put("skills", new JSONArray().put(255).put(0).put(0));
        assertNotEquals(fingerprint, read(sample(rows, null)).items.get(0).fingerprint);
        row.put("shape", 3).put("skills", new JSONArray().put(0).put(255).put(0));
        assertNotEquals(fingerprint, read(sample(rows, null)).items.get(0).fingerprint);
        row.put("slot", 13).put("shape", 2);
        assertNotEquals(fingerprint, read(sample(rows, null)).items.get(0).fingerprint);
    }
}
