// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.database.Cursor;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class SetupActivity extends Activity {
    private static final String GAME_TITLE = "Gravity Rush 2";
    private static final String PLAY_ACTION = "org.gr2port.android.PLAY";
    private static final String PLAY_SHORTCUT = "play-gravity-rush-2";
    private static final int PICK_BASE = 1;
    private static final int PICK_UPDATE = 2;
    private static final int EXPORT_SAVES = 3;
    private static final int IMPORT_SAVES = 4;
    private static final int EXPORT_PREVIOUS = 5;
    private static final ExecutorService SAVE_WORKER = Executors.newSingleThreadExecutor();
    private static boolean saveBusy;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static GameImport activeImport;

    private Uri base;
    private Uri update;
    private String baseName;
    private String updateName;
    private Button baseButton;
    private Button updateButton;
    private Button installButton;
    private Button cancelButton;
    private ProgressBar progress;
    private TextView baseFile;
    private TextView updateFile;
    private TextView status;
    private SaveTransfer.Pending pendingSave;

    static String checkImport(File folder) {
        System.loadLibrary("gr2port");
        return validateImport(folder.getAbsolutePath());
    }

    private static native String validateImport(String path);

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        refreshPinnedShortcut();
        if (saved != null) {
            base = saved.getParcelable("base", Uri.class);
            update = saved.getParcelable("update", Uri.class);
            baseName = saved.getString("baseName");
            updateName = saved.getString("updateName");
        }
        File files = getFilesDir();
        if (new File(files, "renderer-smoke").isFile() || new File(files, "audio-smoke").isFile()) {
            play();
        } else if (activeImport == null && GameImport.canLaunch(this)) {
            if (saved == null && PLAY_ACTION.equals(getIntent().getAction())) {
                showReady();
                play();
            } else {
                showReady();
            }
        } else {
            showSetup();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        out.putParcelable("base", base);
        out.putParcelable("update", update);
        out.putString("baseName", baseName);
        out.putString("updateName", updateName);
        super.onSaveInstanceState(out);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (status != null) refresh();
    }

    @Override
    protected void onStop() {
        MAIN.removeCallbacksAndMessages(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (pendingSave != null) discardPending(pendingSave);
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout showPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setGravity(Gravity.CENTER_HORIZONTAL);
        frame.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroll.addView(frame);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int available = Math.max(1, getResources().getConfiguration().screenWidthDp - 48);
        frame.addView(content, new LinearLayout.LayoutParams(dp(Math.min(available, 520)), -2));

        TextView title = text(content, GAME_TITLE, 32, 0);
        title.setAccessibilityHeading(true);
        setContentView(scroll);
        return content;
    }

    private void showReady() {
        status = null;
        LinearLayout content = showPage();
        Button playButton = button(content, "Play", 24, this::play);
        button(content, "Graphics Settings", 8, this::showGraphics);
        button(content, "System Language", 8, this::showLanguage);
        button(content, "Button Prompts", 8, this::showPrompts);
        button(content, "Save Data", 8, this::showSaves);
        ShortcutManager shortcuts = getSystemService(ShortcutManager.class);
        if (shortcuts != null && shortcuts.isRequestPinShortcutSupported()) {
            button(content, "Add Play shortcut to home screen", 8, () -> pinPlayShortcut(shortcuts));
        }
        playButton.requestFocus();
    }

    private void showSetup() {
        LinearLayout content = showPage();
        text(content, "Choose your base game and matching 1.11 update FPKGs. GR2port will extract both into app storage.", 16, 8);

        baseButton = button(content, "Choose base game PKG", 20, () -> pick(PICK_BASE));
        baseFile = text(content, "", 14, 2);
        updateButton = button(content, "Choose 1.11 update PKG", 12, () -> pick(PICK_UPDATE));
        updateFile = text(content, "", 14, 2);
        installButton = button(content, "Install game", 20, this::install);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setContentDescription("Import progress");
        progress.setMax(1000);
        content.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        cancelButton = button(content, "Cancel import", 8, this::cancel);
        status = text(content, "", 16, 12);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        button(content, "Graphics Settings", 16, this::showGraphics);
        button(content, "System Language", 8, this::showLanguage);
        button(content, "Save Data", 8, this::showSaves);
        baseButton.requestFocus();
    }

    private void showLanguage() {
        if (getFragmentManager().findFragmentByTag("language") == null) {
            new LauncherLanguage().show(getFragmentManager(), "language");
        }
    }

    private void showGraphics() {
        if (getFragmentManager().findFragmentByTag("graphics") == null) {
            new LauncherGraphics().show(getFragmentManager(), "graphics");
        }
    }

    private void showPrompts() {
        if (getFragmentManager().findFragmentByTag("prompts") == null) {
            new LauncherPrompts().show(getFragmentManager(), "prompts");
        }
    }

    private void refreshPinnedShortcut() {
        ShortcutManager shortcuts = getSystemService(ShortcutManager.class);
        if (shortcuts == null) return;
        for (ShortcutInfo pinned : shortcuts.getPinnedShortcuts()) {
            if (PLAY_SHORTCUT.equals(pinned.getId()) && !TextUtils.equals(GAME_TITLE, pinned.getShortLabel())) {
                shortcuts.updateShortcuts(List.of(new ShortcutInfo.Builder(this, PLAY_SHORTCUT)
                        .setShortLabel(GAME_TITLE).build()));
                return;
            }
        }
    }

    private void pinPlayShortcut(ShortcutManager shortcuts) {
        int icon = getApplicationInfo().icon;
        ShortcutInfo.Builder shortcut = new ShortcutInfo.Builder(this, PLAY_SHORTCUT)
                .setShortLabel(GAME_TITLE)
                .setIntent(new Intent(PLAY_ACTION, null, this, SetupActivity.class));
        if (icon != 0) shortcut.setIcon(Icon.createWithResource(this, icon));
        if (!shortcuts.requestPinShortcut(shortcut.build(), null)) {
            Toast.makeText(this, "The launcher could not add the Play shortcut.", Toast.LENGTH_SHORT).show();
        }
    }

    private TextView text(LinearLayout parent, String label, int size, int top) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setText(label);
        add(parent, view, top);
        return view;
    }

    private Button button(LinearLayout parent, String label, int top, Runnable action) {
        Button view = new Button(this);
        view.setAllCaps(false);
        view.setText(label);
        view.setMinHeight(dp(48));
        view.setOnClickListener(v -> action.run());
        add(parent, view, top);
        return view;
    }

    private void add(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    private void pick(int request) {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(picker, request);
        } catch (ActivityNotFoundException error) {
            status.setText("Android’s file picker is unavailable.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri chosen = data.getData();
        if (request == EXPORT_SAVES || request == IMPORT_SAVES || request == EXPORT_PREVIOUS) {
            handleSaveResult(request, chosen);
            return;
        }
        if (status == null || (request != PICK_BASE && request != PICK_UPDATE)) return;
        if (request == PICK_BASE) {
            base = chosen;
            baseName = fileName(chosen);
        } else if (request == PICK_UPDATE) {
            update = chosen;
            updateName = fileName(chosen);
        }
        status.setText("");
        refresh();
    }

    private String fileName(Uri file) {
        try (Cursor cursor = getContentResolver().query(file,
                new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        } catch (RuntimeException ignored) {
        }
        return "Package selected";
    }

    private void install() {
        if (saveBusy || activeImport != null || base == null || update == null) return;
        if (base.equals(update)) {
            status.setText("Choose two different files for the base game and its update.");
            return;
        }
        activeImport = new GameImport(getApplicationContext(), base, update);
        activeImport.start();
        refresh();
        cancelButton.requestFocus();
    }

    private void cancel() {
        if (activeImport != null) activeImport.cancel();
    }

    private void refresh() {
        MAIN.removeCallbacksAndMessages(this);
        GameImport job = activeImport;
        boolean running = job != null && !job.finished;
        baseFile.setText(baseName);
        baseFile.setVisibility(base == null ? View.GONE : View.VISIBLE);
        updateFile.setText(updateName);
        updateFile.setVisibility(update == null ? View.GONE : View.VISIBLE);
        baseButton.setEnabled(!running);
        updateButton.setEnabled(!running);
        installButton.setEnabled(!running && base != null && update != null);
        cancelButton.setVisibility(running ? View.VISIBLE : View.GONE);
        progress.setVisibility(running ? View.VISIBLE : View.GONE);
        if (running) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (job == null) return;
        if (!TextUtils.equals(status.getText(), job.message)) status.setText(job.message);
        if (running) {
            int value = job.progress;
            progress.setIndeterminate(value < 0);
            if (value >= 0) progress.setProgress(value);
            MAIN.postAtTime(this::refresh, this, SystemClock.uptimeMillis() + 200);
        } else {
            activeImport = null;
            if (job.success) showReady();
        }
    }

    private void showSaves() {
        if (!savesAvailable()) return;
        new AlertDialog.Builder(this)
                .setTitle("Save Data")
                .setItems(new String[] {"Export Saves", "Import Save ZIP", "Export Previous Saves"},
                        (dialog, which) -> pickSave(which == 0 ? EXPORT_SAVES
                                : which == 1 ? IMPORT_SAVES : EXPORT_PREVIOUS))
                .setNegativeButton("Close", null).show();
    }

    private boolean savesAvailable() {
        if (GameActivity.isActive() || saveBusy || activeImport != null) {
            saveMessage("Close the game and wait for any active transfer to finish.");
            return false;
        }
        return true;
    }

    private void pickSave(int request) {
        if (!savesAvailable()) return;
        boolean importing = request == IMPORT_SAVES;
        Intent picker = new Intent(importing ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(importing ? "*/*" : "application/zip");
        if (!importing) picker.putExtra(Intent.EXTRA_TITLE,
                request == EXPORT_PREVIOUS ? "GR2port-previous-saves.zip" : "GR2port-saves.zip");
        try {
            startActivityForResult(picker, request);
        } catch (ActivityNotFoundException error) {
            saveMessage("Android's file picker is unavailable.");
        }
    }

    private void handleSaveResult(int request, Uri chosen) {
        if (!"content".equals(chosen.getScheme()) || !savesAvailable()) return;
        Path root = SaveTransfer.root(getFilesDir().toPath());
        if (request == IMPORT_SAVES) {
            startSaveJob(() -> {
                SaveTransfer.recover(root);
                try (InputStream input = getContentResolver().openInputStream(chosen)) {
                    if (input == null) throw new IOException("Android could not open the selected ZIP.");
                    return SaveTransfer.inspect(getCacheDir().toPath(), input);
                }
            }, pending -> confirmImport(root, pending));
        } else {
            startSaveJob(() -> {
                SaveTransfer.recover(root);
                Path source = request == EXPORT_PREVIOUS ? SaveTransfer.previous(root) : root;
                // Validate and build the ZIP before opening the user-selected destination.
                Path zip = Files.createTempFile(getCacheDir().toPath(), "gr2-export-", ".zip");
                try {
                    try (OutputStream output = Files.newOutputStream(zip)) {
                        SaveTransfer.exportZip(source, output);
                    }
                    try (OutputStream output = getContentResolver().openOutputStream(chosen, "wt")) {
                        if (output == null) throw new IOException("Android could not open the export destination.");
                        Files.copy(zip, output);
                    }
                } finally {
                    Files.deleteIfExists(zip);
                }
                return "Saves exported.";
            }, this::saveMessage);
        }
    }

    private void confirmImport(Path root, SaveTransfer.Pending pending) {
        if (isFinishing() || isDestroyed() || !savesAvailable()) {
            discardPending(pending);
            return;
        }
        if (pendingSave != null) discardPending(pendingSave);
        pendingSave = pending;
        int count = pending.slots.size();
        int conflicts = SaveTransfer.conflicts(root, pending);
        String titles = pending.slots.stream().map(slot -> slot.title).distinct()
                .collect(java.util.stream.Collectors.joining(", "));
        String message = count + (count == 1 ? " slot" : " slots") + " for " + titles + ". "
                + (conflicts == 0 ? "Existing slots will be kept."
                        : conflicts + (conflicts == 1 ? " existing slot will" : " existing slots will")
                                + " be replaced. Export Previous Saves can retrieve the backup.");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(conflicts == 0 ? "Import saves?" : "Replace existing saves?")
                .setMessage(message)
                .setNegativeButton("Cancel", (d, which) -> discardPending(pending))
                .setPositiveButton(conflicts == 0 ? "Import" : "Back up and replace", (d, which) -> {
                    pendingSave = null;
                    if (!savesAvailable()) {
                        discardPending(pending);
                        return;
                    }
                    startSaveJob(() -> {
                        try (SaveTransfer.Pending source = pending) {
                            SaveTransfer.commit(root, source, conflicts != 0);
                        }
                        return "Saves imported. Open the game and choose Load.";
                    }, this::saveMessage);
                }).create();
        dialog.setOnCancelListener(d -> discardPending(pending));
        dialog.show();
    }

    private void discardPending(SaveTransfer.Pending pending) {
        if (pendingSave == pending) pendingSave = null;
        SAVE_WORKER.execute(() -> {
            try {
                pending.close();
            } catch (IOException error) {
                android.util.Log.w("GR2portSaves", "Could not clean up staged saves", error);
            }
        });
    }

    private <T> void startSaveJob(Callable<T> job, Consumer<T> done) {
        saveBusy = true;
        saveMessage("Working with saves...");
        SAVE_WORKER.execute(() -> {
            try {
                T result = job.call();
                MAIN.post(() -> {
                    saveBusy = false;
                    if (!isFinishing() && !isDestroyed()) {
                        done.accept(result);
                    } else if (result instanceof SaveTransfer.Pending) {
                        discardPending((SaveTransfer.Pending) result);
                    }
                });
            } catch (Exception error) {
                android.util.Log.w("GR2portSaves", "Save transfer failed", error);
                MAIN.post(() -> {
                    saveBusy = false;
                    if (!isFinishing() && !isDestroyed()) {
                        String reason = error.getClass() == IOException.class ? error.getMessage() : null;
                        saveMessage(reason == null ? "Could not transfer saves. Check the ZIP and free space." : reason);
                    }
                });
            }
        });
    }

    private void saveMessage(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void play() {
        if (saveBusy) {
            saveMessage("Wait for the save transfer to finish.");
            return;
        }
        if (!GameActivity.isActive()) {
            try {
                SaveTransfer.recover(SaveTransfer.root(getFilesDir().toPath()));
            } catch (IOException error) {
                saveMessage("Could not recover your saves. The game was not started.");
                return;
            }
        }
        startActivity(new Intent(this, GameActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
