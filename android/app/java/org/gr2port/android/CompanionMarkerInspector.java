// SPDX-FileCopyrightText: 2026 GR2port contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.graphics.RectF;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A read-only, bounded description of one rendered map projection. Never feeds waypoint actions. */
final class CompanionMarkerInspector {
    static final int MAX_ROWS = 12, MAX_INPUT = 128;
    final ArrayList<String> rows = new ArrayList<>();
    int visible;
    boolean ambiguous, truncated;

    static CompanionMarkerInspector read(String json, long now, RectF frame, int width, int height,
                                         float cropTop) {
        if (json == null || json.length() > 32768 || frame == null ||
                !Float.isFinite(frame.width()) || !Float.isFinite(frame.height()) ||
                !Float.isFinite(cropTop) || frame.isEmpty() || width <= 0 || height <= 0) return null;
        RectF clip = new RectF(frame);
        if (!clip.intersect(0, Math.max(0, cropTop), width, height)) return null;
        try {
            JSONObject input = new JSONObject(json);
            if (!CompanionUiState.freshFrame(input.getLong("producedAt"), now,
                    CompanionUiState.MAP_INPUT_MS)) return null;
            CompanionMarkerInspector snapshot = new CompanionMarkerInspector();
            snapshot.ambiguous = input.getBoolean("ambiguous");
            snapshot.truncated = input.getBoolean("truncated");
            JSONArray entries = input.getJSONArray("entries");
            if (entries.length() > MAX_INPUT) return null;
            for (int i = 0; i < entries.length(); i++) {
                JSONArray e = entries.getJSONArray(i);
                if (e.length() != 4) return null;
                for (int w = 0; w < 2; w++) {
                    Object raw = e.get(w);
                    if (!(raw instanceof Integer || raw instanceof Long)) return null;
                    long id = e.getLong(w);
                    if (id < 0 || id > 0xffffffffL) return null;
                }
                double nx = e.getDouble(2), ny = e.getDouble(3);
                if (!Double.isFinite(nx) || !Double.isFinite(ny)) return null;
                // Matches the map's touch inverse: both axes use the full bitmap's mapped WIDTH.
                double x = frame.centerX() + nx * frame.width(), y = frame.centerY() + ny * frame.width();
                if (x < clip.left || x >= clip.right || y < clip.top || y >= clip.bottom) continue;
                snapshot.visible++;
                if (snapshot.rows.size() >= MAX_ROWS) continue;
                String[] vertical = {"upper", "middle", "lower"}, horizontal = {"left", "center", "right"};
                int col = Math.min(2, (int) (3 * (x - clip.left) / clip.width()));
                int row = Math.min(2, (int) (3 * (y - clip.top) / clip.height()));
                snapshot.rows.add("Marker " + snapshot.visible + ": " + vertical[row] + " " + horizontal[col]);
            }
            return snapshot;
        } catch (JSONException malformed) { return null; }
    }

    String summary() {
        boolean partial = ambiguous || truncated;
        String count = visible == 0 ? (partial ? "No confirmed markers in view." : "No markers in view.")
                : (partial ? "At least " : "") + visible +
                        (visible == 1 ? " marker in view." : " markers in view.");
        if (visible > rows.size()) count += " Showing the first " + rows.size() + ".";
        if (ambiguous) count += " Some markers could not be identified reliably.";
        if (truncated) count += " The game's marker list is incomplete.";
        return count;
    }
}
