// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class LauncherCheats extends DialogFragment {
    private static final String EDITS = "edits";

    private Bundle edits = new Bundle();
    private TextView status;
    private boolean loaded;

    private static native String cheatSettings(String path, String edits);

    @Override
    public Dialog onCreateDialog(Bundle saved) {
        Activity activity = getActivity();
        if (saved != null && saved.getBundle(EDITS) != null) {
            edits = saved.getBundle(EDITS);
        }
        JSONArray rows = query(Bundle.EMPTY);
        loaded = rows != null;

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(activity, 24);
        content.setPadding(padding, dp(activity, 12), padding, dp(activity, 8));

        status = new TextView(activity);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText(loaded ? "Changes apply the next time you launch the game."
                              : "Cheat settings could not be read.");
        content.addView(status);
        if (loaded) {
            for (int index = 0; index < rows.length(); ++index) {
                addCheat(content, rows.optJSONObject(index));
            }
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        return new AlertDialog.Builder(activity)
                .setTitle("Cheats")
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Save", null)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        Button save = ((AlertDialog) getDialog()).getButton(DialogInterface.BUTTON_POSITIVE);
        save.setEnabled(loaded);
        save.setOnClickListener(view -> {
            if (edits.isEmpty() || query(edits) != null) {
                dismiss();
            } else {
                status.setText("Cheat settings could not be saved.");
            }
        });
    }

    @Override
    public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBundle(EDITS, edits);
    }

    private JSONArray query(Bundle changes) {
        try {
            System.loadLibrary("gr2port");
            File config = new File(getActivity().getFilesDir(), "GR2port/config.json");
            JSONObject values = new JSONObject();
            for (String name : changes.keySet()) {
                values.put(name, changes.getBoolean(name));
            }
            String result = cheatSettings(config.getAbsolutePath(), values.toString());
            return result == null ? null : new JSONArray(result);
        } catch (JSONException | UnsatisfiedLinkError error) {
            return null;
        }
    }

    private void addCheat(LinearLayout content, JSONObject row) {
        String name = row.optString("name");
        boolean enabled = row.optBoolean("enabled");
        Context context = content.getContext();
        Switch toggle = new Switch(context);
        toggle.setText(row.optString("label"));
        toggle.setChecked(edits.getBoolean(name, enabled));
        toggle.setMinHeight(dp(context, 48));
        toggle.setSwitchPadding(dp(context, 12));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (checked == enabled) {
                edits.remove(name);
            } else {
                edits.putBoolean(name, checked);
            }
        });
        content.addView(toggle, new LinearLayout.LayoutParams(-1, -2));

        String note = row.optString("note");
        if (!note.isEmpty()) {
            TextView description = new TextView(context);
            description.setText(note);
            description.setPadding(0, 0, 0, dp(context, 8));
            content.addView(description);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
