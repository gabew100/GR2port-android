// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import java.text.BreakIterator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only search over this live journal sample. The text dictionary is never enumerable here. */
final class CompanionMissionSearch {
    interface Titles { String exactTitle(String observedId); }
    static final class Row {
        final String id, title;
        final boolean current, ready, selected;
        Row(String id, String title, boolean current, boolean ready, boolean selected) {
            this.id = id;
            this.title = title;
            this.current = current;
            this.ready = ready;
            this.selected = selected;
        }
    }
    static final class Results {
        final ArrayList<Row> rows = new ArrayList<>();
        final TreeSet<String> next = new TreeSet<>();
        boolean readyKnown;
    }

    private CompanionMissionSearch() {}

    static Results find(boolean live, JSONObject sample, long confirmedRevision,
                        String confirmedSelection, Titles titles, String query) {
        Results out = new Results();
        if (!live || sample == null) return out;
        String current = CompanionUiState.journalMissionId(string(sample.opt("CurrentMissionName")));
        // Neither a previous selection nor an older sample may stand in for a live observation.
        Object revision = sample.opt("waypointRevision");
        boolean sameRevision = confirmedRevision == 0 ? !sample.has("waypointRevision") :
                (revision instanceof Long || revision instanceof Integer) &&
                ((Number)revision).longValue() == confirmedRevision;
        String selected = CompanionUiState.canonicalMissionId(string(sample.opt("selectedMission")));
        if (!sameRevision || !selected.equals(confirmedSelection)) selected = "";
        LinkedHashSet<String> ready = new LinkedHashSet<>();
        JSONArray array = sample.optJSONArray("availableMissions");
        out.readyKnown = array != null;
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String id = CompanionUiState.canonicalMissionId(string(array.opt(i)));
                if (id.isEmpty()) {
                    ready.clear(); // A malformed list is not a verified scan.
                    out.readyKnown = false;
                    break;
                }
                ready.add(id);
            }
        }
        LinkedHashSet<String> allowed = new LinkedHashSet<>();
        allowed.add(current);
        allowed.add(selected);
        allowed.addAll(ready);
        allowed.remove("");
        String prefix = fold(query == null ? "" : query.trim());
        BreakIterator words = BreakIterator.getWordInstance(Locale.getDefault());
        BreakIterator chars = BreakIterator.getCharacterInstance(Locale.ROOT);
        for (String id : allowed) {
            String title = string(titles.exactTitle(id)).trim();
            boolean match = matchWord(id, prefix, out.next, chars);
            // Split on word boundaries without stripping the writing system from the actual title.
            String normalized = fold(title).replace('\'', ' ').replace('’', ' ');
            words.setText(normalized);
            int end;
            for (int start = words.first(); (end = words.next()) != BreakIterator.DONE; start = end) {
                if (Character.isLetterOrDigit(normalized.codePointAt(start)))
                    match |= matchWord(normalized.substring(start, end), prefix, out.next, chars);
            }
            if (match) out.rows.add(new Row(id, title, id.equals(current), ready.contains(id), id.equals(selected)));
        }
        return out;
    }

    private static String string(Object value) { return value instanceof String ? (String)value : ""; }

    // Accent folding for Latin names. Leave marks on e.g. Arabic, Indic and Japanese text intact.
    private static String fold(String value) {
        String nfd = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder();
        boolean latin = false;
        for (int i = 0; i < nfd.length();) {
            int cp = nfd.codePointAt(i);
            i += Character.charCount(cp);
            int type = Character.getType(cp);
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK ||
                    type == Character.ENCLOSING_MARK) {
                if (latin) continue;
            } else {
                latin = Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN;
            }
            out.appendCodePoint(cp);
        }
        return Normalizer.normalize(out, Normalizer.Form.NFC);
    }

    private static boolean matchWord(String word, String prefix, TreeSet<String> next, BreakIterator chars) {
        if (!word.startsWith(prefix)) return false;
        if (prefix.length() < word.length()) {
            chars.setText(word);
            next.add(word.substring(prefix.length(), chars.following(prefix.length())));
        }
        return true;
    }
}
