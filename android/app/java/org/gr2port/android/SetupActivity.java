// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
    private static final int PAPER = 0xfffff5dc;
    private static final int MUTED = 0xffbfc6d9;
    private static final int PANEL = 0xff232a3d;
    private static final int LINE = 0xff535d75;
    private static final String GAME_TITLE = "Gravity Rush 2";
    private static final String PLAY_ACTION = "org.gr2port.android.PLAY";
    private static final String PLAY_SHORTCUT = "play-gravity-rush-2";
    private static final int PICK_BASE = 1;
    private static final int PICK_UPDATE = 2;
    private static final int EXPORT_SAVES = 3;
    private static final int IMPORT_SAVES = 4;
    private static final int EXPORT_PREVIOUS = 5;
    private static final ExecutorService SAVE_WORKER = Executors.newSingleThreadExecutor();
    private static final ExecutorService LOG_WORKER = Executors.newSingleThreadExecutor();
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
    private Bitmap splash;
    private Bitmap logo;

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

    private boolean compactLandscape() {
        Configuration screen = getResources().getConfiguration();
        return screen.screenWidthDp >= 600 && screen.screenHeightDp < 400;
    }

    private LinearLayout showPage(boolean setup) {
        Configuration screen = getResources().getConfiguration();
        int width = screen.screenWidthDp;
        boolean landscape = width >= 600 && width > screen.screenHeightDp;
        boolean compact = !setup && compactLandscape();
        int artHeight = Math.max(200, Math.min(400, screen.screenHeightDp * (setup ? 36 : 46) / 100));
        if (splash == null) splash = LauncherArtwork.load(this, "splash.jpg");
        if (logo == null) logo = LauncherArtwork.load(this, "logo.png");

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(new LauncherArtwork(splash, landscape, dp(artHeight)));
        scroll.addView(frame);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int contentWidth = landscape ? Math.min(width * 35 / 100, 390)
                : Math.min(Math.max(1, width - 40), 420);
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(dp(contentWidth), -2,
                landscape ? Gravity.START | Gravity.CENTER_VERTICAL
                          : Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        position.setMarginStart(landscape ? dp(width * 6 / 100) : 0);
        position.topMargin = dp(compact ? 8 : landscape || splash == null ? 16 : artHeight - 54);
        position.bottomMargin = dp(compact ? 8 : 20);
        frame.addView(content, position);

        View title;
        if (logo == null) {
            title = heading(content, GAME_TITLE, 28, 0);
        } else {
            ImageView wordmark = new ImageView(this);
            wordmark.setImageBitmap(logo);
            wordmark.setContentDescription(GAME_TITLE);
            wordmark.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int logoWidth = landscape
                    ? Math.min(contentWidth, setup ? 232 : compact ? screen.screenHeightDp / 2
                            : screen.screenHeightDp * 2 / 3)
                    : contentWidth;
            LinearLayout.LayoutParams logoPosition =
                    new LinearLayout.LayoutParams(dp(logoWidth), dp(logoWidth * 301 / 960));
            logoPosition.gravity = Gravity.CENTER_HORIZONTAL;
            content.addView(wordmark, logoPosition);
            title = wordmark;
        }
        title.setAccessibilityHeading(true);
        setContentView(scroll);
        return content;
    }

    private void showReady() {
        status = null;
        LinearLayout content = showPage(false);
        boolean compact = compactLandscape();
        Button playButton = primaryButton(content, "Play", compact ? 12 : 18, this::play);
        playButton.setTextSize(22);
        playButton.setMinimumHeight(dp(60));
        addPair(content, menuButton("Graphics Settings", false, this::showGraphics),
                menuButton("System Language", false, this::showLanguage));
        addPair(content, menuButton("Button Prompts", false, this::showPrompts),
                menuButton("Saves & Logs", false, this::showSaves));
        Button cheats = menuButton("Cheats", false, this::showCheats);
        ShortcutManager shortcuts = getSystemService(ShortcutManager.class);
        if (shortcuts != null && shortcuts.isRequestPinShortcutSupported()) {
            Button shortcut = menuButton("Add Play shortcut", false, () -> pinPlayShortcut(shortcuts));
            shortcut.setContentDescription("Add Play shortcut to home screen");
            addPair(content, cheats, shortcut);
        } else {
            add(content, cheats, 8);
        }
        View rule = new View(this);
        rule.setBackgroundColor(LINE);
        LinearLayout.LayoutParams divider = new LinearLayout.LayoutParams(-1, dp(1));
        divider.topMargin = dp(compact ? 10 : 16);
        content.addView(rule, divider);
        text(content, installedGameStatus(), 12, compact ? 6 : 10);
        playButton.requestFocus();
    }

    private String installedGameStatus() {
        String game = "Game installed \u00b7 v1.11";
        try {
            String version = getPackageManager()
                    .getPackageInfo(getPackageName(), PackageManager.PackageInfoFlags.of(0)).versionName;
            if (!TextUtils.isEmpty(version)) {
                return game + " \u00b7 GR2port-android " + version;
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            // Keep the game status even if the app's package info is unavailable.
        }
        return game;
    }

    private void showSetup() {
        LinearLayout content = showPage(true);
        heading(content, "Install Gravity Rush 2", 20, 12).setAccessibilityHeading(true);
        text(content, "Choose your base game and matching v1.11 update PKGs.", 14, 5);

        baseButton = button(content, "Choose base game PKG", 12, () -> pick(PICK_BASE));
        baseFile = text(content, "", 13, 3);
        updateButton = button(content, "Choose v1.11 update PKG", 8, () -> pick(PICK_UPDATE));
        updateFile = text(content, "", 13, 3);
        installButton = primaryButton(content, "Install game", 12, this::install);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setContentDescription("Import progress");
        progress.setMax(1000);
        content.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        cancelButton = button(content, "Cancel import", 8, this::cancel);
        status = text(content, "", 16, 12);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addPair(content, menuButton("Graphics Settings", false, this::showGraphics),
                menuButton("System Language", false, this::showLanguage));
        button(content, "Saves & Logs", 8, this::showSaves);
        baseButton.requestFocus();
    }

    private void showGameLogs() {
        Path files = getFilesDir().toPath();
        Path latest = GameLogs.path(files, false);
        Path previous = GameLogs.path(files, true);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Share Public Game Log");
        boolean hasLatest = GameLogs.available(latest);
        boolean hasPrevious = GameLogs.available(previous);
        if (!hasLatest && !hasPrevious) {
            dialog.setMessage("No game log yet. Launch the game to create one.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        List<Path> logs = hasLatest && hasPrevious ? List.of(latest, previous)
                : List.of(hasLatest ? latest : previous);
        String[] titles = logs.stream()
                .map(log -> log.equals(latest) ? "Latest game log" : "Previous game log")
                .toArray(String[]::new);
        String[] descriptions = logs.stream()
                .map(log -> log.equals(latest)
                        ? "After a crash or freeze, before pressing Play again."
                        : "If you pressed Play once after the crash or freeze.")
                .toArray(String[]::new);
        dialog.setAdapter(dialogChoices(titles, descriptions, 1),
                        (view, index) -> shareGameLog(logs.get(index)))
                .setNegativeButton("Cancel", null).show();
    }

    private ArrayAdapter<String> dialogChoices(String[] titles, String[] descriptions, int dividerBefore) {
        return new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, titles) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout item = new LinearLayout(SetupActivity.this);
                item.setOrientation(LinearLayout.VERTICAL);
                if (position == dividerBefore) {
                    View divider = new View(SetupActivity.this);
                    divider.setBackgroundColor(LINE);
                    LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
                    dividerParams.setMargins(dp(24), dp(4), dp(24), dp(4));
                    item.addView(divider, dividerParams);
                }
                LinearLayout row = new LinearLayout(SetupActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(48));
                row.setPadding(dp(24), dp(12), dp(24), dp(12));
                TextView title = new TextView(SetupActivity.this);
                title.setText(titles[position]);
                title.setTextSize(16);
                title.setTextColor(PAPER);
                row.addView(title);
                if (descriptions != null) {
                    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                    TextView detail = new TextView(SetupActivity.this);
                    detail.setText(descriptions[position]);
                    detail.setTextSize(14);
                    detail.setTextColor(MUTED);
                    LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
                    detailParams.topMargin = dp(4);
                    row.addView(detail, detailParams);
                }
                item.addView(row, new LinearLayout.LayoutParams(-1, -2));
                return item;
            }
        };
    }

    private void shareGameLog(Path log) {
        LOG_WORKER.execute(() -> {
            try {
                Uri uri = GameLogProvider.snapshot(getApplicationContext(), log);
                MAIN.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    send.setClipData(ClipData.newUri(getContentResolver(), "GR2port public game log", uri));
                    try {
                        startActivity(Intent.createChooser(send, "Share Public Game Log"));
                    } catch (ActivityNotFoundException error) {
                        Toast.makeText(this, "No app can share this file.", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (IOException error) {
                Log.w("GR2port", "Could not prepare the game log for sharing", error);
                MAIN.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, "Could not prepare the game log.", Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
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

    private void showCheats() {
        if (getFragmentManager().findFragmentByTag("cheats") == null) {
            new LauncherCheats().show(getFragmentManager(), "cheats");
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
        view.setTextColor(MUTED);
        view.setText(label);
        add(parent, view, top);
        return view;
    }

    private TextView heading(LinearLayout parent, String label, int size, int top) {
        TextView view = text(parent, label, size, top);
        view.setTextColor(PAPER);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(LinearLayout parent, String label, int top, Runnable action) {
        Button view = menuButton(label, false, action);
        add(parent, view, top);
        return view;
    }

    private Button primaryButton(LinearLayout parent, String label, int top, Runnable action) {
        Button view = menuButton(label, true, action);
        add(parent, view, top);
        return view;
    }

    private GradientDrawable buttonBackground(int fill, int stroke, int strokeWidth) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(6));
        background.setStroke(dp(strokeWidth), stroke);
        return background;
    }

    private Button menuButton(String label, boolean primary, Runnable action) {
        Button view = new Button(this);
        int fill = primary ? LauncherArtwork.GOLD : PANEL;
        int border = primary ? LauncherArtwork.GOLD : LINE;
        int text = primary ? 0xff26202a : PAPER;
        int[] disabled = {-android.R.attr.state_enabled};
        int[] focused = {android.R.attr.state_focused};
        StateListDrawable backgrounds = new StateListDrawable();
        backgrounds.addState(disabled, buttonBackground(0xff3b4254, LINE, 1));
        backgrounds.addState(focused, buttonBackground(fill, PAPER, 2));
        backgrounds.addState(new int[0], buttonBackground(fill, border, 1));
        view.setBackgroundTintList(null);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x2626202a : 0x26fff5dc),
                backgrounds, null));
        view.setTextColor(new ColorStateList(new int[][]{disabled, new int[0]},
                new int[]{MUTED, text}));
        view.setAllCaps(false);
        view.setText(label);
        view.setTextSize(14);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setMinimumHeight(dp(48));
        view.setPaddingRelative(dp(12), dp(7), dp(12), dp(7));
        if (!primary) view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private void addPair(LinearLayout content, Button first, Button second) {
        LinearLayout row = new LinearLayout(this);
        row.setBaselineAligned(false);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -1, 1);
        left.setMarginEnd(dp(8));
        row.addView(first, left);
        row.addView(second, new LinearLayout.LayoutParams(0, -1, 1));
        add(content, row, 8);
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
        new AlertDialog.Builder(this)
                .setTitle("Saves & Logs")
                .setAdapter(dialogChoices(new String[] {"Export Saves", "Import Save ZIP", "Export Previous Saves",
                        "Share Game Log"}, null, 3), (dialog, which) -> {
                    switch (which) {
                        case 0: pickSave(EXPORT_SAVES); break;
                        case 1: pickSave(IMPORT_SAVES); break;
                        case 2: pickSave(EXPORT_PREVIOUS); break;
                        case 3: showGameLogs(); break;
                    }
                })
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
