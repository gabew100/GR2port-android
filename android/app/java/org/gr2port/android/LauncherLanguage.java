// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.LocaleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.icu.util.ULocale;
import android.os.Bundle;
import android.os.LocaleList;
import java.util.Locale;
import java.util.Set;

public final class LauncherLanguage extends DialogFragment {
    private static final String FOLLOW_ANDROID = "";
    private static final int ENGLISH_US = 1;
    private static final Set<String> LATIN_AMERICAN_SPANISH_REGIONS = Set.of(
            "419", "AR", "BO", "CL", "CO", "CR", "CU", "DO", "EC", "GT", "HN", "MX", "NI",
            "PA", "PE", "PR", "PY", "SV", "US", "UY", "VE");

    private static final class Language {
        final int id;
        final String tag;
        final String name;

        Language(int id, String tag, String name) {
            this.id = id;
            this.tag = tag;
            this.name = name;
        }
    }

    private static final Language[] LANGUAGES = {
        new Language(0, "ja", "日本語"),
        new Language(ENGLISH_US, "en-US", "English (United States)"),
        new Language(18, "en-GB", "English (United Kingdom)"),
        new Language(2, "fr-FR", "Français (France)"),
        new Language(22, "fr-CA", "Français (Canada)"),
        new Language(3, "es-ES", "Español (España)"),
        new Language(20, "es-419", "Español (Latinoamérica)"),
        new Language(4, "de", "Deutsch"),
        new Language(5, "it", "Italiano"),
        new Language(6, "nl", "Nederlands"),
        new Language(7, "pt-PT", "Português (Portugal)"),
        new Language(17, "pt-BR", "Português (Brasil)"),
        new Language(8, "ru", "Русский"),
        new Language(9, "ko", "한국어"),
        new Language(10, "zh-Hant", "中文 (繁體)"),
        new Language(11, "zh-Hans", "中文 (简体)"),
        new Language(12, "fi", "Suomi"),
        new Language(13, "sv", "Svenska"),
        new Language(14, "da", "Dansk"),
        new Language(15, "no", "Norsk"),
        new Language(16, "pl", "Polski"),
        new Language(19, "tr", "Türkçe"),
        new Language(21, "ar", "العربية"),
        new Language(23, "cs", "Čeština"),
        new Language(24, "hu", "Magyar"),
        new Language(25, "el", "Ελληνικά"),
        new Language(26, "ro", "Română"),
        new Language(27, "th", "ไทย"),
        new Language(28, "vi", "Tiếng Việt"),
        new Language(29, "id", "Bahasa Indonesia"),
        new Language(30, "uk", "Українська"),
    };

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("language", Context.MODE_PRIVATE);
    }

    private static String consoleTag(Locale locale) {
        String region = locale.getCountry();
        switch (locale.getLanguage()) {
            case "en": return region.equals("GB") ? "en-GB" : "en-US";
            case "fr": return region.equals("CA") ? "fr-CA" : "fr-FR";
            case "es": return LATIN_AMERICAN_SPANISH_REGIONS.contains(region) ? "es-419" : "es-ES";
            case "pt": return region.equals("BR") || region.isEmpty() ? "pt-BR" : "pt-PT";
            case "zh": return ULocale.addLikelySubtags(ULocale.forLocale(locale)).getScript()
                    .equals("Hant") ? "zh-Hant" : "zh-Hans";
            case "nb":
            case "nn": return "no";
            case "in": return "id";
            default: return locale.getLanguage();
        }
    }

    private static int option(String tag) {
        for (int i = 0; i < LANGUAGES.length; i++) {
            if (LANGUAGES[i].tag.equals(tag)) return i + 1;
        }
        return 0;
    }

    static int gameLanguage(Context context) {
        int selected = option(preferences(context).getString("selection", FOLLOW_ANDROID));
        if (selected != 0) return LANGUAGES[selected - 1].id;

        LocaleList locales = context.getSystemService(LocaleManager.class).getSystemLocales();
        for (int i = 0; i < locales.size(); i++) {
            int match = option(consoleTag(locales.get(i)));
            if (match != 0) return LANGUAGES[match - 1].id;
        }
        return ENGLISH_US;
    }

    @Override public Dialog onCreateDialog(Bundle saved) {
        SharedPreferences preferences = preferences(getActivity());
        String[] labels = new String[LANGUAGES.length + 1];
        labels[0] = "Use Android language";
        for (int i = 0; i < LANGUAGES.length; i++) labels[i + 1] = LANGUAGES[i].name;

        return new AlertDialog.Builder(getActivity())
                .setTitle("System Language")
                .setSingleChoiceItems(labels, option(preferences.getString("selection", FOLLOW_ANDROID)),
                        (dialog, which) -> {
                            String tag = which == 0 ? FOLLOW_ANDROID : LANGUAGES[which - 1].tag;
                            preferences.edit().putString("selection", tag).apply();
                            dismiss();
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }
}
