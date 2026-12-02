// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

public final class LauncherPrompts extends DialogFragment {
    private static final String[] LAYOUTS = {"playstation", "switch", "xbox"};
    private static final String[] LABELS = {"PlayStation", "Switch", "Xbox"};
    private static final int DEFAULT_SELECTION = 2;

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("controls", Context.MODE_PRIVATE);
    }

    private static int selected(Context context) {
        String layout = preferences(context).getString("prompts", null);
        for (int i = 0; i < LAYOUTS.length; ++i) {
            if (LAYOUTS[i].equals(layout)) return i;
        }
        return DEFAULT_SELECTION;
    }

    static String gameLayout(Context context) {
        return LAYOUTS[selected(context)];
    }

    @Override public Dialog onCreateDialog(Bundle saved) {
        SharedPreferences preferences = preferences(getActivity());
        return new AlertDialog.Builder(getActivity())
                .setTitle("Button Prompts")
                .setSingleChoiceItems(LABELS, selected(getActivity()), (dialog, which) -> {
                    preferences.edit().putString("prompts", LAYOUTS[which]).apply();
                    dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }
}
