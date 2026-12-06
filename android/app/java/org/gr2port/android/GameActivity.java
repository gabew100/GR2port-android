// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Insets;
import android.graphics.Rect;
import android.hardware.display.DeviceProductInfo;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.Display;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import java.io.File;
import java.util.ArrayList;
import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLSurface;

public final class GameActivity extends SDLActivity {
    private static final int TOUCH_HIDDEN = 0;
    private static final int TOUCHPAD_ONLY = 2;
    private static int activeGames;

    static boolean isActive() { return activeGames != 0; }

    private boolean restarting;
    private boolean started;
    private boolean frameGenerationRequested;
    private int gameLanguage;
    private DisplayManager displays;
    private CompanionPresentation companion;
    private CompanionViewState companionState = CompanionViewState.DEFAULT;
    private final CompanionDisplayRoute companionRoute = new CompanionDisplayRoute();
    private TouchControls touchControls;
    private boolean resumed;
    private CompanionPhotoExportFlow photoExport;
    private final FourFingerTap companionTap = new FourFingerTap();
    private final Handler companionHandler = new Handler(Looper.getMainLooper());
    private static native void nativeSetCompanionHostForeground(boolean foreground);
    private static native boolean nativeCompanionEnabled();
    private static native boolean nativeToggleCompanion();
    private static native boolean nativeWantsFrameGeneration();
    private static native void nativeSetFrameGenerationRefreshRate(float rate);
    private static native int nativeTouchControlsMode();
    private static native void nativeGameplaySurface(int width, int height, int left, int top,
                                                     int right, int bottom, int fullscreenWidth,
                                                     int fullscreenHeight, int fullscreenLeft,
                                                     int fullscreenTop, int fullscreenRight,
                                                     int fullscreenBottom);

    @Override protected SDLSurface createSDLSurface(Context context) {
        return new SDLSurface(context) {
            private int width;
            private int height;
            private Insets cutout = Insets.NONE;

            private void publish() {
                // The surface can start before SDL hides system bars. Window metrics at this
                // point already describe the bounds fullscreen will use, including any cutout.
                WindowMetrics metrics = getWindowManager().getCurrentWindowMetrics();
                Rect bounds = metrics.getBounds();
                Insets fullscreenCutout = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                        WindowInsets.Type.displayCutout());
                nativeGameplaySurface(width, height, cutout.left, cutout.top,
                                      cutout.right, cutout.bottom, bounds.width(), bounds.height(),
                                      fullscreenCutout.left, fullscreenCutout.top,
                                      fullscreenCutout.right, fullscreenCutout.bottom);
            }

            @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
                width = w;
                height = h;
                WindowInsets insets = getRootWindowInsets();
                if (insets != null) cutout = insets.getInsets(WindowInsets.Type.displayCutout());
                publish();
                // SDL can start the guest thread in this callback.
                super.surfaceChanged(holder, format, w, h);
            }

            @Override public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                cutout = insets.getInsets(WindowInsets.Type.displayCutout());
                publish();
                return super.onApplyWindowInsets(view, insets);
            }
        };
    }

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { updateCompanion(); }
        @Override public void onDisplayChanged(int id) {
            Display display = getDisplay();
            if (frameGenerationRequested && started && display != null &&
                    id == display.getDisplayId()) {
                nativeSetFrameGenerationRefreshRate(display.getMode().getRefreshRate());
            }
            updateCompanion();
        }
        @Override public void onDisplayRemoved(int id) {
            if (companionRoute.removed(id)) closeCompanion();
            updateCompanion();
        }
    };

    private final Runnable companionPoll = new Runnable() {
        @Override public void run() {
            if (!started) return;
            updateCompanion();
            updateTouchControls();
            companionHandler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        ++activeGames;
        companionState = CompanionViewState.readFrom(saved);
        // Pin the console language used to start this guest, including if Android's locale
        // changes in place or the companion display reconnects during play.
        gameLanguage = LauncherLanguage.gameLanguage(this);
        super.onCreate(saved);
        if (!mBrokenLibraries && mLayout != null) {
            touchControls = new TouchControls(this);
            touchControls.setVisibility(View.GONE);
            mLayout.setMotionEventSplittingEnabled(true);
            mLayout.addView(touchControls, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        try {
            frameGenerationRequested = nativeWantsFrameGeneration();
        } catch (UnsatisfiedLinkError ignored) { }
        displays = getSystemService(DisplayManager.class);
        if (displays != null) displays.registerDisplayListener(displayListener, companionHandler);
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (frameGenerationRequested) requestFrameGenerationMode();
        companionHandler.post(companionPoll);
    }

    @Override protected void onStop() {
        started = false;
        if (frameGenerationRequested) nativeSetFrameGenerationRefreshRate(0);
        companionHandler.removeCallbacks(companionPoll);
        closeCompanion();
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        publishCompanionHostForeground(true);
        if (companion != null) companion.setActivityForeground(true);
        updateTouchControls();
    }

    @Override protected void onPause() {
        resumed = false;
        if (photoExport != null) photoExport.onHostPaused();
        publishCompanionHostForeground(false);
        if (companion != null) companion.setActivityForeground(false);
        updateTouchControls();
        super.onPause();
    }

    private void publishCompanionHostForeground(boolean foreground) {
        // SDL reports a load failure separately; there is no guest to notify in that case.
        if (!mBrokenLibraries) nativeSetCompanionHostForeground(foreground);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        if (!hasFocus && touchControls != null) touchControls.releaseAll();
        if (!hasFocus && photoExport != null) photoExport.onHostPaused();
        super.onWindowFocusChanged(hasFocus);
    }

    private boolean photoExportForeground() {
        return started && resumed && hasWindowFocus() && !restarting && !isFinishing() && !isDestroyed();
    }

    private void startPhotoExport(String receipt, CompanionPhotoExportFlow.Review review) {
        if (!CompanionPhotoExportFlow.enabledInPackage(getPackageName())) return;
        if (photoExport == null) photoExport = new CompanionPhotoExportFlow(this, this::photoExportForeground);
        photoExport.begin(receipt, review);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (CompanionPhotoExportFlow.ownsRequestCode(requestCode)) {
            if (photoExport != null) photoExport.onResult(requestCode, resultCode, data);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void updateTouchControls() {
        if (touchControls == null) return;
        int mode = nativeTouchControlsMode();
        boolean visible = resumed && !restarting && !isFinishing() && mode != TOUCH_HIDDEN;
        touchControls.setTouchpadOnly(mode == TOUCHPAD_ONLY);
        if (touchControls.getVisibility() == (visible ? View.VISIBLE : View.GONE)) return;
        if (!visible) touchControls.releaseAll();
        touchControls.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void requestFrameGenerationMode() {
        Display display = getDisplay();
        if (display == null) return;
        Display.Mode current = display.getMode();
        nativeSetFrameGenerationRefreshRate(current.getRefreshRate());
        Display.Mode preferred = null;
        for (Display.Mode mode : display.getSupportedModes()) {
            float distance = Math.abs(mode.getRefreshRate() - 60f);
            if (mode.getPhysicalWidth() == current.getPhysicalWidth() &&
                    mode.getPhysicalHeight() == current.getPhysicalHeight() && distance <= 0.6f &&
                    (preferred == null || distance < Math.abs(preferred.getRefreshRate() - 60f))) {
                preferred = mode;
            }
        }
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        int modeId = preferred != null ? preferred.getModeId() : 0;
        if (attributes.preferredDisplayModeId != modeId) {
            attributes.preferredDisplayModeId = modeId;
            getWindow().setAttributes(attributes);
        }
    }

    @Override protected void onDestroy() {
        started = false;
        if (photoExport != null) {
            photoExport.close();
            photoExport = null;
        }
        if (touchControls != null) touchControls.releaseAll();
        companionHandler.removeCallbacks(companionPoll);
        if (displays != null) displays.unregisterDisplayListener(displayListener);
        closeCompanion();
        super.onDestroy();
        --activeGames;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (companion != null) companionState = companion.viewState();
        companionState.writeTo(out);
    }

    private void closeCompanion() {
        if (companion != null) {
            companionState = companion.viewState();
            companion.dismiss();
            companion = null;
        }
    }

    private Display findCompanionDisplay() {
        if (displays == null) return null;
        int mainId = getDisplay() == null ? Display.DEFAULT_DISPLAY : getDisplay().getDisplayId();
        // Once a display is used, never move the Companion onto another matching panel
        // merely because the original switched off or HDMI/casting became available.
        if (companionRoute.pinnedId() != CompanionDisplayRoute.NONE) {
            Display selected = displays.getDisplay(companionRoute.pinnedId());
            return companionRoute.retained(describeCompanionDisplay(selected, mainId, false));
        }
        final boolean thorHost = "AYN Thor".equalsIgnoreCase(Build.MODEL);
        ArrayList<CompanionDisplayRoute.Panel<Display>> eligible = new ArrayList<>();
        for (Display display : displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            CompanionDisplayRoute.Panel<Display> panel = describeCompanionDisplay(display, mainId, thorHost);
            if (panel != null) eligible.add(panel);
        }
        return companionRoute.discover(eligible, thorHost);
    }

    private static CompanionDisplayRoute.Panel<Display> describeCompanionDisplay(
            Display display, int mainId, boolean checkThorMode) {
        if (display == null || !display.isValid() || display.getDisplayId() == mainId ||
                display.getDisplayId() == Display.DEFAULT_DISPLAY) return null;
        final int flags = display.getFlags();
        if ((flags & Display.FLAG_PRIVATE) != 0 || (flags & Display.FLAG_PRESENTATION) == 0) return null;
        DeviceProductInfo product = display.getDeviceProductInfo();
        int connection = product == null ? DeviceProductInfo.CONNECTION_TO_SINK_UNKNOWN :
                product.getConnectionToSinkType();
        CompanionDisplayRoute.Sink sink;
        if (connection == DeviceProductInfo.CONNECTION_TO_SINK_BUILT_IN) sink = CompanionDisplayRoute.Sink.BUILT_IN;
        else if (connection == DeviceProductInfo.CONNECTION_TO_SINK_UNKNOWN) sink = CompanionDisplayRoute.Sink.UNKNOWN;
        else sink = CompanionDisplayRoute.Sink.EXTERNAL; // Direct, transitive, or unrecognized.
        return new CompanionDisplayRoute.Panel<>(display, display.getDisplayId(), display.getName(),
                sink, display.getState() == Display.STATE_ON,
                checkThorMode && sink == CompanionDisplayRoute.Sink.UNKNOWN && supportsThorPanel(display));
    }

    private static boolean supportsThorPanel(Display display) {
        for (Display.Mode mode : display.getSupportedModes()) {
            if (CompanionUiState.isThorPanelMode(mode.getPhysicalWidth(), mode.getPhysicalHeight()))
                return true;
        }
        Display.Mode current = display.getMode();
        return CompanionUiState.isThorPanelMode(current.getPhysicalWidth(), current.getPhysicalHeight());
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        Display main = getDisplay();
        int action = event.getActionMasked();
        boolean onControl = false;
        if (touchControls != null && touchControls.isShown() &&
                (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)) {
            int index = event.getActionIndex();
            int[] location = new int[2];
            touchControls.getLocationInWindow(location);
            onControl = touchControls.containsControl(event.getX(index) - location[0],
                    event.getY(index) - location[1]);
            if (onControl) companionTap.disqualify();
        }
        boolean canStart = action == MotionEvent.ACTION_DOWN && !onControl && started &&
                !restarting && !isFinishing() && main != null &&
                main.getDisplayId() == Display.DEFAULT_DISPLAY && findCompanionDisplay() != null;
        float slop = ViewConfiguration.get(this).getScaledTouchSlop();
        switch (companionTap.onTouch(event, slop, canStart)) {
            case PASS:
                return super.dispatchTouchEvent(event);
            case CAPTURE:
                MotionEvent cancel = MotionEvent.obtainNoHistory(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                return true;
            case TOGGLE:
                if (started && !restarting && !isFinishing() && findCompanionDisplay() != null) {
                    try {
                        if (nativeToggleCompanion()) updateCompanion();
                    } catch (UnsatisfiedLinkError ignored) { }
                }
                return true;
            case CONSUME:
                return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private void updateCompanion() {
        if (!started || displays == null || isFinishing() || restarting) return;
        Display target = findCompanionDisplay();
        boolean enabled = false;
        if (target != null) {
            try {
                enabled = nativeCompanionEnabled();
            } catch (UnsatisfiedLinkError ignored) { }
        }
        if (!enabled) {
            closeCompanion();
            return;
        }
        if (companion != null && companion.isShowing() &&
                companion.getDisplay().getDisplayId() == target.getDisplayId()) return;
        closeCompanion();
        try {
            companion = new CompanionPresentation(this, target, companionState, gameLanguage);
            companion.setPhotoExportAction(getPackageName(), this::startPhotoExport);
            companion.setActivityForeground(resumed);
            companion.show();
            companionRoute.bound(target.getDisplayId(), target.getName());
        } catch (WindowManager.InvalidDisplayException unavailable) {
            closeCompanion();
        }
    }

    public void requestRestart() {
        runOnUiThread(() -> {
            if (restarting || isFinishing()) {
                return;
            }
            if (photoExport != null) photoExport.close();
            Intent restart = new Intent(this, RestartActivity.class);
            restart.putExtra(RestartActivity.GAME_PID, Process.myPid());
            startActivity(restart);
            restarting = true;
            updateTouchControls();
            nativeSendQuit();
        });
    }

    @Override
    public void setOrientationBis(int width, int height, boolean resizable, String hint) {
        // Keep SDL's resizable window from overriding the manifest's landscape policy.
        if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
    }

    @Override
    protected String[] getLibraries() {
        // SDL's Java native methods live in the statically linked game library.
        return new String[] { "gr2port" };
    }

    public String[] getVulkanDriverConfiguration() {
        return GpuDrivers.nativeConfiguration(this);
    }

    @Override
    protected String[] getArguments() {
        final File game = GameImport.gameDirectory(this);
        if (new File(getFilesDir(), "renderer-smoke").delete()) {
            return new String[] { "--android-renderer-smoke" };
        }
        if (new File(getFilesDir(), "audio-smoke").delete()) {
            return new String[] { "--android-audio-smoke" };
        }
        final String language = Integer.toString(gameLanguage);
        final String prompts = LauncherPrompts.gameLayout(this);
        return game == null ? new String[] { "--android-console-language", language,
                        "--android-button-prompts", prompts }
                : new String[] { "--android-console-language", language,
                        "--android-button-prompts", prompts,
                        "--game", game.getAbsolutePath() };
    }
}
