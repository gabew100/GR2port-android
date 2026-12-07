// SPDX-FileCopyrightText: 2026 GR2port contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.app.Presentation;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Trace;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class CompanionPresentation extends Presentation {
    private static final int MAP_TAB = 0, MISSIONS_TAB = 1, GEAR_TAB = 2, CAMERA_TAB = 3;
    private static final String[] TAB_SYMBOLS = {"⟐", "☷", "◇", "▣"};
    private static final int INK = 0xff111019;
    private static final int BAR = 0xff15121d;
    private static final int PANEL = 0xff191722;
    private static final int SELECTED = 0xff302137;
    private static final int PAPER = 0xfffff4dd;
    private static final int MUTED = 0xffc2b7cb;
    private static final int GOLD = 0xfff0ca79;
    private static final int EDGE = 0xff514355;
    private static final int CONTROL_EDGE = 0xff776681;
    private static final int PINK = 0xfff6529b;
    private static final Typeface TEXT = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface HEADING = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private static final int CAMERA = 5, ROLL = 8;
    private static final int MAP_LEFT = 10, MAP_RIGHT = 11, MAP_UP = 12, MAP_DOWN = 13,
            MAP_ZOOM_OUT = 14, MAP_ZOOM_IN = 15, MAP_SELECT = 16, MAP_BACK = 17,
            MAP_MENU = 18, MAP_WORLD = 19, MAP_CENTER = 20;
    private static final int STATE_CAMERA = 4, STATE_VIEWFINDER_HIDDEN = 8, STATE_BUSY = 16,
            STATE_NATIVE_MAP = 32, STATE_COMPANION_MAP = 64, STATE_LIVE_CONTROLS = 128,
            STATE_MAP_WORLD = 256, STATE_MAP_FOLLOWING = 512, STATE_MAP_MENU = 1024,
            STATE_DISTRICT_READY = 2048, STATE_ACTIVE_WAYPOINT = 4096, STATE_MAP_BROWSE_HELD = 8192;
    private static final long MAP_TIMEOUT_MS = 3000;
    private static final long WORLD_MAP_IDLE_CAPTURE_MS = 80;
    private static final long MAP_INTERACTION_TAIL_MS = 240;
    private static final long WAYPOINT_NOTICE_MS = 2000;
    private static final long JOURNAL_INTERVAL_MS = 250;
    private static final long CAMERA_INTERVAL_MS = 1000;
    private static final long CAMERA_TOGGLE_TIMEOUT_MS = 3000;
    private static final long CAMERA_FRAMING_MS = 250; // opt-in ceiling, not a promised frame rate
    private static final String[] SHAPES = {"Circle", "Crescent", "Triangle"};
    private static final String[] SHAPE_SYMBOLS = {"○", "☾", "△"};
    private static final String[] UPGRADE_KEYS = {"Combat", "Dodge", "GravityKick", "Grab", "Slider", "SpecialAtk"};
    private static final String[] UPGRADE_NAMES = {
            "Fighting Skill", "Evasion", "Gravity Kick", "Stasis Field", "Gravity Slide", "Special Attacks"};
    private static final String[] UPGRADE_DETAILS = {
            "Ground attacks and combos", "Dodging enemy attacks", "Kicks while shifting gravity",
            "Grabbing and throwing objects", "Sliding under shifted gravity", "Attacks that use the special gauge"};
    private static final int ART_COLORS = 5, STONE_ART = 2, UPGRADE_ART = STONE_ART + 3 * ART_COLORS;

    private static native int nativeState();
    private static native String nativeMetrics();
    private static native String nativeJournal();
    private static native long nativeJournalGeneration();
    private static native void nativeSetActive(boolean active);
    private static native byte[] nativeTalismanText();
    private static native byte[] nativeMissionText();
    private static native byte[][] nativeMenuArt(int missingSlots);
    private static native boolean nativeAction(int action);
    private static native long nativeRequestScreenshot();
    private static native long nativeLatestScreenshot();
    private static native String nativeScreenshotResult(long request);
    private static native long nativeRequestPreview();
    private static native void nativeCancelCameraPreviews();
    private static native void nativeCancelMapPreviews();
    private static native Bitmap nativePreview(long request, long[] stamp);
    private static native long nativeGamePictureEpoch();
    private static native void nativeSetViewfinderCommandsActive(boolean active);
    private static native long nativeRequestViewfinder(boolean hide);
    private static native int nativeTakeViewfinderResult(long request);
    private static native void nativeSetMapRequested(boolean requested);
    private static native boolean nativeSetMapHoldAfterPan(boolean hold);
    private static native long nativeRequestMapFrame(int width, int height, boolean cropHeader);
    private static native Bitmap nativeMapFrame(long request, long[] stamp);
    private static native boolean nativeMapFrameIsCurrent(long page, long view);
    private static native String nativeProjectedMarkers(long page, long view, long projection, boolean retainTicket);
    private static native long nativeSetInspectorWaypoint(long ticket, long page, long view, long projection,
                                                          long first, long second);
    private static native void nativeRetireInspector(long ticket);
    private static native boolean nativeMapDrag(float x, float y, boolean active);
    private static native boolean nativeMapHoldDrag(float x, float y, long page, long view, long projection);
    private static native void nativeCancelMapDrag();
    private static native long nativeMapTap(long projection, float x, float y, float radius);
    // The menu tap and explicit view buttons share one acknowledged native transaction.
    private static native long nativeRequestMapTransition(int action, long page, long view,
                                                           long projection, float x, float y);
    private static native long[] nativeMapTransitionResult(long request);
    private static native void nativeCancelMapTransition(long request);
    private static native long nativeRequestMapObjective(long page, long view);
    private static native long nativeMapObjectiveResult(long request);
    private static native void nativeCancelMapObjective(long request);
    private static native long nativeClearMapWaypoint(long page, long view, long projection);
    private static native int nativeMapWaypointResult(long request);
    private static native long nativeRequestMissionWaypoint(String mission, boolean clear);
    private static native String nativeMissionWaypointResult(long request);
    private static native void nativeCancelMissionWaypoint(long request);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    // GPK reads and artwork decoding must never block live gauges or journal samples.
    private final ExecutorService assetWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService frameWorker = Executors.newSingleThreadExecutor();
    private final Button[] tabs = new Button[CompanionTabText.COUNT];
    private final CompanionTabText tabText;
    private LinearLayout root, mapPanel, body, liveJournal;
    private ScrollView scroll;
    private LinearLayout brand;
    private FrameLayout screenContent;
    private LinearLayout navigation;
    private LinearLayout mapInfoStrip;
    private Button mapLayoutToggle;
    // Presentation-only, shared by visits to Map but never applied to the game's HUD or other tabs.
    private boolean cleanMap;
    private TextView areaStatus, mapRegion, mapContext, mapMission, mapObjective, mapFollow, nativeMapStatus;
    private TextView waypointConfirmation, journalStatus, gemsValue, missionObjectiveText;
    private HeaderGauge healthGauge, gravityGauge, specialGauge;
    private int liveGems = -1;
    private String metricPayload;
    private Button worldMapButton, quickMenuButton, zoomInButton, zoomOutButton, centerMapButton, selectMapButton;
    private Button mapFollowModeButton;
    private boolean mapHoldAfterPan;
    private long mapHoldNotBefore;
    private Button clearMapWaypoint, missionObjectiveButton;
    private NativeMapView nativeMapView;
    private CompanionCompositionPreview cameraPreview;
    private CompanionCompositionPreview.Guide compositionGuide = CompanionCompositionPreview.Guide.OFF;
    private TextView cameraPreviewStatus, cameraStatus;
    private TextView screenshotStatus;
    private long screenshotRequest;
    // Only confirmed port PNG receipts, never the guest Picture Roll or device photo library.
    private final ArrayList<String> photoReceipts = new ArrayList<>();
    private final java.util.HashMap<String, Bitmap> photoThumbs = new java.util.HashMap<>();
    private final ArrayList<java.util.concurrent.Future<?>> thumbJobs = new ArrayList<>();
    private final java.util.concurrent.ThreadPoolExecutor photoWorker =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<>());
    private java.util.concurrent.Future<?> reviewJob;
    private ImageView reviewLayoutTarget;
    private View.OnLayoutChangeListener reviewLayoutListener;
    private String reviewedPhoto;
    private long reviewGeneration;
    private LinearLayout photoShelf, photoStrip, cameraActions;
    private Button backToLive, reviewLatest;
    private Button galleryButton, galleryFilter, olderPhotos, newerPhotos, favoriteToggle;
    private LinearLayout galleryPager;
    private TextView photoShelfTitle, galleryStatus, favoriteStatus;
    private boolean galleryOpen, galleryUnavailable, galleryLoading, favoritesOnly;
    private int galleryPage;
    private long galleryGeneration;
    private java.util.concurrent.Future<?> galleryRead;
    private java.util.concurrent.Future<?> favoriteRead;
    private CompanionPhotoCatalog.FavoriteState reviewFavorite;
    private boolean favoriteWriting, reviewPixelsConfirmed;
    private java.util.function.BiConsumer<String, CompanionPhotoExportFlow.Review> photoExportAction;
    private Button photoExportButton;
    private TextView photoExportStatus;
    private boolean photoExportBusy, reviewReceiptRecorded;
    private final ArrayList<String> galleryReceipts = new ArrayList<>();
    private TextView cameraCaption;
    private Button cameraButton, hideButton, rollButton, captureButton, framingButton;
    // A presentation-only rearrangement. Both layouts use the same FIT_CENTER frame and bitmap.
    private boolean cameraExpanded;
    private FrameLayout cameraPreviewSlot, cameraPreviewFrame, expandedPreviewSlot;
    private LinearLayout expandedCameraPanel;
    private Button expandCameraButton, expandedCaptureButton;
    private TextView expandedScreenshotStatus;
    private String expandedScreenshotMessage = "";
    private boolean smootherFraming;
    // nativeAction only enqueues a controller input; its busy flag clearing is not a guest receipt.
    private long cameraToggleDeadline;
    private int cameraToggleGeneration;
    private boolean cameraWantsOpen, cameraActionOwnsStatus;
    private final int initialTab;
    private final boolean isolatedCompanionQa;
    private int tab = -1;
    private int gameState = -1;
    private boolean stopped;
    private boolean nativeMapVisible, nativeMapLoading;
    private long nativeMapRequest, nativeMapRequestTime, nativeMapFrameTime;
    private long mapInteractionUntil;
    private long mapTransitionRequest, mapTransitionDeadline;
    private long mapTransitionPage, mapTransitionView, mapTransitionProjection, mapTransitionSettledAt;
    private boolean mapTransitionSettled;
    private int nativeMapFrameMode, nativeMapRequestMode;
    private int nativeMapFrameDisplay; // Dedicated draw's flags; never inferred from a later poll.
    private int nativeMapRequestWidth, nativeMapRequestHeight;
    private boolean nativeMapRequestCrop;
    private long nativeMapFramePage, nativeMapFrameView, nativeMapFrameProjection;
    private boolean mapInputReady;
    // Only an accepted image counts; a stale/rejected worker callback never proves the map was seen.
    private boolean mapFrameSeenThisVisit, mapHostPaused;
    private long mapTransitionStatus;
    private Button mapMarkers;
    private LinearLayout markerPanel, markerRows;
    private ScrollView markerScroll;
    private TextView markerSummary, markerActionStatus;
    private long inspectorPage, inspectorView, inspectorTicket;
    private long inspectorWaypointRequest, inspectorRequestTicket;

    private long mapWaypointRequest, mapWaypointUntil;
    private boolean clearingMapWaypoint, mapWaypointNoticeCurrent;
    private long objectiveUntil, objectiveRequest, objectivePage;
    private int objectiveReturningFrom = -1;
    private long nextJournalSample;
    private boolean journalLoading;
    private long cameraRequest, cameraRequestTime, nextCameraFrame, cameraFrameTime, cameraPictureEpoch;
    private boolean cameraLoading;
    private enum CameraFeedStatus { WAITING, FRAME_ACCEPTED, REQUEST_TIMED_OUT }
    private CameraFeedStatus cameraFeedStatus = CameraFeedStatus.WAITING;
    // Remember the last nonzero scope across a temporary loss of its picture heartbeat.
    private long cameraFeedEpoch;
    private boolean cameraHostPaused;
    private long viewfinderRequest;
    private boolean activityForeground, viewfinderStarted, viewfinderCommandsArmed;
    private boolean pollScheduledForHost, mapDemandPublished;
    private String area = "";
    private JSONObject journal = new JSONObject();
    private String journalPayload = "{}";
    private boolean journalLive;
    private boolean missionSearchOpen;
    private String missionQuery = "";
    private int missionLetterPage, missionResultPage, missionSearchRender;
    private final CompanionObjectiveHistory objectiveHistory = new CompanionObjectiveHistory();
    private Button objectiveHistoryToggle;
    private TextView earlierObjectives;
    private int gameDataGeneration;
    private long observedJournalGeneration;
    private CompanionUiState.MissionFilter missionFilter = CompanionUiState.MissionFilter.ALL;
    private String trackedMission = "";
    private boolean missionTrackedObserved;
    private long waypointRevision;
    private String missionWaypointMessage = "";
    private TextView missionWaypointNotice;
    private TextView missionTrackedWaypoint;
    private String mapMissionDetailsTarget = "", missionDetailsFromMap = "";
    private boolean missionDetailsNeedsScroll;
    private ViewTreeObserver missionDetailsObserver;
    private ViewTreeObserver.OnPreDrawListener missionDetailsPreDraw;
    // A live-only visual bookmark, never game state or a focus/waypoint request.
    private String missionAnchorId = "";
    private boolean missionAnchorActiveCard, missionListTouch, missionRefreshDeferred;
    private int missionAnchorOffset, missionAnchorScroll;
    private ViewTreeObserver anchorObserver;
    private ViewTreeObserver.OnPreDrawListener anchorPreDraw;
    private final ArrayList<MissionWaypointButton> missionWaypointButtons = new ArrayList<>();

    private static final class MissionWaypointButton {
        final String id, name;
        final Button button;
        final boolean clearOnly;

        MissionWaypointButton(String id, String name, Button button, boolean clearOnly) {
            this.id = id;
            this.name = name;
            this.button = button;
            this.clearOnly = clearOnly;
        }
    }
    private long missionWaypointRequest, missionWaypointUntil, missionWaypointNoticeUntil;
    private boolean clearingMissionWaypoint;
    private boolean powerUp;
    private static final int INVENTORY_PAGE_SIZE = 16;
    private boolean inventoryOpen;
    private int inventoryPage, inventoryShape, inventorySkill, inventoryPicker, inventoryPickerPage;
    private long inventorySelected;
    private JSONObject inventorySource;
    private CompanionTalismanInventory inventoryModel;
    // Read-only, presentation-local selections; never persist or replay them into the guest.
    private CompanionTalismanInventory.Item compareFirst, compareSecond;
    private boolean compareExpired;
    private long inventoryRenderEpoch;
    // Read-only bookmarks in this presentation only. Native TalismanEquipped's three
    // Shape1..Shape3 keys correspond to packed shapes 1..3; unknown shapes never enter.
    private final CompanionTalismanInventory.Item[] loadout = new CompanionTalismanInventory.Item[3];
    private static final String[] LOADOUT_NAMES = {"My loadout", "Exploration", "Combat", "Challenge"};
    private int loadoutName;
    private boolean loadoutExpanded;
    private int selectedTalisman, selectedUpgrade;
    // Optional next-level reminders only. Never sent to the guest or saved in viewState().
    private static final class UpgradeTarget {
        final int level, cap;
        UpgradeTarget(int level, int cap) { this.level = level; this.cap = cap; }
    }
    private final UpgradeTarget[] upgradeTargets = new UpgradeTarget[UPGRADE_KEYS.length];
    private long upgradeRenderEpoch;
    private JSONObject missionText, skillText;
    private Bitmap[] gearArt;
    // Two leading map slots are not part of the Gear icon set. Only request missing slots.
    private static final int GEAR_ART_END = UPGRADE_ART + UPGRADE_KEYS.length;
    private static final int GEAR_ART_ATTEMPTS = 3;
    private int missingGearArt = (1 << GEAR_ART_END) - (1 << STONE_ART), gearArtAttempts;
    private volatile long gearArtVisit;
    private boolean missionLoading, skillLoading, artLoading;
    private long missionRetry, skillRetry, artRetry;

    CompanionPresentation(Context context, Display display) {
        this(context, display, MAP_TAB);
    }

    CompanionPresentation(Context context, Display display, int selectedTab) {
        this(context, display, new CompanionViewState(selectedTab, null, null, 0, 0));
    }

    CompanionPresentation(Context context, Display display, CompanionViewState state) {
        this(context, display, state, LauncherLanguage.gameLanguage(context));
    }

    CompanionPresentation(Context context, Display display, CompanionViewState state, int gameLanguage) {
        super(context, display, android.R.style.Theme_Material_NoActionBar);
        isolatedCompanionQa = "org.gr2port.android.companionqa".equals(context.getPackageName());
        tabText = CompanionTabText.forConsoleLanguage(gameLanguage);
        if (state == null) state = CompanionViewState.DEFAULT;
        initialTab = CompanionUiState.clampTab(state.tab, tabs.length);
        missionFilter = state.filter;
        powerUp = state.gear == CompanionViewState.GearSection.UPGRADES;
        inventoryOpen = state.gear == CompanionViewState.GearSection.INVENTORY;
        selectedTalisman = state.socket;
        selectedUpgrade = state.upgrade;
        cleanMap = state.cleanMap;
        compositionGuide = state.guide;
    }

    int selectedTab() {
        return tab < 0 ? initialTab : tab;
    }

    void setPhotoExportAction(String hostPackage,
                              java.util.function.BiConsumer<String, CompanionPhotoExportFlow.Review> action) {
        photoExportAction = CompanionPhotoExportFlow.enabledInPackage(hostPackage) ? action : null;
        refreshPhotoExportControl();
    }

    CompanionViewState viewState() {
        CompanionViewState.GearSection gear = powerUp ? CompanionViewState.GearSection.UPGRADES
                : inventoryOpen ? CompanionViewState.GearSection.INVENTORY : CompanionViewState.GearSection.EQUIPPED;
        return new CompanionViewState(selectedTab(), missionFilter, gear, selectedTalisman,
                selectedUpgrade, cleanMap, compositionGuide);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(INK));
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            setLiveWindowFlags(window, false);
            // Only this Presentation owns these insets; the game's SDL window is independent.
            window.setDecorFitsSystemWindows(false);
        }
        root = new LinearLayout(getContext()) {
            private int lastSafeWidth = -1, lastSafeHeight = -1;
            private boolean lastMap, lastCleanMap, hideGaugesForSpace;

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
                int height = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();
                boolean boundedMap = tab == MAP_TAB && brand != null && zoomInButton != null &&
                        MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY &&
                        MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY;
                boolean newViewport = !lastMap || width != lastSafeWidth || height != lastSafeHeight;
                if (boundedMap && newViewport) {
                    // A transient bar can disappear. Try the gauges again when the usable area changes.
                    float density = getResources().getDisplayMetrics().density;
                    float scale = Math.max(1f, getResources().getConfiguration().fontScale);
                    hideGaugesForSpace = scale >= 1.3f && width / density / scale < 270 &&
                            height / density / scale < 330;
                }
                if (boundedMap && (newViewport || cleanMap != lastCleanMap))
                    brand.setVisibility(cleanMap || hideGaugesForSpace ? View.GONE : View.VISIBLE);
                lastMap = boundedMap;
                lastCleanMap = cleanMap;
                lastSafeWidth = width;
                lastSafeHeight = height;
                super.onMeasure(widthSpec, heightSpec);
                if (boundedMap && brand.getVisibility() == View.VISIBLE &&
                        zoomInButton.getMeasuredHeight() < dp(48)) {
                    // Keep the map actions usable before spending the remaining height on gauges.
                    hideGaugesForSpace = true;
                    brand.setVisibility(View.GONE);
                    super.onMeasure(widthSpec, heightSpec);
                }
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(INK);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            // These are absolute physical edges. Don't accumulate them, sum overlapping types,
            // or reserve a permanently empty navigation bar on an immersive lower display.
            if (v.getPaddingLeft() != safe.left || v.getPaddingTop() != safe.top ||
                    v.getPaddingRight() != safe.right || v.getPaddingBottom() != safe.bottom)
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        createHeader();
        rule(root);

        FrameLayout content = screenContent = new FrameLayout(getContext());
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        createMapPanel();
        content.addView(mapPanel, new FrameLayout.LayoutParams(-1, -1));
        createMarkerInspector(content);
        scroll = new ScrollView(getContext()) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    cancelMissionAnchor();
                    if (missionDetailsNeedsScroll) {
                        missionDetailsNeedsScroll = false;
                        cancelMissionDetailsPreDraw();
                    }
                    missionListTouch = tab == MISSIONS_TAB && !missionSearchOpen;
                }
                boolean finish = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
                boolean retireTap = finish && missionListTouch && missionRefreshDeferred;
                try {
                    if (retireTap && action == MotionEvent.ACTION_UP) {
                        // Do not deliver a click on an old row after accepting a new live list.
                        MotionEvent cancel = MotionEvent.obtain(event);
                        try {
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            return super.dispatchTouchEvent(cancel);
                        } finally { cancel.recycle(); }
                    }
                    return super.dispatchTouchEvent(event);
                } finally {
                    if (finish) {
                        missionListTouch = false;
                        if (missionRefreshDeferred) {
                            missionRefreshDeferred = false;
                            refreshObservedMissions();
                        }
                    }
                }
            }
        };
        scroll.setFillViewport(true);
        body = column();
        int padding = dp(compact() ? 16 : 24);
        body.setPadding(padding, dp(16), padding, dp(16));
        body.setBackground(gradient(0xff201c2c, INK));
        scroll.addView(body);
        content.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        rule(root);
        LinearLayout nav = navigation = horizontal();
        nav.setBackgroundColor(BAR);
        for (int i = 0; i < tabs.length; i++) {
            final int page = i;
            tabs[i] = button("", () -> showPage(page));
            tabs[i].setMinHeight(dp(54));
            tabs[i].setMinimumHeight(dp(54));
            tabs[i].setTextSize(13);
            tabs[i].setContentDescription(tabText.label(i));
            nav.addView(tabs[i], weight());
        }
        root.addView(nav);
        setContentView(root);
        if (window != null) {
            // setContentView installs the decor before we request its (possibly pending) controller.
            WindowInsetsController bars = window.getInsetsController();
            if (bars != null) {
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(WindowInsets.Type.systemBars());
            }
        }
        showPage(initialTab);
    }

    private void createHeader() {
        brand = horizontal();
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setMinimumHeight(dp(40));
        brand.setPadding(dp(compact() ? 8 : 16), dp(4), dp(compact() ? 8 : 16), dp(4));
        brand.setBackgroundColor(BAR);
        if (!compact()) {
            TextView name = label("◇   Gravity Rush 2", 15, PAPER);
            name.setTypeface(Typeface.create(HEADING, Typeface.ITALIC));
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            brand.addView(name, weight());
        }
        LinearLayout primary = horizontal();
        boolean wrap = availableWidth() < 270;
        LinearLayout secondary = wrap ? horizontal() : primary;
        healthGauge = new HeaderGauge(primary, "Health", 0xffa8d48a);
        gravityGauge = new HeaderGauge(primary, "Gravity", 0xff78ded6);
        specialGauge = new HeaderGauge(secondary, "Special", PINK);
        LinearLayout wallet = headerStat(secondary, "Gems");
        gemsValue = headerLabel("—", 13, GOLD);
        gemsValue.setTypeface(MEDIUM);
        wallet.addView(gemsValue);
        LinearLayout stats = primary;
        if (wrap) {
            stats = column();
            stats.addView(primary);
            append(stats, secondary, 4);
        }
        brand.addView(stats, compact() ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(dp(312), -2));
        updateHeaderGems();
        root.addView(brand);
    }

    private LinearLayout headerStat(LinearLayout row, String name) {
        LinearLayout stat = column();
        stat.setPadding(dp(5), 0, dp(5), 0);
        stat.setScreenReaderFocusable(true);
        stat.addView(headerLabel(name, 11, MUTED));
        row.addView(stat, weight());
        return stat;
    }

    private TextView headerLabel(String text, int size, int color) {
        TextView value = label(text, size, color);
        value.setPadding(0, 0, 0, 0);
        value.setIncludeFontPadding(false);
        return value;
    }

    private final class HeaderGauge {
        private final LinearLayout stat;
        private final TextView value;
        private final ProgressBar progress;
        private final String name;

        HeaderGauge(LinearLayout row, String name, int color) {
            this.name = name;
            stat = headerStat(row, name);
            value = headerLabel("—", 13, PAPER);
            value.setTypeface(MEDIUM);
            stat.addView(value);
            progress = new ProgressBar(getContext(), null, android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100);
            progress.setProgressTintList(ColorStateList.valueOf(color));
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(EDGE));
            LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-1, dp(2));
            space.topMargin = dp(2);
            stat.addView(progress, space);
            update(-1, -1, false);
        }

        void update(double current, double maximum, boolean showCapacity) {
            boolean valid = Double.isFinite(current) && Double.isFinite(maximum) && current >= 0 && maximum > 0;
            int percent = valid ? (int) Math.round(Math.min(1, current / maximum) * 100) : 0;
            String shown = !valid ? "—" : showCapacity
                    ? Math.round(current) + "/" + Math.round(maximum) : percent + "%";
            if (!shown.contentEquals(value.getText()) || stat.getContentDescription() == null) {
                setText(value, shown);
                setStatDescription(stat, name, valid ? shown : "unavailable");
            }
            progress.setProgress(percent);
        }
    }

    private static void setStatDescription(LinearLayout stat, String name, String value) {
        stat.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        stat.setContentDescription(name + ", " + value);
        for (int i = 0; i < stat.getChildCount(); i++) {
            stat.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) window.setLayout(-1, -1);
        try {
            nativeSetActive(true);
        } catch (UnsatisfiedLinkError ignored) { }
        viewfinderStarted = true;
        updateViewfinderCommandAvailability();
        updateHostPolling();
    }

    @Override protected void onStop() {
        setCameraExpanded(false);
        stopped = true;
        gearArtVisit++;
        clearMissionDetailsReveal();
        closeMissionSearch();
        clearInventoryComparison(false);
        clearLoadout();
        closeMarkerInspector();
        cancelMapObjective();
        cancelMapTransition();
        viewfinderStarted = false;
        updateHostPolling();
        updateViewfinderCommandAvailability();
        retireCameraPreviewRequest();
        if (nativeMapView != null) nativeMapView.cancelGesture();
        try {
            nativeSetActive(false);
        } catch (UnsatisfiedLinkError ignored) { }
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        assetWorker.shutdownNow();
        frameWorker.shutdownNow();
        CompanionPhotoCatalog.cancelRead(galleryRead);
        galleryRead = null;
        retireReviewFavorite();
        cancelPhotoReviewJob();
        photoWorker.shutdownNow();
        super.onStop();
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!pollScheduledForHost) return;
            int previousState = gameState;
            long now = SystemClock.elapsedRealtime();
            try {
                gameState = nativeState();
                boolean mapOpen = tab == MAP_TAB && state(STATE_NATIVE_MAP);
                if (!mapOpen) retireMapPreviewRequest();
                boolean keepFrame = tab == MAP_TAB && gameState >= 0 && nativeMapFrameTime != 0 &&
                        now - nativeMapFrameTime < MAP_TIMEOUT_MS;
                setNativeMapVisible(mapOpen || keepFrame);
                updateMapInput(now);
                if (tab == MAP_TAB) {
                    if (mapOpen) pollNativeMap(now);
                    pollMapWaypoint(now);
                    pollMapObjective(now);
                }
                if (gameState >= 0) pollMissionWaypoint(now);
                pollCompanionData(now);
                if (tab == CAMERA_TAB) {
                    pollScreenshot();
                    updateCameraPictureEpoch(activityForeground ? nativeGamePictureEpoch() : 0);
                    observeCameraAction(previousState, now);
                    updateCameraPreview(now);
                    refreshAfterCameraTransition(previousState);
                    pollViewfinderCommand();
                    if (cameraPictureEpoch != 0) pollCamera(now);
                }
            } catch (UnsatisfiedLinkError unavailable) {
                gameState = -1;
                retireMapPreviewRequest();
                setNativeMapVisible(false);
                updateMapInput(now);
                if (tab == CAMERA_TAB) {
                    updateCameraPictureEpoch(0);
                    observeCameraAction(previousState, now);
                    updateCameraPreview(now);
                }
                updateMetrics(null);
            }
            if (previousState != gameState) onGameStateChanged(previousState);
            if (pollScheduledForHost)
                handler.postDelayed(this, nativeMapVisible || missionWaypointRequest != 0 ? 16 : 125);
        }
    };

    private void onGameStateChanged(int previousState) {
        boolean connectionChanged = (previousState < 0) != (gameState < 0);
        if (connectionChanged) {
            gameDataGeneration++;
            nextJournalSample = 0;
            if (gameState < 0) {
                mapFrameSeenThisVisit = false;
                cancelMapObjective();
                cancelMissionWaypointBeforeCommit();
                missionWaypointRequest = 0;
                missionWaypointNoticeUntil = 0;
                missionWaypointMessage = "";
                if (journalLive) updateJournal("0" + journalPayload);
                updateMetrics(null);
            }
        }
        updateState();
        if (connectionChanged && tab == MISSIONS_TAB) renderLiveJournal();
    }

    private void pollCompanionData(long now) {
        refreshJournalGeneration();
        if (journalLoading || now < nextJournalSample) return;
        journalLoading = true;
        nextJournalSample = now + JOURNAL_INTERVAL_MS;
        boolean live = gameState >= 0;
        int generation = gameDataGeneration;
        worker.execute(() -> {
            String journalData = null;
            String metricsData = null;
            try {
                journalData = nativeJournal();
                if (live) metricsData = nativeMetrics();
            } catch (UnsatisfiedLinkError ignored) { }
            String journalResult = journalData;
            String metricsResult = metricsData;
            handler.post(() -> publishCompanionData(generation, journalResult, metricsResult));
        });
        if (live) loadPageAssets(now);
    }

    private void refreshJournalGeneration() {
        try {
            observeJournalGeneration(nativeJournalGeneration());
        } catch (UnsatisfiedLinkError ignored) { }
    }

    private void observeJournalGeneration(long generation) {
        if (generation <= observedJournalGeneration) return;
        boolean knownBoundary = observedJournalGeneration != 0;
        observedJournalGeneration = generation;
        if (!knownBoundary) return;
        clearMissionDetailsReveal();
        closeMissionSearch();
        // A queued bitmap or a retained map from the previous session is not a first frame.
        mapFrameSeenThisVisit = false;
        setNativeMapVisible(false);
        // An observed title entry retires previous guest information, but does not identify a
        // save or prove a load finished. The user's navigation preferences remain independent.
        gameDataGeneration++;
        nextJournalSample = 0;
        cancelMapObjective();
        cancelMissionWaypointBeforeCommit();
        missionWaypointRequest = 0;
        missionWaypointMessage = "";
        missionWaypointNoticeUntil = 0;
        trackedMission = "";
        missionTrackedObserved = false;
        waypointRevision = 0;
        journal = new JSONObject();
        journalPayload = "{}";
        journalLive = false;
        objectiveHistory.clear();
        clearInventoryComparison(false);
        clearLoadout();
        validateUpgradeTargets(null);
        inventorySelected = 0;
        updateMetrics(null);
        updateHeaderGems(); // The old visible value may have come from the journal, not metrics.
        updateState();
        if (tab == MISSIONS_TAB || tab == GEAR_TAB) renderLiveJournal();
    }

    private void publishCompanionData(int generation, String journalResult, String metricsResult) {
        if (stopped) return;
        journalLoading = false;
        refreshJournalGeneration();
        if (generation != gameDataGeneration) return;
        if (journalResult != null && journalResult.length() >= 2 && journalResult.charAt(1) == ':') {
            int split = journalResult.indexOf(':', 2);
            if (split < 0) return;
            try {
                long sample = Long.parseLong(journalResult.substring(2, split));
                if (sample == 0 || sample != observedJournalGeneration) return;
            } catch (NumberFormatException invalid) {
                return;
            }
            journalResult = journalResult.charAt(0) + journalResult.substring(split + 1);
        } else if (observedJournalGeneration != 0) {
            // Older unstamped samples are not authoritative once a native session is known.
            if (journalResult == null) updateJournal(null);
            return;
        }
        if (gameState < 0 && journalResult != null && journalResult.startsWith("1"))
            journalResult = "0" + journalResult.substring(1);
        updateJournal(journalResult);
        updateMetrics(gameState >= 0 ? metricsResult : null);
    }

    private boolean state(int flag) {
        return gameState >= 0 && (gameState & flag) != 0;
    }

    private void createMapPanel() {
        mapPanel = column();
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(5), dp(9), dp(5));
        LinearLayout titles = column();
        areaStatus = heading(tabText.label(MAP_TAB), 27);
        areaStatus.setMaxLines(2);
        areaStatus.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(areaStatus);
        mapRegion = label("", 12, MUTED);
        titles.addView(mapRegion);
        header.addView(titles, weight());
        worldMapButton = button(tabText.mapNav(CompanionTabText.MapNav.WORLD),
                () -> mapAction(state(STATE_MAP_WORLD) ? MAP_BACK : MAP_WORLD));
        quickMenuButton = button(compact() ? "☰" : "☰  " + tabText.mapNav(CompanionTabText.MapNav.QUICK_MENU),
                () -> mapAction(state(STATE_MAP_MENU) ? MAP_BACK : MAP_MENU));
        header.addView(worldMapButton, spacedButton());
        header.addView(quickMenuButton, spacedButton());
        // Unlike a floating chip this never covers a waypoint, the Markers control, or map gestures.
        mapLayoutToggle = button("", this::toggleCleanMap);
        mapLayoutToggle.setSingleLine();
        updateMapLayoutToggle();
        header.addView(mapLayoutToggle, spacedButton());
        mapPanel.addView(header);
        rule(mapPanel);

        FrameLayout picture = new FrameLayout(getContext()) {
            @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                positionMarkerChip(this);
            }
        };
        picture.setBackgroundColor(0xff09090f);
        nativeMapView = new NativeMapView();
        picture.addView(nativeMapView, new FrameLayout.LayoutParams(-1, -1));
        nativeMapStatus = label(tabText.mapFeed(CompanionTabText.MapFeed.WAITING_DATA), 15, MUTED);
        nativeMapStatus.setGravity(Gravity.CENTER);
        nativeMapStatus.setBackgroundColor(INK);
        nativeMapStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        picture.addView(nativeMapStatus, new FrameLayout.LayoutParams(-1, -1));

        var config = getContext().getResources().getConfiguration();
        // A vertical stack can make the last controls untappable on a short lower screen.
        boolean controlsAcross = config.screenWidthDp >= 300
                && config.screenHeightDp / Math.max(config.fontScale, 1f) < 420;
        LinearLayout controls = controlsAcross ? horizontal() : column();
        zoomInButton = mapControl(controls, "+", tabText.mapNav(CompanionTabText.MapNav.ZOOM_IN), MAP_ZOOM_IN);
        zoomOutButton = mapControl(controls, "−", tabText.mapNav(CompanionTabText.MapNav.ZOOM_OUT), MAP_ZOOM_OUT);
        centerMapButton = mapControl(controls, "◎", tabText.mapNav(CompanionTabText.MapNav.CENTER), MAP_CENTER);
        selectMapButton = mapControl(controls, "✓", tabText.mapNav(CompanionTabText.MapNav.SELECT_DISTRICT), MAP_SELECT);
        // Runtime validation of held browsing is intentionally limited to the separate QA APK.
        if (isolatedCompanionQa) {
            mapFollowModeButton = button("", this::toggleMapFollowMode);
            mapFollowModeButton.setTextSize(12);
            mapFollowModeButton.setSingleLine();
            mapFollowModeButton.setPadding(dp(4), 0, dp(4), 0);
            mapFollowModeButton.setVisibility(View.GONE);
            LinearLayout.LayoutParams followControlSpace = new LinearLayout.LayoutParams(dp(54), -2);
            if (controlsAcross) followControlSpace.setMarginStart(dp(5));
            else followControlSpace.bottomMargin = dp(5);
            controls.addView(mapFollowModeButton, followControlSpace);
            updateMapFollowModeButton();
        }
        FrameLayout.LayoutParams controlSpace = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        controlSpace.setMargins(dp(8), dp(8), dp(8), 0);
        picture.addView(controls, controlSpace);

        mapFollow = overlayLabel("", 12, PAPER);
        FrameLayout.LayoutParams followSpace = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        followSpace.setMargins(dp(10), 0, dp(10), dp(10));
        picture.addView(mapFollow, followSpace);
        waypointConfirmation = overlayLabel("", 15, GOLD);
        waypointConfirmation.setVisibility(View.GONE);
        waypointConfirmation.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams noticeSpace = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        noticeSpace.setMargins(dp(10), 0, dp(10), dp(42));
        picture.addView(waypointConfirmation, noticeSpace);
        clearMapWaypoint = button(tabText.mapWaypoint(controlsAcross ? CompanionTabText.MapWaypoint.CLEAR_SHORT
                : CompanionTabText.MapWaypoint.CLEAR), this::clearDisplayedMapWaypoint);
        clearMapWaypoint.setContentDescription(tabText.mapWaypoint(CompanionTabText.MapWaypoint.CLEAR));
        if (controlsAcross) {
            // Keep Clear in the same row so it cannot overlap the zoom controls.
            controls.addView(clearMapWaypoint, spacedButton());
        } else {
            FrameLayout.LayoutParams clearSpace = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            clearSpace.setMargins(dp(8), dp(8), dp(8), 0);
            picture.addView(clearMapWaypoint, clearSpace);
        }
        mapMarkers = button(tabText.mapGuide(CompanionTabText.MapGuide.MARKERS), this::openMarkerInspector);
        mapMarkers.setContentDescription(tabText.mapGuide(CompanionTabText.MapGuide.INSPECT));
        mapMarkers.setVisibility(View.GONE);
        FrameLayout.LayoutParams markerSpace = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        markerSpace.setMargins(dp(8), 0, dp(8), dp(8));
        picture.addView(mapMarkers, markerSpace);
        mapPanel.addView(picture, new LinearLayout.LayoutParams(-1, 0, 1));
        rule(mapPanel);

        LinearLayout strip = column();
        strip.setBackgroundColor(BAR);
        strip.setPadding(dp(12), dp(4), dp(9), dp(4));
        LinearLayout missionRow = horizontal();
        missionRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout context = column();
        mapContext = label("", 12, GOLD);
        context.addView(mapContext);
        mapMission = label("", 16, PAPER);
        mapMission.setTypeface(MEDIUM);
        mapMission.setMaxLines(2);
        mapMission.setEllipsize(TextUtils.TruncateAt.END);
        context.addView(mapMission);
        mapObjective = label("", 12, MUTED);
        mapObjective.setSingleLine();
        mapObjective.setEllipsize(TextUtils.TruncateAt.END);
        mapObjective.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        mapObjective.setVisibility(View.GONE);
        missionRow.addView(context, weight());
        missionRow.addView(button("Mission details", this::showMapMissionDetails), spacedButton());
        strip.addView(missionRow, new LinearLayout.LayoutParams(-1, -2));
        strip.addView(mapObjective, new LinearLayout.LayoutParams(-1, -2));
        mapPanel.addView(strip);
        mapInfoStrip = strip;
        mapInfoStrip.setVisibility(cleanMap ? View.GONE : View.VISIBLE);
    }

    private void toggleCleanMap() {
        if (tab != MAP_TAB) return;
        cleanMap = !cleanMap;
        // A finger held across the resize must not select a different pixel on release.
        nativeMapView.cancelGesture();
        mapInfoStrip.setVisibility(cleanMap ? View.GONE : View.VISIBLE);
        updateMapLayoutToggle();
        root.requestLayout(); // Re-evaluate safe-area gauge visibility even if the screen hasn't resized.
    }

    private void updateMapLayoutToggle() {
        boolean small = compact();
        setText(mapLayoutToggle, cleanMap ? (small ? "Restore" : "Restore info") :
                (small ? "Focus" : "Clean map"));
        mapLayoutToggle.setContentDescription(cleanMap ? "Restore map information" :
                "Clean map: hide mission information and gauges");
        mapLayoutToggle.setSelected(cleanMap);
    }

    // Stay bottom-end on a normal display. In a shallow viewport that corner can intersect
    // the Clear/zoom row. Fit around the real measured targets (including large text and RTL).
    private void positionMarkerChip(FrameLayout picture) {
        if (mapMarkers == null || mapMarkers.getVisibility() != View.VISIBLE) return;
        int width = mapMarkers.getWidth(), height = mapMarkers.getHeight();
        int maxX = picture.getWidth() - width, maxY = picture.getHeight() - height;
        if (width == 0 || height == 0 || maxX < 0 || maxY < 0) return;
        android.graphics.Rect controls = new android.graphics.Rect();
        View cluster = (View) zoomInButton.getParent();
        cluster.getHitRect(controls);
        android.graphics.Rect clear = new android.graphics.Rect();
        if (clearMapWaypoint.getParent() == picture && clearMapWaypoint.getVisibility() == View.VISIBLE)
            clearMapWaypoint.getHitRect(clear);
        android.graphics.Rect follow = new android.graphics.Rect(), notice = new android.graphics.Rect();
        if (mapFollow.getVisibility() == View.VISIBLE) mapFollow.getHitRect(follow);
        if (waypointConfirmation.getVisibility() == View.VISIBLE) waypointConfirmation.getHitRect(notice);
        android.graphics.Rect candidate = new android.graphics.Rect();
        mapMarkers.getHitRect(candidate);
        if (!android.graphics.Rect.intersects(candidate, controls) &&
                !android.graphics.Rect.intersects(candidate, clear) &&
                !android.graphics.Rect.intersects(candidate, follow) &&
                !android.graphics.Rect.intersects(candidate, notice)) return;
        int[] xs = {mapMarkers.getLeft(), maxX, 0, (maxX / 2), controls.left - width, controls.right};
        int[] ys = {mapMarkers.getTop(), maxY, 0, controls.bottom, controls.top - height};
        for (int priority = 0; priority < 2; priority++) for (int y : ys) for (int x : xs) {
            if (x < 0 || x > maxX || y < 0 || y > maxY) continue;
            candidate.set(x, y, x + width, y + height);
            if (android.graphics.Rect.intersects(candidate, controls) ||
                    android.graphics.Rect.intersects(candidate, clear) ||
                    (priority == 0 && (android.graphics.Rect.intersects(candidate, follow) ||
                    android.graphics.Rect.intersects(candidate, notice)))) continue;
            mapMarkers.layout(candidate.left, candidate.top, candidate.right, candidate.bottom);
            return;
        }
    }

    // A child of this non-focusable Presentation, not a separate Dialog/window. Reading a
    // snapshot alone must never select a marker, move the camera, or steal gamepad input.
    private void createMarkerInspector(FrameLayout content) {
        markerPanel = column();
        markerPanel.setBackgroundColor(INK);
        markerPanel.setClickable(true);
        markerPanel.setPadding(dp(12), dp(4), dp(12), dp(4));
        markerPanel.setVisibility(View.GONE);
        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = heading(tabText.mapGuide(CompanionTabText.MapGuide.MARKERS), 20);
        title.setAccessibilityHeading(true);
        bar.addView(title, weight());
        bar.addView(button(tabText.mapGuide(CompanionTabText.MapGuide.REFRESH), this::refreshMarkerSnapshot), spacedButton());
        bar.addView(button(tabText.mapGuide(CompanionTabText.MapGuide.CLOSE), this::closeMarkerInspector), spacedButton());
        markerPanel.addView(bar);
        markerActionStatus = label("", 14, GOLD);
        markerActionStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        markerActionStatus.setVisibility(View.GONE);
        markerPanel.addView(markerActionStatus);
        markerScroll = new ScrollView(getContext());
        markerRows = column();
        markerSummary = label("", 14, GOLD);
        markerSummary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        markerRows.addView(markerSummary);
        markerScroll.addView(markerRows);
        markerPanel.addView(markerScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        content.addView(markerPanel, new FrameLayout.LayoutParams(-1, -1));
    }

    private boolean districtMarkerSource() {
        return !stopped && activityForeground && tab == MAP_TAB && nativeMapVisible &&
                displayedDistrictReady();
    }

    private void updateMarkerInspector() {
        if (mapMarkers == null) return;
        boolean available = districtMarkerSource();
        mapMarkers.setVisibility(available ? View.VISIBLE : View.GONE);
        if (markerPanel != null && markerPanel.getVisibility() == View.VISIBLE &&
                (!available || nativeMapFramePage != inspectorPage || nativeMapFrameView != inspectorView))
            closeMarkerInspector();
    }

    private void openMarkerInspector() {
        long now = SystemClock.elapsedRealtime();
        updateMapInput(now); // Recheck the displayed frame, not just the last poll.
        if (!districtMarkerSource()) return;
        nativeMapView.cancelGesture();
        inspectorPage = nativeMapFramePage;
        inspectorView = nativeMapFrameView;
        mapPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        markerPanel.setVisibility(View.VISIBLE);
        refreshMarkerSnapshot();
    }

    private void refreshMarkerSnapshot() {
        if (markerPanel.getVisibility() != View.VISIBLE) return;
        long now = SystemClock.elapsedRealtime();
        updateMapInput(now);
        if (!districtMarkerSource() || inspectorPage != nativeMapFramePage || inspectorView != nativeMapFrameView) {
            closeMarkerInspector();
            return;
        }
        retireMarkerTicket();
        setMarkerActionStatus("");
        CompanionMarkerInspector snapshot = readMarkerSnapshot(nativeMapFrameProjection, true);
        if (markerRows.getChildCount() > 1) markerRows.removeViews(1, markerRows.getChildCount() - 1);
        setText(markerSummary, snapshot == null ?
                tabText.inspectorFeedback(CompanionTabText.InspectorFeedback.NO_SNAPSHOT)
                : snapshot.summary(tabText));
        if (snapshot != null) {
            final long ticket = snapshot.ticket;
            inspectorTicket = ticket;
            for (CompanionMarkerInspector.Row row : snapshot.rows) {
                if (ticket > 0) append(markerRows, button(tabText.inspectorRow(row.number, row.cell, true),
                        () -> setInspectorWaypoint(ticket, row)), 6);
                else append(markerRows, label(tabText.inspectorRow(row.number, row.cell, false), 15, PAPER), 6);
            }
        }
        setMarkerActionEnabled(mapWaypointRequest == 0);
        markerScroll.scrollTo(0, 0);
    }

    private CompanionMarkerInspector readMarkerSnapshot(long projection, boolean retainTicket) {
        Drawable frame = nativeMapView.getDrawable();
        if (frame == null || nativeMapView.getWidth() <= 0 || nativeMapView.getHeight() <= 0) return null;
        RectF bounds = new RectF(frame.getBounds());
        nativeMapView.getImageMatrix().mapRect(bounds);
        String payload = nativeProjectedMarkers(inspectorPage, inspectorView, projection, retainTicket);
        return CompanionMarkerInspector.read(payload, SystemClock.elapsedRealtime(), bounds,
                nativeMapView.getWidth(), nativeMapView.getHeight(),
                nativeMapView.cropHeader ? nativeMapView.croppedTop : 0);
    }

    private void setInspectorWaypoint(long ticket, CompanionMarkerInspector.Row row) {
        if (ticket <= 0 || ticket != inspectorTicket || markerPanel.getVisibility() != View.VISIBLE ||
                mapWaypointRequest != 0) return;
        updateMapInput(SystemClock.elapsedRealtime());
        if (!districtMarkerSource() || ticket != inspectorTicket || inspectorPage != nativeMapFramePage ||
                inspectorView != nativeMapFrameView) return;
        final long projection = nativeMapFrameProjection;
        // Reconfirm the original exact row against the currently displayed crop. Never interpret
        // an old row number/position as an action on whichever marker is underneath it now.
        CompanionMarkerInspector current = readMarkerSnapshot(projection, false);
        if (current == null || !current.shows(row)) {
            setMarkerActionStatus(tabText.inspectorFeedback(CompanionTabText.InspectorFeedback.NOT_VISIBLE));
            return;
        }
        long request = nativeSetInspectorWaypoint(ticket, inspectorPage, inspectorView, projection,
                row.first, row.second);
        if (request <= 0) {
            setMarkerActionStatus(tabText.inspectorFeedback(CompanionTabText.InspectorFeedback.UNAVAILABLE));
            return;
        }
        startMapWaypoint(request, false);
        mapWaypointNoticeCurrent = false;
        inspectorWaypointRequest = request;
        inspectorRequestTicket = ticket;
        setMarkerActionEnabled(false);
        setMarkerActionStatus(tabText.inspectorFeedback(CompanionTabText.InspectorFeedback.SETTING));
    }

    private void setMarkerActionStatus(String text) {
        setText(markerActionStatus, text);
        markerActionStatus.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void setMarkerActionEnabled(boolean enabled) {
        if (markerRows == null) return;
        for (int i = 1; i < markerRows.getChildCount(); i++)
            if (markerRows.getChildAt(i) instanceof Button) markerRows.getChildAt(i).setEnabled(enabled);
    }

    private void retireMarkerTicket() {
        if (inspectorTicket > 0) nativeRetireInspector(inspectorTicket);
        inspectorTicket = 0;
    }

    private void closeMarkerInspector() {
        if (markerPanel == null || markerPanel.getVisibility() != View.VISIBLE) return;
        markerPanel.setVisibility(View.GONE);
        retireMarkerTicket();
        mapPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        inspectorPage = inspectorView = 0;
        if (markerRows.getChildCount() > 1) markerRows.removeViews(1, markerRows.getChildCount() - 1);
        setText(markerSummary, "");
        setMarkerActionStatus("");
    }

    private Button mapControl(LinearLayout controls, String glyph, String description, int action) {
        Button control = button(glyph, () -> mapAction(action));
        control.setTextSize(21);
        control.setContentDescription(description);
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(dp(48), -2);
        if (controls.getOrientation() == LinearLayout.HORIZONTAL) {
            space.setMarginStart(dp(5));
        } else {
            space.bottomMargin = dp(5);
        }
        controls.addView(control, space);
        return control;
    }

    private void updateMapFrameState() {
        boolean world = state(STATE_MAP_WORLD);
        boolean inMenu = state(STATE_MAP_MENU);
        boolean hasFrame = nativeMapFrameTime != 0;
        updateMarkerInspector();
        boolean controls = mapInputReady;
        if (controls || !hasFrame) nativeMapView.setCropHeader(state(STATE_COMPANION_MAP) && !world);
        nativeMapView.setImportantForAccessibility(controls
                ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        String mapDescription = !controls ? null : tabText.mapGuide(inMenu ? CompanionTabText.MapGuide.MENU
                : world ? CompanionTabText.MapGuide.WORLD
                : districtMarkerSource() ? CompanionTabText.MapGuide.DISTRICT
                : CompanionTabText.MapGuide.GAME_MAP);
        if (!TextUtils.equals(nativeMapView.getContentDescription(), mapDescription))
            nativeMapView.setContentDescription(mapDescription);
        worldMapButton.setEnabled(controls && !inMenu);
        quickMenuButton.setEnabled(controls && !world);
        zoomInButton.setEnabled(controls && !inMenu);
        zoomOutButton.setEnabled(controls && !inMenu);
        boolean liveDistrict = displayedDistrictReady();
        centerMapButton.setEnabled(liveDistrict);
        if (mapFollowModeButton != null) {
            mapFollowModeButton.setVisibility(liveDistrict ? View.VISIBLE : View.GONE);
            mapFollowModeButton.setEnabled(liveDistrict);
        }
        selectMapButton.setVisibility(world ? View.VISIBLE : View.GONE);
        selectMapButton.setEnabled(controls);
        clearMapWaypoint.setVisibility(canClearMapWaypoint() ? View.VISIBLE : View.GONE);
        clearMapWaypoint.setEnabled(mapWaypointRequest == 0);
        // A missing/unready player marker also clears Following. That does not establish Browse.
        String follow = !liveDistrict ? ""
                : mapHoldAfterPan && nativeMapFrameTime > mapHoldNotBefore
                    && (nativeMapFrameDisplay & STATE_MAP_BROWSE_HELD) != 0
                    ? tabText.mapGuide(CompanionTabText.MapGuide.HELD)
                : (nativeMapFrameDisplay & STATE_MAP_FOLLOWING) != 0
                    ? tabText.mapGuide(CompanionTabText.MapGuide.FOLLOWING) : "";
        setText(mapFollow, follow);
        mapFollow.setVisibility(follow.isEmpty() ? View.GONE : View.VISIBLE);
        if (!hasFrame || !controls) {
            setText(nativeMapStatus, mapFrameStatus(hasFrame));
            nativeMapStatus.setBackgroundColor(hasFrame ? 0x99111019 : INK);
            nativeMapStatus.setVisibility(View.VISIBLE);
        } else {
            nativeMapStatus.setVisibility(View.GONE);
        }
    }

    private boolean displayedDistrictReady() {
        final int surface = STATE_MAP_WORLD | STATE_MAP_MENU | STATE_DISTRICT_READY;
        return mapInputReady && state(STATE_COMPANION_MAP) && (gameState & surface) == STATE_DISTRICT_READY &&
                nativeMapFramePage > 0 && nativeMapFrameView > 0 && nativeMapFrameProjection > 0 &&
                (nativeMapFrameDisplay & surface) == STATE_DISTRICT_READY;
    }

    private void toggleMapFollowMode() {
        updateMapInput(SystemClock.elapsedRealtime());
        if (!isolatedCompanionQa || !displayedDistrictReady() || !mapDemandPublished) return;
        final boolean hold = !mapHoldAfterPan;
        nativeMapView.cancelGesture();
        try {
            if (!nativeSetMapHoldAfterPan(hold)) return;
        } catch (UnsatisfiedLinkError unavailable) {
            return;
        }
        mapHoldAfterPan = hold;
        mapHoldNotBefore = SystemClock.elapsedRealtime();
        // No badge follows a queued policy change: wait for positively stamped Held again.
        nativeMapFrameDisplay &= ~STATE_MAP_BROWSE_HELD;
        updateMapFollowModeButton();
        updateMapFrameState();
    }

    private void updateMapFollowModeButton() {
        if (mapFollowModeButton == null) return;
        mapFollowModeButton.setSelected(mapHoldAfterPan);
        setText(mapFollowModeButton, mapHoldAfterPan ? "Hold" : "Auto");
        mapFollowModeButton.setContentDescription(mapHoldAfterPan
                ? "Hold map position after dragging. Tap for auto-follow."
                : "Auto-follow Kat after five seconds. Tap to hold the map after dragging.");
    }

    private boolean queueMapPan(float x, float y) {
        if (mapHoldAfterPan && displayedDistrictReady()) {
            return nativeMapHoldDrag(x, y, nativeMapFramePage, nativeMapFrameView,
                                     nativeMapFrameProjection);
        }
        return nativeMapDrag(x, y, true); // Auto and World preserve their original path.
    }

    // Only the Android host can confirm the companion is paused. A late frame, retained style
    // or an empty marker snapshot says nothing about whether the player paused the actual game.
    private String mapFrameStatus(boolean hasFrame) {
        if (mapHostPaused) return tabText.mapFeed(CompanionTabText.MapFeed.PAUSED);
        if (gameState < 0) return tabText.mapFeed(CompanionTabText.MapFeed.WAITING_DATA);
        if (mapTransitionRequest != 0) {
            if (!mapTransitionSettled) return tabText.mapFeed(CompanionTabText.MapFeed.SWITCHING);
            if (mapTransitionStatus > 0) return tabText.mapFeed(CompanionTabText.MapFeed.WAITING_NEW);
            if (mapTransitionStatus == -3) return tabText.mapFeed(CompanionTabText.MapFeed.TIMEOUT);
            if (mapTransitionStatus == -1) return tabText.mapFeed(CompanionTabText.MapFeed.UNAVAILABLE);
            // Canceled or no known page change: the guest may still have acted on a menu row.
            return tabText.mapFeed(CompanionTabText.MapFeed.REFRESHING);
        }
        if (hasFrame) return tabText.mapFeed(CompanionTabText.MapFeed.LAST_FRAME);
        if (mapFrameSeenThisVisit) return tabText.mapFeed(CompanionTabText.MapFeed.INTERRUPTED);
        return tabText.mapFeed(state(STATE_NATIVE_MAP) ? CompanionTabText.MapFeed.WAITING_FIRST
                : CompanionTabText.MapFeed.WAITING_GAME_MAP);
    }

    private void updateMapHeader() {
        boolean world = state(STATE_MAP_WORLD);
        boolean inMenu = state(STATE_MAP_MENU);
        String region = regionName();
        setText(areaStatus, world ? tabText.mapNav(CompanionTabText.MapNav.WORLD_MAP) : areaName());
        setText(mapRegion, world ? region : districtSubtitle(region));
        mapRegion.setVisibility(mapRegion.length() == 0 ? View.GONE : View.VISIBLE);
        setText(worldMapButton, tabText.mapNav(world ? CompanionTabText.MapNav.DISTRICT
                : CompanionTabText.MapNav.WORLD));
        worldMapButton.setContentDescription(tabText.mapNav(world ? CompanionTabText.MapNav.RETURN_DISTRICT
                : CompanionTabText.MapNav.WORLD_MAP));
        setText(quickMenuButton, compact() ? (inMenu ? "×" : "☰") :
                inMenu ? tabText.mapNav(CompanionTabText.MapNav.CLOSE_MENU)
                        : "☰  " + tabText.mapNav(CompanionTabText.MapNav.QUICK_MENU));
        quickMenuButton.setContentDescription(tabText.mapNav(inMenu ? CompanionTabText.MapNav.CLOSE_MAP_MENU
                : CompanionTabText.MapNav.QUICK_MENU));
    }

    private int mapMode() {
        return gameState < 0 ? 0 : gameState & (STATE_NATIVE_MAP | STATE_COMPANION_MAP |
                STATE_MAP_WORLD | STATE_MAP_MENU | STATE_DISTRICT_READY);
    }

    private void updateMapInput(long now) {
        if (mapWaypointNoticeCurrent && (mapTransitionRequest != 0 ||
                !state(STATE_NATIVE_MAP) || !state(STATE_DISTRICT_READY))) {
            // Keep polling the request, but do not carry its banner to another view.
            mapWaypointNoticeCurrent = false;
            setMapNoticeText("");
        }
        boolean wasSettled = mapTransitionSettled;
        boolean transitionEnded = settleMapTransition(now);
        boolean ready = mapTransitionRequest == 0 && tab == MAP_TAB && nativeMapVisible && state(STATE_NATIVE_MAP) &&
                CompanionUiState.freshFrame(nativeMapFrameTime, now, CompanionUiState.MAP_INPUT_MS) &&
                nativeMapFrameMode == mapMode() && isMapFrameCurrent(nativeMapFramePage, nativeMapFrameView);
        if (ready == mapInputReady && !transitionEnded && wasSettled == mapTransitionSettled) return;
        if (mapInputReady && !ready) nativeMapView.cancelGesture();
        mapInputReady = ready;
        updateMapFrameState();
    }

    private int mapViewIdentity() {
        return mapMode() & (STATE_COMPANION_MAP | STATE_MAP_WORLD | STATE_MAP_MENU);
    }

    private void mapAction(int action) {
        cancelMapObjective();
        mapAction(action, SystemClock.elapsedRealtime());
    }

    private boolean mapAction(int action, long now) {
        if (nativeMapFramePage != 0) updateMapInput(now);
        if (!mapInputReady) return false;
        if (action == MAP_CENTER && !displayedDistrictReady()) return false;
        mapInteractionUntil = now + MAP_INTERACTION_TAIL_MS;
        if (state(STATE_COMPANION_MAP)
                && (action == MAP_WORLD || action == MAP_MENU || action == MAP_BACK || action == MAP_SELECT)) {
            return beginMapTransition(action, nativeMapFramePage, nativeMapFrameView,
                    nativeMapFrameProjection, 0, 0, now);
        }
        return nativeAction(action); // Ordinary pause-map navigation keeps its controller path.
    }

    private boolean beginMapTransition(int action, long page, long view, long projection,
                                       float x, float y, long now) {
        if (mapTransitionRequest != 0 || page == 0 || view == 0 || projection == 0) return false;
        long request = nativeRequestMapTransition(action, page, view, projection, x, y);
        if (request == 0) return false;
        mapTransitionRequest = request;
        mapTransitionDeadline = now + MAP_TIMEOUT_MS;
        mapTransitionSettled = false;
        // Do not show the old frame as interactive, even if it was just drawn.
        retireMapPreviewRequest();
        updateMapInput(now);
        return true;
    }

    private boolean settleMapTransition(long now) {
        if (mapTransitionRequest == 0) return false;
        if (!mapTransitionSettled) {
            long[] result = nativeMapTransitionResult(mapTransitionRequest);
            boolean hasReply = result != null && result.length == 4 && result[0] != 0;
            if (!hasReply && now < mapTransitionDeadline) return false;
            if (!hasReply) nativeCancelMapTransition(mapTransitionRequest);
            mapTransitionStatus = hasReply ? result[0] : -3; // No ACK by our deadline.
            mapTransitionPage = hasReply ? result[1] : 0;
            mapTransitionView = hasReply ? result[2] : 0;
            mapTransitionProjection = hasReply ? result[3] : 0;
            mapTransitionSettledAt = now;
            mapTransitionSettled = true;
        }
        if (nativeMapFrameMode != mapMode() ||
                !CompanionUiState.freshFrame(nativeMapFrameTime, now, CompanionUiState.MAP_INPUT_MS) ||
                !isMapFrameCurrent(nativeMapFramePage, nativeMapFrameView)) return false;
        if (mapTransitionPage != 0 && mapTransitionView != 0 && mapTransitionProjection != 0
                && isMapFrameCurrent(mapTransitionPage, mapTransitionView)) {
            if (nativeMapFramePage != mapTransitionPage || nativeMapFrameView != mapTransitionView
                    || nativeMapFrameProjection < mapTransitionProjection) return false;
        } else if (nativeMapFrameTime <= mapTransitionSettledAt) {
            // A failure without a usable stamp, or a second hardware-driven transition,
            // requires a frame strictly newer than that reply, not the pre-command image.
            return false;
        }
        mapTransitionRequest = 0;
        return true;
    }

    private void cancelMapTransition() {
        if (mapTransitionRequest != 0 && !mapTransitionSettled)
            nativeCancelMapTransition(mapTransitionRequest);
        mapTransitionRequest = 0;
    }

    private void noteMapInteraction() {
        mapInteractionUntil = SystemClock.elapsedRealtime() + MAP_INTERACTION_TAIL_MS;
    }

    private void showMapWaypointNotice(String message, long until) {
        mapWaypointUntil = until;
        setMapNoticeText(message);
    }

    private void setMapNoticeText(String message) {
        setText(waypointConfirmation, message);
        waypointConfirmation.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private boolean canClearMapWaypoint() {
        return mapInputReady && state(STATE_DISTRICT_READY) && state(STATE_ACTIVE_WAYPOINT);
    }

    private void clearDisplayedMapWaypoint() {
        updateMapInput(SystemClock.elapsedRealtime());
        if (!canClearMapWaypoint() || mapWaypointRequest != 0) return;
        if (nativeMapFramePage == 0 || nativeMapFrameView == 0 || nativeMapFrameProjection == 0) {
            startMapWaypoint(0, true);
            return;
        }
        startMapWaypoint(nativeClearMapWaypoint(nativeMapFramePage, nativeMapFrameView,
                nativeMapFrameProjection), true);
    }

    private void startMapWaypoint(long request, boolean clear) {
        long now = SystemClock.elapsedRealtime();
        cancelMapObjective();
        mapWaypointNoticeCurrent = true;
        if (request == 0) {
            showMapWaypointNotice(tabText.mapWaypoint(CompanionTabText.MapWaypoint.UNAVAILABLE),
                    now + WAYPOINT_NOTICE_MS);
            return;
        }
        mapWaypointRequest = request;
        clearingMapWaypoint = clear;
        clearMapWaypoint.setEnabled(false);
        showMapWaypointNotice(tabText.mapWaypoint(clear ? CompanionTabText.MapWaypoint.CLEARING
                : CompanionTabText.MapWaypoint.SETTING), now + MAP_TIMEOUT_MS);
    }

    private void pollMapWaypoint(long now) {
        if (mapWaypointRequest == 0) {
            if (mapWaypointUntil != 0 && now >= mapWaypointUntil) {
                mapWaypointNoticeCurrent = false;
                showMapWaypointNotice("", 0);
            }
            return;
        }
        int result = nativeMapWaypointResult(mapWaypointRequest);
        if (result == 0 && now < mapWaypointUntil) return;
        boolean inspectorAction = inspectorWaypointRequest == mapWaypointRequest;
        if (inspectorAction) {
            if (inspectorRequestTicket == inspectorTicket && markerPanel.getVisibility() == View.VISIBLE)
                setMarkerActionStatus(tabText.inspectorFeedback(result > 0 ? CompanionTabText.InspectorFeedback.SET
                        : CompanionTabText.InspectorFeedback.NOT_CONFIRMED));
            inspectorWaypointRequest = inspectorRequestTicket = 0;
        }
        mapWaypointRequest = 0;
        clearMapWaypoint.setEnabled(true);
        setMarkerActionEnabled(true);
        String message;
        if (result > 0) {
            message = tabText.mapWaypoint(clearingMapWaypoint ? CompanionTabText.MapWaypoint.CLEARED
                    : CompanionTabText.MapWaypoint.SET);
            nextJournalSample = 0;
        } else if (result == -2) {
            message = tabText.mapWaypoint(CompanionTabText.MapWaypoint.NO_MARKER);
        } else {
            message = tabText.mapWaypoint(clearingMapWaypoint ? CompanionTabText.MapWaypoint.CLEAR_FAILED
                    : CompanionTabText.MapWaypoint.SET_FAILED);
        }
        if (mapWaypointNoticeCurrent) showMapWaypointNotice(message, now + WAYPOINT_NOTICE_MS);
        else showMapWaypointNotice("", 0);
    }

    private void showObjective() {
        cancelMapObjective();
        showPage(MAP_TAB);
        objectiveUntil = SystemClock.elapsedRealtime() + MAP_TIMEOUT_MS;
        objectiveReturningFrom = -1;
    }

    private void cancelMapObjective() {
        if (objectiveRequest != 0) {
            try { nativeCancelMapObjective(objectiveRequest); } catch (UnsatisfiedLinkError ignored) { }
        }
        objectiveRequest = objectivePage = objectiveUntil = 0;
        objectiveReturningFrom = -1;
    }

    private void finishMapObjective(String message, long now) {
        cancelMapObjective();
        if (mapWaypointRequest != 0) return;
        mapWaypointNoticeCurrent = false;
        showMapWaypointNotice(message, now + WAYPOINT_NOTICE_MS);
    }

    private void pollMapObjective(long now) {
        if (objectiveUntil == 0) return;
        if (now >= objectiveUntil) {
            finishMapObjective("Objective map timed out", now);
            return;
        }
        updateMapInput(now);
        if (objectivePage != 0 && ((nativeMapFramePage != 0 && nativeMapFramePage != objectivePage) ||
                !state(STATE_COMPANION_MAP))) {
            finishMapObjective("Objective action interrupted", now);
            return;
        }
        if (objectiveRequest != 0) {
            long result = nativeMapObjectiveResult(objectiveRequest);
            if (result < 0) {
                finishMapObjective(result == -3 ? "Objective map timed out" :
                        result == -2 ? "Objective action interrupted" : "Objective unavailable here", now);
            } else if (result > 0 && mapInputReady && state(STATE_DISTRICT_READY) &&
                    nativeMapFramePage == objectivePage && nativeMapFrameProjection >= result) {
                // The matching post-command guest frame, not the old district image, is visible.
                finishMapObjective("Objective action applied", now);
            }
            return; // The guest now owns its quick menu; never send a competing Back.
        }
        if (!state(STATE_COMPANION_MAP) || !mapInputReady || nativeMapFramePage == 0) return;
        objectivePage = nativeMapFramePage;
        if (state(STATE_DISTRICT_READY)) {
            objectiveRequest = nativeRequestMapObjective(objectivePage, nativeMapFrameView);
            if (objectiveRequest == 0) finishMapObjective("Objective unavailable here", now);
            else objectiveUntil = now + MAP_TIMEOUT_MS;
        } else if (state(STATE_MAP_WORLD) || state(STATE_MAP_MENU)) {
            int sourceView = mapViewIdentity();
            // Closing the quick menu may expose World before a second Back can return to District.
            if (sourceView != objectiveReturningFrom && mapAction(MAP_BACK, now))
                objectiveReturningFrom = sourceView;
        }
    }

    private void setNativeMapVisible(boolean visible) {
        if (nativeMapVisible == visible) return;
        nativeMapVisible = visible;
        retireMapPreviewRequest();
        nativeMapFrameTime = 0;
        nativeMapFramePage = nativeMapFrameView = nativeMapFrameProjection = 0;
        nativeMapFrameDisplay = 0;
        mapInteractionUntil = 0;
        cancelMapTransition();
        mapInputReady = false;
        nativeMapView.clearFrame();
        nativeMapStatus.setVisibility(View.VISIBLE);
        updateMapFrameState();
        updateMapHeader();
    }

    private void retireMapPreviewRequest() {
        if (nativeMapRequest == 0) return;
        nativeMapRequest = 0;
        try {
            nativeCancelMapPreviews();
        } catch (UnsatisfiedLinkError ignored) { }
    }

    private void pollNativeMap(long now) {
        if (nativeMapFrameTime != 0 && now - nativeMapFrameTime >= MAP_TIMEOUT_MS) {
            nativeMapFrameTime = 0;
            nativeMapView.clearFrame();
            nativeMapStatus.setVisibility(View.VISIBLE);
            updateMapFrameState();
            updateMapHeader();
        }
        int currentMode = mapMode();
        boolean dedicated = state(STATE_COMPANION_MAP);
        int width = dedicated ? nativeMapView.getWidth() : 0;
        int height = dedicated ? nativeMapView.getHeight() : 0;
        boolean crop = dedicated && !state(STATE_MAP_WORLD);
        // A size change retires only this capture, not the native map generation.
        if (nativeMapRequest != 0 &&
                (nativeMapRequestMode != currentMode || now - nativeMapRequestTime >= 1000 ||
                 nativeMapRequestWidth != width || nativeMapRequestHeight != height ||
                 nativeMapRequestCrop != crop))
            retireMapPreviewRequest();
        if (nativeMapLoading) return;
        if (nativeMapRequest == 0) {
            if (waitForIdleWorldCapture(now, currentMode)) return;
            Trace.beginSection("GR2MapRequest");
            try {
                nativeMapRequest = nativeRequestMapFrame(width, height, crop);
            } finally {
                Trace.endSection();
            }
            nativeMapRequestTime = now;
            nativeMapRequestMode = currentMode;
            nativeMapRequestWidth = width;
            nativeMapRequestHeight = height;
            nativeMapRequestCrop = crop;
            if (nativeMapRequest == 0) return;
        }
        long request = nativeMapRequest;
        int mode = nativeMapRequestMode;
        nativeMapLoading = true;
        frameWorker.execute(() -> {
            Bitmap bitmap = null;
            long[] stamp = new long[5];
            Trace.beginSection("GR2MapRead");
            try {
                bitmap = nativeMapFrame(request, stamp);
            } catch (RuntimeException | UnsatisfiedLinkError ignored) {
            } finally {
                Trace.endSection();
            }
            Bitmap result = bitmap;
            // An ordinary pause-map picture has no dedicated page/view stamp, but both paths
            // must carry a source timestamp, never the time the readback reached Java.
            long frameTime = stamp[0];
            handler.post(() -> publishMapFrame(request, mode, result, frameTime, stamp[1], stamp[2], stamp[3],
                    (int)stamp[4], SystemClock.elapsedRealtime()));
        });
    }

    private boolean waitForIdleWorldCapture(long now, int mode) {
        // World is an overview; District continues tracking Kat at the original cadence.
        // New views, touches and navigation transitions are not throttled.
        return state(STATE_MAP_WORLD) && nativeMapFrameMode == mode
                && !nativeMapView.gestureActive && now >= mapInteractionUntil && objectiveUntil == 0
                && mapTransitionRequest == 0
                && CompanionUiState.freshFrame(nativeMapFrameTime, now, WORLD_MAP_IDLE_CAPTURE_MS);
    }

    private static boolean isMapFrameCurrent(long page, long view) {
        return page == 0 || nativeMapFrameIsCurrent(page, view);
    }

    private void publishMapFrame(long request, int mode, Bitmap result, long frameTime, long page,
                                 long view, long projection, int display, long now) {
        nativeMapLoading = false;
        if (stopped || !nativeMapVisible || nativeMapRequest != request || result == null) return;
        nativeMapRequest = 0;
        if (mode != mapMode()) return;
        if (nativeMapRequestWidth > 0 && nativeMapRequestHeight > 0 &&
                (nativeMapRequestWidth != nativeMapView.getWidth() ||
                 nativeMapRequestHeight != nativeMapView.getHeight() ||
                 nativeMapRequestCrop != (state(STATE_COMPANION_MAP) && !state(STATE_MAP_WORLD)))) return;
        // Time spent waiting for the UI thread must not extend the life of a frame.
        if (!CompanionUiState.freshFrame(frameTime, now, CompanionUiState.MAP_INPUT_MS) ||
                !isMapFrameCurrent(page, view)) {
            updateMapInput(now);
            return;
        }
        boolean first = nativeMapFrameTime == 0 || nativeMapFrameMode != mode;
        if (!mapHoldAfterPan || frameTime <= mapHoldNotBefore) display &= ~STATE_MAP_BROWSE_HELD;
        boolean displayChanged = nativeMapFrameDisplay != display;
        nativeMapFrameMode = mode;
        nativeMapFrameDisplay = display;
        nativeMapFrameTime = frameTime;
        mapFrameSeenThisVisit = true;
        nativeMapFramePage = page;
        nativeMapFrameView = view;
        nativeMapFrameProjection = projection;
        Trace.beginSection("GR2MapPresent");
        try {
            nativeMapView.showFrame(result);
            // Carry the exact accepted preview ticket, including the ordinary pause map.
            // Native QA markers supply the owner; never infer it from current Java state.
            if (isolatedCompanionQa && request > 0 && Trace.isEnabled()) {
                Trace.beginSection("GR2MapPublishedTicket=" + request);
                Trace.endSection();
            }
            // Native's dedicated post-draw stamp and the UI acceptance sample both use
            // CLOCK_BOOTTIME ms. The ordinary pause-map receipt uses fallback time and has
            // no source identity. Only trace bounded ages of accepted dedicated frames.
            if ((mode & STATE_COMPANION_MAP) != 0 && page > 0 && view > 0 && projection > 0
                    && Trace.isEnabled()) {
                Trace.beginSection("GR2MapSourceAgeMs=" + (now - frameTime));
                Trace.endSection();
            }
            updateMapInput(now);
            if (displayChanged) updateMapFrameState();
            updateMarkerInspector(); // Page/view can change between two equally fresh district frames.
            if (first) updateMapHeader();
        } finally {
            Trace.endSection();
        }
    }

    private static Bitmap makePreviewBitmap(int width, int height, ByteBuffer pixels) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(pixels);
        return bitmap;
    }

    private final class NativeMapView extends ImageView {
        private final ScaleGestureDetector zoom;
        private final int touchSlop;
        private final RectF frameBounds = new RectF();
        private final Matrix placement = new Matrix();
        private float lastX, lastY, scale = 1, croppedTop;
        private long tapPage, tapView, tapProjection;
        private boolean tapWasQuickMenu;
        private boolean gestureActive, singleTouch, dragging, moved, cropHeader;

        NativeMapView() {
            super(CompanionPresentation.this.getContext());
            setScaleType(ScaleType.MATRIX);
            touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            zoom = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
                    endDrag();
                    scale = 1;
                    return true;
                }

                @Override public boolean onScale(ScaleGestureDetector detector) {
                    if (state(STATE_MAP_MENU)) return false;
                    scale *= detector.getScaleFactor();
                    if ((scale > 1.12f || scale < .89f) &&
                            nativeAction(scale > 1 ? MAP_ZOOM_IN : MAP_ZOOM_OUT)) scale = 1;
                    return true;
                }
            });
        }

        void showFrame(Bitmap frame) {
            Drawable previous = getDrawable();
            setImageBitmap(frame);
            Drawable current = getDrawable();
            if (previous == null || previous.getIntrinsicWidth() != current.getIntrinsicWidth() ||
                    previous.getIntrinsicHeight() != current.getIntrinsicHeight()) fitFrame();
        }

        void setCropHeader(boolean crop) {
            if (cropHeader == crop) return;
            cropHeader = crop;
            fitFrame();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            fitFrame();
        }

        private void fitFrame() {
            Drawable frame = getDrawable();
            if (frame == null || getWidth() == 0 || getHeight() == 0) return;
            cancelGesture(); // A resize or crop change invalidates the gesture's starting transform.
            int width = frame.getIntrinsicWidth(), height = frame.getIntrinsicHeight();
            // The Android header replaces the district title drawn in the top of the native frame.
            float trim = cropHeader ? height * .18f : 0;
            float fit = Math.min(1.25f * getWidth() / width, getHeight() / (height - trim));
            croppedTop = (getHeight() - (height - trim) * fit) / 2;
            placement.setScale(fit, fit);
            placement.postTranslate((getWidth() - width * fit) / 2,
                    croppedTop - trim * fit);
            setImageMatrix(placement);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!cropHeader) {
                super.onDraw(canvas);
                return;
            }
            int save = canvas.save();
            canvas.clipRect(0, croppedTop, getWidth(), getHeight());
            super.onDraw(canvas);
            canvas.restoreToCount(save);
        }

        void clearFrame() {
            cancelGesture();
            setImageDrawable(null);
        }

        private void cancelGesture() {
            if (!gestureActive) return;
            discardGestureMotion();
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            try {
                zoom.onTouchEvent(cancel);
            } finally {
                cancel.recycle();
            }
        }

        private void discardGestureMotion() {
            gestureActive = singleTouch = dragging = false;
            scale = 1;
            try {
                nativeCancelMapDrag();
            } catch (UnsatisfiedLinkError ignored) { }
        }

        private void endDrag() {
            if (dragging) nativeMapDrag(0, 0, false);
            singleTouch = false;
            dragging = false;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (nativeMapFramePage != 0) updateMapInput(SystemClock.elapsedRealtime());
            if (!mapInputReady) {
                cancelGesture();
                return false;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                cancelGesture();
                Drawable frame = getDrawable();
                if (frame == null) return false;
                frameBounds.set(frame.getBounds());
                getImageMatrix().mapRect(frameBounds);
                if (!insideVisibleFrame(event)) return false;
                cancelMapObjective();
                // Use what was under the player's finger before Kat or the map moved.
                tapPage = nativeMapFramePage;
                tapView = nativeMapFrameView;
                tapProjection = nativeMapFrameProjection;
                tapWasQuickMenu = state(STATE_MAP_MENU);
                gestureActive = true;
            } else if (!gestureActive) {
                // The frame may have recovered while fingers from the old gesture are still down.
                return true;
            }
            noteMapInteraction();
            zoom.onTouchEvent(event);
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    lastX = event.getX();
                    lastY = event.getY();
                    singleTouch = true;
                    moved = false;
                    break;
                case MotionEvent.ACTION_UP:
                    if (singleTouch && !moved && tapProjection != 0 && mapWaypointRequest == 0 &&
                            insideVisibleFrame(event) &&
                            Math.hypot(event.getX() - lastX, event.getY() - lastY) < touchSlop) {
                        float width = frameBounds.width();
                        float x = (event.getX() - frameBounds.centerX()) / width;
                        float y = (event.getY() - frameBounds.centerY()) / width;
                        if (tapWasQuickMenu && state(STATE_COMPANION_MAP) && state(STATE_MAP_MENU)) {
                            if (beginMapTransition(-1, tapPage, tapView, tapProjection, x, y,
                                    SystemClock.elapsedRealtime())) performClick();
                        } else if (!tapWasQuickMenu && state(STATE_DISTRICT_READY)) {
                            long request = nativeMapTap(tapProjection, x, y, dp(23) / width);
                            startMapWaypoint(request, false);
                            if (request != 0) performClick();
                        }
                    }
                    gestureActive = false;
                    endDrag();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    endDrag();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    discardGestureMotion();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!singleTouch || zoom.isInProgress() || event.getPointerCount() != 1) break;
                    float dx = event.getX() - lastX, dy = event.getY() - lastY;
                    if (!dragging && Math.hypot(dx, dy) < touchSlop) break;
                    moved = true;
                    if (state(STATE_COMPANION_MAP)) {
                        // The dedicated map owns continuous panning. Rejection means its view
                        // changed or cannot pan, not that the game should get a D-pad press.
                        if (state(STATE_MAP_MENU) ||
                                !queueMapPan(dx / frameBounds.width(), dy / frameBounds.width())) {
                            cancelGesture();
                            break;
                        }
                        dragging = true;
                    } else {
                        // A regular pause map uses the game's digital navigation instead.
                        int direction = Math.abs(dx) > Math.abs(dy) ? (dx > 0 ? MAP_LEFT : MAP_RIGHT)
                                                                : (dy > 0 ? MAP_UP : MAP_DOWN);
                        if (Math.max(Math.abs(dx), Math.abs(dy)) < dp(12) || !nativeAction(direction)) break;
                    }
                    lastX = event.getX();
                    lastY = event.getY();
                    break;
                default:
                    break;
            }
            return true;
        }

        private boolean insideVisibleFrame(MotionEvent event) {
            return frameBounds.contains(event.getX(), event.getY()) &&
                    CompanionUiState.visiblePoint(event.getX(), event.getY(), getWidth(),
                            getHeight(), cropHeader ? croppedTop : 0);
        }

        @Override public boolean performClick() {
            return super.performClick();
        }
    }

    private void showPage(int index) {
        showPage(index, "");
    }

    private void showMapMissionDetails() {
        if (tab != MAP_TAB || stopped || mapHostPaused) return;
        showPage(MISSIONS_TAB, mapMissionDetailsTarget);
    }

    private void showPage(int index, String missionFromMap) {
        if (index == tab) return;
        if (tab == GEAR_TAB) gearArtVisit++;
        clearMissionDetailsReveal();
        if (index == MISSIONS_TAB && !missionFromMap.isEmpty()) {
            missionDetailsFromMap = missionFromMap;
            missionDetailsNeedsScroll = true;
        }
        closeMissionSearch();
        if (index != MAP_TAB) {
            mapFrameSeenThisVisit = false;
            cancelMapObjective();
            mapWaypointRequest = 0;
            mapWaypointNoticeCurrent = false;
            showMapWaypointNotice("", 0);
            setNativeMapVisible(false);
        }
        if (index != CAMERA_TAB) {
            setCameraExpanded(false);
            leavePhotoReviewPage();
            smootherFraming = false;
            framingButton = null;
            retireCameraPreviewRequest();
            cameraPictureEpoch = 0;
            cameraFrameTime = 0;
            cameraFeedEpoch = 0;
            cameraFeedStatus = CameraFeedStatus.WAITING;
            nextCameraFrame = 0;
        }
        tab = index;
        updateViewfinderCommandAvailability();
        nextJournalSample = 0;
        updateMapDemand();
        mapPanel.setVisibility(tab == MAP_TAB ? View.VISIBLE : View.GONE);
        // Keep gauges on the other pages when their two-row layout would crowd out the map.
        boolean hideMapGauges = compactVerticalText() && availableWidth() < 270;
        brand.setVisibility(tab == MAP_TAB && (cleanMap || hideMapGauges) ? View.GONE : View.VISIBLE);
        scroll.setVisibility(tab == MAP_TAB ? View.GONE : View.VISIBLE);
        scroll.scrollTo(0, 0);
        body.removeAllViews();
        liveJournal = null;
        missionObjectiveButton = null;
        missionObjectiveText = null;
        objectiveHistoryToggle = null;
        earlierObjectives = null;
        missionWaypointNotice = null;
        missionTrackedWaypoint = null;
        missionWaypointButtons.clear();
        journalStatus = null;
        cameraPreview = null;
        cameraStatus = null;
        cameraPreviewSlot = cameraPreviewFrame = null;
        expandCameraButton = null;
        for (int i = 0; i < tabs.length; i++) styleTab(i, i == tab);
        if (tab == MISSIONS_TAB || tab == GEAR_TAB) {
            body.addView(heading(tabText.label(tab), 31));
            rule(body);
            journalStatus = label("", 13, MUTED);
            body.addView(journalStatus);
            if (tab == MISSIONS_TAB) {
                missionWaypointNotice = label("", 14, GOLD);
                missionWaypointNotice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                append(body, missionWaypointNotice, 6);
                missionTrackedWaypoint = label("", 14, GOLD);
                append(body, missionTrackedWaypoint, 6);
                updateMissionWaypointUi();
            }
            liveJournal = column();
            body.addView(liveJournal);
            renderLiveJournal();
        } else if (tab == CAMERA_TAB) {
            renderCamera();
        }
        if (!stopped && gameState >= 0) loadPageAssets(SystemClock.elapsedRealtime());
        updateState();
    }

    private void updateState() {
        updateMapFrameState();
        updateMapHeader();
        updateMapMission();
        updateTrackedMissionSummary();
        if (missionObjectiveButton != null)
            missionObjectiveButton.setEnabled(journalLive && gameState >= 0);
        updateCameraControls();
    }

    private void updateMetrics(String payload) {
        if (TextUtils.equals(payload, metricPayload)) return;
        metricPayload = payload;
        JSONArray values = null;
        String newArea = "";
        if (payload != null) {
            try {
                JSONObject metrics = new JSONObject(payload);
                newArea = metrics.optString("area");
                values = metrics.optJSONArray("values");
            } catch (JSONException ignored) { }
        }
        if (!area.equals(newArea)) {
            area = newArea;
            updateMapHeader();
        }
        healthGauge.update(metric(values, 0), metric(values, 1), true);
        gravityGauge.update(metric(values, 2), 100, false);
        specialGauge.update(metric(values, 3), metric(values, 4), false);
        liveGems = values == null ? -1 : values.optInt(5, -1);
        updateHeaderGems();
    }

    private static double metric(JSONArray values, int index) {
        return values == null ? -1 : values.optDouble(index, -1);
    }

    private void updateHeaderGems() {
        int amount = liveGems >= 0 ? liveGems : journal.optInt("gems", -1);
        boolean recorded = amount >= 0 && liveGems < 0 && !journalLive;
        String shown = amount < 0 ? "—" : String.format(Locale.US, "%,d", amount);
        setText(gemsValue, shown);
        gemsValue.setTextColor(recorded ? MUTED : GOLD);
        setStatDescription((LinearLayout) gemsValue.getParent(), "Gems",
                amount < 0 ? "unavailable" : recorded ? shown + " last recorded" : shown);
    }

    private String areaCode() {
        int separator = area.indexOf('_');
        return separator < 0 ? area : area.substring(0, separator);
    }

    private String areaName() {
        String code = areaCode();
        String name = missionText == null ? "" : missionText.optString("area." + code);
        if (!name.isEmpty()) return name;
        switch (code) {
            case "cc": return "Auldnoir";
            case "ed": return "Pleajeune";
            case "dt": return "Vendecentre";
            case "id": return "Endestria";
            default: return tabText.label(MAP_TAB);
        }
    }

    private String regionName() {
        switch (areaCode()) {
            case "cc": case "ed": case "dt": case "id": return "Hekseville";
            case "go": case "up": case "po": case "lo": return "Jirga Para Lhao";
            default: return "";
        }
    }

    private String districtSubtitle(String region) {
        return areaCode().equals("cc") ? "Old Town, " + region : region;
    }

    private void updateJournal(String payload) {
        boolean validPrefix = payload != null && payload.length() > 1 &&
                (payload.charAt(0) == '0' || payload.charAt(0) == '1');
        String data = validPrefix ? payload.substring(1) : journalPayload;
        JSONObject sample = null;
        if (validPrefix) {
            try {
                JSONObject parsed = data.equals(journalPayload) ? journal : new JSONObject(data);
                // The native sampler returns {} when the save database is unavailable.
                // A valid empty mission list still has fields, e.g. availableMissions: [].
                if (parsed.length() != 0) sample = parsed;
            } catch (JSONException invalid) {
                // Keep the prior snapshot, but never treat it as live after a failed read.
            }
        }
        boolean live = sample != null && payload.charAt(0) == '1';
        boolean freshnessChanged = journalLive != live;
        journalLive = live;
        if (!live) closeMissionSearch();
        objectiveHistory.observe(live && gameState >= 0 ? sample : null);
        validateUpgradeTargets(live && gameState >= 0 ? sample : null);
        if (!live || gameState < 0) clearLoadout();
        if (!live && compareFirst != null) clearInventoryComparison(true);
        if (sample == null || data.equals(journalPayload)) {
            if (freshnessChanged) {
                updateJournalStatus();
                updateMapMission();
                updateHeaderGems();
                if (tab == MISSIONS_TAB || tab == GEAR_TAB)
                    renderLiveJournal();
            }
            return;
        }
        JSONObject previous = journal;
        String oldTrackedSection = tab == MISSIONS_TAB ? trackedMissionOutsideReadyList() : "";
        journal = sample;
        journalPayload = data;
        if (!journal.has("waypointRevision") && waypointRevision == 0) {
            // Older samples had no revision; never trust one after a versioned observation.
            String raw = journal.optString("selectedMission");
            String selected = CompanionUiState.canonicalMissionId(raw);
            missionTrackedObserved = journal.opt("selectedMission") instanceof String &&
                    (raw.isEmpty() || !selected.isEmpty());
            if (missionTrackedObserved) trackedMission = selected;
        } else if (!applyWaypointObservation(journal, "waypointRevision")) {
            missionTrackedObserved = false;
        }
        updateJournalStatus();
        updateMapMission();
        updateHeaderGems();
        if (tab == MISSIONS_TAB) {
            if (freshnessChanged || (missionSearchOpen && missionSearchFieldsChanged(previous)) ||
                    activeMissionReported(previous) != activeMissionReported(journal) ||
                    (previous.optJSONArray("availableMissions") == null) !=
                            (journal.optJSONArray("availableMissions") == null) ||
                    journalChanged(previous, "CurrentMissionName", "ReadyMissionName",
                    "MissionReplay", "EventCheckPoint", "availableMissions") ||
                    !oldTrackedSection.equals(trackedMissionOutsideReadyList())) {
                refreshObservedMissions();
            } else {
                if (missionListTouch && (missionRefreshDeferred || journalChanged(previous,
                        "missionObjective", "selectedMission", "waypointRevision"))) {
                    missionRefreshDeferred = true;
                } else {
                    if (objectiveHistory.enabled || journalChanged(previous, "missionObjective")) updateMissionObjectiveText();
                    updateMissionWaypointUi();
                }
            }
        }
        boolean gearChanged = (tab == GEAR_TAB || compareFirst != null || loadoutCount() != 0) &&
                journalChanged(previous, "Level", "upgrades", "equipped", "talismans");
        if (gearChanged && compareFirst != null) validateInventoryComparison(inventorySnapshot());
        if (gearChanged && loadoutCount() != 0) validateLoadout(inventorySnapshot());
        // optString alone cannot distinguish an actual array/object from its text encoding.
        boolean gearStatusChanged = tab == GEAR_TAB && (powerUp
                ? (previous.optJSONObject("upgrades") == null) != (journal.optJSONObject("upgrades") == null) ||
                        journalCounter(previous, "Level") != journalCounter(journal, "Level")
                : !inventoryOpen && (previous.optJSONArray("equipped") == null) !=
                        (journal.optJSONArray("equipped") == null));
        // The Gear overview is live-only. Compare typed values: "2" is not a reported 2.
        boolean progressChanged = tab == GEAR_TAB && !powerUp && !inventoryOpen && live &&
                (journalCounter(previous, "ClearEpisodeNum") != journalCounter(journal, "ClearEpisodeNum") ||
                 journalCounter(previous, "ClearSideNum") != journalCounter(journal, "ClearSideNum") ||
                 (previous.optJSONArray("talismans") == null) != (journal.optJSONArray("talismans") == null));
        if (tab == GEAR_TAB && (gearChanged || gearStatusChanged || freshnessChanged || progressChanged))
            renderLiveJournal();
    }

    private boolean journalChanged(JSONObject previous, String... keys) {
        if ((previous.length() == 0) != (journal.length() == 0)) return true;
        for (String key : keys) if (!previous.optString(key).equals(journal.optString(key))) return true;
        return false;
    }

    private Set<String> readyMissions() {
        Set<String> ready = new LinkedHashSet<>();
        ready.add(CompanionUiState.journalMissionId(journal.optString("ReadyMissionName")));
        JSONArray available = journal.optJSONArray("availableMissions");
        if (available != null) {
            for (int i = 0; i < available.length(); i++)
                ready.add(CompanionUiState.canonicalMissionId(available.optString(i)));
        }
        ready.remove("");
        ready.remove(CompanionUiState.journalMissionId(journal.optString("CurrentMissionName")));
        return ready;
    }

    private boolean verifiedReadyMission(String mission) {
        JSONArray available = journal.optJSONArray("availableMissions");
        if (available == null) return false; // Missing is not a completed scan.
        for (int i = 0; i < available.length(); i++) {
            if (mission.equals(CompanionUiState.canonicalMissionId(available.optString(i)))) return true;
        }
        return false;
    }

    private String trackedMissionOutsideReadyList() {
        if (trackedMission.isEmpty()) return "";
        String current = CompanionUiState.journalMissionId(journal.optString("CurrentMissionName"));
        return trackedMissionOutsideReadyList(current, readyMissions());
    }

    private String trackedMissionOutsideReadyList(String current, Set<String> ready) {
        return !trackedMission.isEmpty() && !trackedMission.equals(current) &&
                (!ready.contains(trackedMission) || !missionFilter.includes(trackedMission)) ? trackedMission : "";
    }

    private String missionKind(String code) {
        if (CompanionUiState.canonicalMissionId(code).isEmpty()) return "Mission";
        if (code.startsWith("sm")) return "Side mission";
        if (code.startsWith("cm")) return "Challenge mission";
        String number = code.substring(code.length() - 2);
        return (code.startsWith("ep") ? "Episode " : "Mission ") + number;
    }

    private String missionLabel(String code) {
        if (missionText != null) {
            String title = missionText.optString(code);
            String alias = CompanionUiState.alternateMissionTitleId(code);
            if (title.isEmpty() && !alias.isEmpty()) title = missionText.optString(alias);
            if (!title.isEmpty()) return title;
        }
        if (code.startsWith("sm") || code.startsWith("cm")) return missionKind(code) + " " + code.substring(2);
        return missionKind(code);
    }

    private void updateMapMission() {
        String current = CompanionUiState.journalMissionId(journal.optString("CurrentMissionName"));
        String next = "";
        if (current.isEmpty() && trackedMission.isEmpty()) {
            Set<String> ready = readyMissions();
            if (!ready.isEmpty()) next = ready.iterator().next();
        }
        String selected = CompanionUiState.missionToShow(current, trackedMission, next);
        boolean liveDetails = journalLive && gameState >= 0 && !mapHostPaused &&
                (!current.isEmpty() || trackedMission.isEmpty() || missionTrackedObserved);
        String nextDetailsTarget = liveDetails ? selected : "";
        if (!mapMissionDetailsTarget.equals(nextDetailsTarget)) {
            cancelMissionDetailsPreDraw();
            missionDetailsNeedsScroll = false;
        }
        mapMissionDetailsTarget = nextDetailsTarget;
        boolean reported = activeMissionReported(journal);
        String context = !current.isEmpty() ? "Mission in progress" :
                !trackedMission.isEmpty() ? missionTrackedObserved ? "Tracked mission" : "Last recorded waypoint" :
                !next.isEmpty() ? "Ready to start" : "";
        setText(mapContext, !selected.isEmpty() && !journalLive ? "Last recorded mission" : context);
        mapContext.setVisibility(mapContext.length() == 0 ? View.GONE : View.VISIBLE);
        setText(mapMission, !selected.isEmpty() ? missionLabel(selected) :
                reported ? "No active mission" : "Waiting for mission data");
        String objective = current.isEmpty() ? "" : liveObjective();
        setText(mapObjective, objective);
        mapObjective.setVisibility(objective.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String liveObjective() {
        return journalLive ? journal.optString("missionObjective").trim() : "";
    }

    private void updateMissionObjectiveText() {
        if (missionObjectiveText == null) return;
        boolean showHistory = objectiveHistory.enabled && journalLive && gameState >= 0;
        String objective = showHistory ? objectiveHistory.current() : liveObjective();
        if (showHistory) objective = objective.isEmpty() ? "No current objective reported" : "Current: " + objective;
        setText(missionObjectiveText, objective);
        missionObjectiveText.setVisibility(objective.isEmpty() ? View.GONE : View.VISIBLE);
        if (objectiveHistoryToggle != null) {
            setText(objectiveHistoryToggle, showHistory ? "Hide objective history" : "Show objective history");
            objectiveHistoryToggle.setSelected(showHistory);
        }
        if (earlierObjectives != null) {
            String earlier = showHistory ? objectiveHistory.earlierText() : "";
            setText(earlierObjectives, earlier);
            earlierObjectives.setVisibility(earlier.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private void updateJournalStatus() {
        if (journalStatus == null) return;
        String message = journal.length() == 0 ? "Waiting for save data" :
                journalLive ? "" : "Showing last recorded progress";
        setText(journalStatus, message);
        journalStatus.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void renderLiveJournal() {
        if (liveJournal == null) return;
        cancelMissionAnchor();
        missionRefreshDeferred = false;
        cancelMissionDetailsPreDraw();
        if (!journalLive || gameState < 0) clearMissionDetailsReveal();
        ++missionSearchRender;
        liveJournal.removeAllViews();
        missionObjectiveButton = null;
        missionObjectiveText = null;
        objectiveHistoryToggle = null;
        earlierObjectives = null;
        missionWaypointButtons.clear();
        updateMissionWaypointUi();
        updateJournalStatus();
        if (journal.length() == 0) return;
        if (tab == MISSIONS_TAB) {
            if (missionSearchOpen && journalLive && gameState >= 0) {
                renderMissionSearch();
            } else {
                renderMissions();
            }
        }
        if (tab == GEAR_TAB) renderGear();
    }

    private static boolean activeMissionReported(JSONObject sample) {
        // The native journal omits this key when the string could not be read. Only a real empty
        // string reports no active mission; an unrecognized non-empty value is not equivalent.
        Object raw = sample.opt("CurrentMissionName");
        if (!(raw instanceof String)) return false;
        String value = (String) raw;
        return value.isEmpty() || !CompanionUiState.journalMissionId(value).isEmpty();
    }

    private static boolean readyListReported(JSONObject sample) {
        // Native publishes the array after a complete read, including [] for a verified empty list.
        JSONArray available = sample.optJSONArray("availableMissions");
        if (available == null) return false;
        for (int i = 0; i < available.length(); i++) {
            Object raw = available.opt(i);
            if (!(raw instanceof String) ||
                    CompanionUiState.canonicalMissionId((String) raw).isEmpty()) return false;
        }
        return true;
    }

    private void renderMissions() {
        String current = CompanionUiState.journalMissionId(journal.optString("CurrentMissionName"));
        boolean activeKnown = activeMissionReported(journal);
        Set<String> ready = readyMissions();
        if (!current.isEmpty()) {
            LinearLayout card = column();
            card.setPadding(dp(16), dp(12), dp(16), dp(12));
            card.setBackground(accentEdge(gradient(0xff342234, 0xff211b30), Gravity.LEFT, PINK, 3));
            String title = missionLabel(current);
            boolean replay = journalLive && gameState >= 0 &&
                    current.equals(CompanionUiState.journalMissionId(journal.optString("MissionReplay")));
            String progress = replay ? "Replay in progress" : "In progress";
            card.addView(label(title.equals(missionKind(current)) ? progress :
                    missionKind(current) + " · " + progress, 13, GOLD));
            card.addView(heading(title, 29));
            missionObjectiveText = label("", 14, PAPER);
            card.addView(missionObjectiveText);
            String checkpoint = journal.optString("EventCheckPoint");
            if (!checkpoint.isEmpty() && !checkpoint.equalsIgnoreCase("None")) {
                String checkpointLabel = checkpoint.contains(" ") ? "Checkpoint · " + checkpoint : "Checkpoint recorded";
                card.addView(label(checkpointLabel, 14, MUTED));
            }
            Button objective = button("Show objective on map", this::showObjective);
            missionObjectiveButton = objective;
            styleButton(objective, true);
            objective.setEnabled(journalLive && gameState >= 0);
            LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-2, -2);
            space.topMargin = dp(5);
            card.addView(objective, space);
            // Starting a tracked mission may keep or clear its waypoint in the guest.
            // Bind to the observed selection, not to the transition or localized title.
            card.addView(missionWaypointButton(current, title, true),
                    new LinearLayout.LayoutParams(-2, -2));
            if (journalLive && gameState >= 0) {
                objectiveHistoryToggle = button("", () -> {
                    if (!journalLive || gameState < 0 || !current.equals(
                            CompanionUiState.journalMissionId(journal.optString("CurrentMissionName")))) return;
                    objectiveHistory.setEnabled(!objectiveHistory.enabled);
                    objectiveHistory.observe(journal);
                    updateMissionObjectiveText();
                });
                card.addView(objectiveHistoryToggle, new LinearLayout.LayoutParams(-2, -2));
                earlierObjectives = label("", 14, MUTED);
                card.addView(earlierObjectives);
            }
            updateMissionObjectiveText();
            append(liveJournal, card, 14);
            revealMissionAfterLayout(current, card);
        } else if (!activeKnown) {
            append(liveJournal, label("Active mission unavailable", 15, MUTED), 13);
        }
        if (journalLive && gameState >= 0) append(liveJournal, searchControl("Search live missions", () -> {
            clearMissionDetailsReveal();
            missionSearchOpen = true;
            refreshMissionSearch();
        }), 8);
        boolean selectedOutsideList = !trackedMissionOutsideReadyList(current, ready).isEmpty();
        if (selectedOutsideList) {
            TextView title = label("Tracked mission", 13, GOLD);
            title.setTypeface(MEDIUM);
            append(liveJournal, title, 14);
            rule(liveJournal);
            appendReadyMission(trackedMission);
        }
        // A map jump must not silently change the user's ready-mission filter.
        if (journalLive && gameState >= 0 && !missionDetailsFromMap.equals(trackedMission) &&
                ready.contains(missionDetailsFromMap) && !missionFilter.includes(missionDetailsFromMap)) {
            append(liveJournal, label("From the map", 13, GOLD), 14);
            appendReadyMission(missionDetailsFromMap);
        }
        boolean readyListKnown = readyListReported(journal);
        if (!readyListKnown) {
            append(liveJournal, label("Ready missions unavailable", 15, MUTED), 13);
        }
        if (ready.isEmpty()) {
            if (readyListKnown && current.isEmpty() && !selectedOutsideList) {
                append(liveJournal, label(activeKnown ? "No missions in progress or ready to start" :
                        "No missions ready to start", 16, MUTED), 13);
            }
            return;
        }
        TextView title = label(readyListKnown ? "Ready to start" : "Reported mission", 13, GOLD);
        title.setTypeface(MEDIUM);
        append(liveJournal, title, 14);
        renderMissionFilters(ready);
        rule(liveJournal);
        boolean shown = false;
        for (String id : ready) {
            if (!missionFilter.includes(id)) continue;
            appendReadyMission(id);
            shown = true;
        }
        if (!shown) append(liveJournal, label("No ready missions in this filter", 14, MUTED), 10);
    }

    private void clearMissionDetailsReveal() {
        cancelMissionAnchor();
        missionListTouch = false;
        missionRefreshDeferred = false;
        missionDetailsFromMap = "";
        missionDetailsNeedsScroll = false;
        cancelMissionDetailsPreDraw();
    }

    private void cancelMissionDetailsPreDraw() {
        if (missionDetailsPreDraw != null && missionDetailsObserver.isAlive())
            missionDetailsObserver.removeOnPreDrawListener(missionDetailsPreDraw);
        missionDetailsPreDraw = null;
        missionDetailsObserver = null;
    }

    private void revealMissionAfterLayout(String id, View row) {
        if (!missionDetailsNeedsScroll || !missionDetailsFromMap.equals(id)) return;
        cancelMissionDetailsPreDraw();
        missionDetailsObserver = scroll.getViewTreeObserver();
        missionDetailsPreDraw = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (missionDetailsPreDraw != this) return true;
                cancelMissionDetailsPreDraw();
                missionDetailsNeedsScroll = false;
                if (stopped || tab != MISSIONS_TAB || !journalLive || mapHostPaused || gameState < 0 ||
                        !mapMissionDetailsTarget.equals(id) || row.getParent() != liveJournal) return true;
                Rect bounds = new Rect();
                row.getDrawingRect(bounds);
                scroll.offsetDescendantRectToMyCoords(row, bounds);
                scroll.scrollTo(0, bounds.top - scroll.getPaddingTop()); // Never request input/IME focus.
                return true;
            }
        };
        missionDetailsObserver.addOnPreDrawListener(missionDetailsPreDraw);
    }

    private void cancelMissionAnchor() {
        if (anchorPreDraw != null && anchorObserver.isAlive())
            anchorObserver.removeOnPreDrawListener(anchorPreDraw);
        anchorPreDraw = null;
        anchorObserver = null;
        missionAnchorId = "";
    }

    private int missionRowTop(View row) {
        Rect bounds = new Rect();
        row.getDrawingRect(bounds);
        scroll.offsetDescendantRectToMyCoords(row, bounds);
        return bounds.top;
    }

    private void refreshObservedMissions() {
        if (tab != MISSIONS_TAB || stopped || mapHostPaused || !journalLive || gameState < 0 ||
                missionSearchOpen || missionDetailsNeedsScroll) {
            renderLiveJournal();
            return;
        }
        if (missionListTouch) {
            missionRefreshDeferred = true;
            return;
        }
        String id = missionAnchorId;
        boolean active = missionAnchorActiveCard;
        int offset = missionAnchorOffset;
        int y = scroll.getScrollY();
        if (anchorPreDraw != null && y != missionAnchorScroll) id = "";
        if (id.isEmpty() && y > 0 && scroll.getHeight() > 0) {
            for (MissionWaypointButton control : missionWaypointButtons) {
                if (!(control.button.getParent() instanceof View)) continue;
                View row = (View) control.button.getParent();
                if (row.getParent() != liveJournal || row.getHeight() == 0) continue;
                int top = missionRowTop(row);
                if (top + row.getHeight() <= y || top >= y + scroll.getHeight()) continue;
                id = control.id;
                active = control.clearOnly;
                offset = top - y;
                break;
            }
        }
        renderLiveJournal();
        if (id.isEmpty()) return;
        for (MissionWaypointButton control : missionWaypointButtons) {
            if (!control.id.equals(id) || control.clearOnly != active) continue;
            View row = (View) control.button.getParent();
            missionAnchorId = id;
            missionAnchorActiveCard = active;
            missionAnchorOffset = offset;
            missionAnchorScroll = y;
            anchorObserver = scroll.getViewTreeObserver();
            anchorPreDraw = new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    if (anchorPreDraw != this) return true;
                    int relative = missionAnchorOffset, oldY = missionAnchorScroll;
                    cancelMissionAnchor();
                    if (!stopped && !mapHostPaused && journalLive && gameState >= 0 && tab == MISSIONS_TAB &&
                            !missionListTouch && !missionSearchOpen && !missionDetailsNeedsScroll &&
                            scroll.getScrollY() == oldY && row.getParent() == liveJournal)
                        scroll.scrollTo(0, missionRowTop(row) - relative);
                    return true;
                }
            };
            anchorObserver.addOnPreDrawListener(anchorPreDraw);
            break;
        }
    }

    // Unlike the live Missions home, this opt-in view must not use cached journal IDs or title aliases.
    private boolean missionSearchFieldsChanged(JSONObject previous) {
        for (String key : new String[]{"CurrentMissionName", "availableMissions", "selectedMission", "waypointRevision"}) {
            Object a = previous.opt(key), b = journal.opt(key);
            if (a == b) continue;
            if (a == null || b == null || a.getClass() != b.getClass() || !a.toString().equals(b.toString())) return true;
        }
        return false;
    }

    private void closeMissionSearch() {
        missionSearchOpen = false;
        missionQuery = "";
        missionLetterPage = missionResultPage = 0;
    }

    private void refreshMissionSearch() {
        renderLiveJournal();
        scroll.scrollTo(0, 0);
    }

    private Button searchControl(String text, Runnable action) {
        int render = missionSearchRender;
        return button(text, () -> {
            if (!stopped && render == missionSearchRender && tab == MISSIONS_TAB && journalLive && gameState >= 0)
                action.run();
        });
    }

    private void renderMissionSearch() {
        CompanionMissionSearch.Titles titles = id -> {
            Object title = missionText == null ? null : missionText.opt(id);
            return title instanceof String ? (String)title : "";
        };
        CompanionMissionSearch.Results results = CompanionMissionSearch.find(journalLive && gameState >= 0,
                journal, waypointRevision, trackedMission, titles, missionQuery);
        append(liveJournal, searchControl("Back to missions", () -> {
            closeMissionSearch();
            refreshMissionSearch();
        }), 2);
        append(liveJournal, heading("Search live missions", 22), 6);
        if (!results.readyKnown) append(liveJournal, label("Ready list unavailable", 13, MUTED), 2);
        append(liveJournal, label(missionQuery.isEmpty() ? "Tap letters from a mission name or ID." :
                "Starts with: " + missionQuery, 15, PAPER), 4);
        if (!missionQuery.isEmpty()) {
            LinearLayout edit = horizontal();
            edit.addView(searchControl("Undo letter", () -> {
                java.text.BreakIterator chars = java.text.BreakIterator.getCharacterInstance(Locale.ROOT);
                chars.setText(missionQuery);
                missionQuery = missionQuery.substring(0, chars.preceding(missionQuery.length()));
                missionLetterPage = missionResultPage = 0;
                refreshMissionSearch();
            }), weight());
            edit.addView(searchControl("Clear search", () -> {
                missionQuery = "";
                missionLetterPage = missionResultPage = 0;
                refreshMissionSearch();
            }), weight());
            append(liveJournal, edit, 2);
        }
        // No EditText or IME: touch search must leave the game window focused. Render a bounded
        // set of possible next letters from authorized titles only, including non-Latin titles.
        ArrayList<String> letters = new ArrayList<>(results.next);
        final int letterSize = 8, resultSize = 8;
        missionLetterPage = Math.min(missionLetterPage, Math.max(0, (letters.size() - 1) / letterSize));
        int firstLetter = missionLetterPage * letterSize;
        int columns = Math.max(1, Math.min(8, (int)(availableWidth() - 32) / 56));
        LinearLayout keys = null;
        for (int i = firstLetter; i < Math.min(firstLetter + letterSize, letters.size()); i++) {
            if ((i - firstLetter) % columns == 0) {
                keys = horizontal();
                append(liveJournal, keys, 2);
            }
            String letter = letters.get(i);
            Button key = searchControl(letter, () -> {
                missionQuery += letter;
                missionLetterPage = missionResultPage = 0;
                refreshMissionSearch();
            });
            key.setContentDescription("Add " + letter + " to mission search");
            keys.addView(key, weight());
        }
        if (letters.size() > letterSize) {
            int pages = (letters.size() + letterSize - 1) / letterSize;
            append(liveJournal, searchControl("More letters (" + (missionLetterPage + 1) + "/" + pages + ")", () -> {
                missionLetterPage = (missionLetterPage + 1) % pages;
                refreshMissionSearch();
            }), 2);
        }
        if (results.rows.isEmpty()) {
            append(liveJournal, label(missionQuery.isEmpty() ? "No live missions reported" :
                    "No live missions match this search", 15, MUTED), 6);
            return;
        }
        missionResultPage = Math.min(missionResultPage, (results.rows.size() - 1) / resultSize);
        int first = missionResultPage * resultSize;
        int end = Math.min(first + resultSize, results.rows.size());
        append(liveJournal, label("Showing " + (first + 1) + "–" + end + " of " + results.rows.size(), 13, GOLD), 6);
        for (int i = first; i < end; i++) {
            CompanionMissionSearch.Row row = results.rows.get(i);
            String status = row.current ? "Current" : row.ready ? "Ready" : "";
            if (row.selected) status = status.isEmpty() ? "Tracked" : status + " · Tracked";
            append(liveJournal, heading(row.title.isEmpty() ? row.id : row.title, 17), 4);
            append(liveJournal, label((row.title.isEmpty() ? "Title unavailable" : row.id) + " · " + status, 13, MUTED), 0);
            rule(liveJournal);
        }
        if (results.rows.size() > resultSize) {
            LinearLayout paging = horizontal();
            Button prev = searchControl("Previous results", () -> { --missionResultPage; refreshMissionSearch(); });
            Button next = searchControl("Next results", () -> { ++missionResultPage; refreshMissionSearch(); });
            prev.setEnabled(first > 0);
            next.setEnabled(end < results.rows.size());
            paging.addView(prev, weight());
            paging.addView(next, weight());
            append(liveJournal, paging, 4);
        }
    }

    private void renderMissionFilters(Set<String> ready) {
        var all = CompanionUiState.MissionFilter.ALL;
        var categories = EnumSet.noneOf(CompanionUiState.MissionFilter.class);
        for (String id : ready) categories.add(CompanionUiState.MissionFilter.category(id));
        if (categories.size() < 2 && missionFilter == all) return;
        categories.add(all);
        categories.add(missionFilter);
        final int columns = compact() ? 3 : 5;
        LinearLayout row = null;
        int count = 0;
        for (var filter : categories) {
            if (count++ % columns == 0) {
                row = horizontal();
                append(liveJournal, row, 4);
            }
            Button control = button(filter.label, () -> {
                if (missionFilter != filter) {
                    clearMissionDetailsReveal();
                    missionFilter = filter;
                    renderLiveJournal();
                }
            });
            styleButton(control, filter == missionFilter);
            control.setSelected(filter == missionFilter);
            control.setContentDescription("Filter ready missions: " + filter.label);
            row.addView(control, weight());
        }
    }

    private void appendReadyMission(String id) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info = column();
        String name = missionLabel(id);
        String kind = missionKind(id);
        info.addView(heading(name, 18));
        if (!name.equals(kind)) info.addView(label(kind, 13, MUTED));
        row.addView(info, weight());
        row.addView(missionWaypointButton(id, name, false), spacedButton());
        append(liveJournal, row, 3);
        revealMissionAfterLayout(id, row);
        rule(liveJournal);
    }

    private Button missionWaypointButton(String id, String name, boolean clearOnly) {
        Button button = button("", () -> {
            boolean tracked = id.equals(trackedMission);
            if (clearOnly && (!tracked || !id.equals(CompanionUiState.journalMissionId(
                    journal.optString("CurrentMissionName"))))) return;
            requestMissionWaypoint(id, tracked);
        });
        MissionWaypointButton control = new MissionWaypointButton(id, name, button, clearOnly);
        updateMissionWaypointButton(control, canRequestMissionWaypoint());
        missionWaypointButtons.add(control);
        return button;
    }

    private boolean canRequestMissionWaypoint() {
        return journalLive && gameState >= 0 && missionWaypointRequest == 0 && !missionRefreshDeferred;
    }

    private void updateMissionWaypointUi() {
        if (missionWaypointNotice == null || (missionListTouch && missionRefreshDeferred)) return;
        missionWaypointNotice.setVisibility(missionWaypointMessage.isEmpty() ? View.GONE : View.VISIBLE);
        setText(missionWaypointNotice, missionWaypointMessage);
        updateTrackedMissionSummary();
        boolean enabled = canRequestMissionWaypoint();
        for (MissionWaypointButton button : missionWaypointButtons) updateMissionWaypointButton(button, enabled);
    }

    private void updateTrackedMissionSummary() {
        if (missionTrackedWaypoint == null || (missionListTouch && missionRefreshDeferred)) return;
        boolean show = journalLive && gameState >= 0 && !mapHostPaused &&
                missionTrackedObserved && !trackedMission.isEmpty();
        setText(missionTrackedWaypoint, show ? "Tracked waypoint: " + missionLabel(trackedMission) : "");
        missionTrackedWaypoint.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void updateMissionWaypointButton(MissionWaypointButton control, boolean enabled) {
        boolean tracked = control.id.equals(trackedMission);
        String action = (tracked || control.clearOnly) ? "Clear waypoint" : "Set waypoint";
        boolean visible = !control.clearOnly || tracked;
        control.button.setVisibility(visible ? View.VISIBLE : View.GONE);
        setText(control.button, action);
        String description = visible ? action + " " + control.name : null;
        if (!TextUtils.equals(control.button.getContentDescription(), description))
            control.button.setContentDescription(description);
        control.button.setSelected(tracked);
        control.button.setEnabled(visible && enabled && (tracked || verifiedReadyMission(control.id)));
    }

    // Acknowledgements and journal samples share a monotonic sequence generated on the guest thread.
    private boolean applyWaypointObservation(JSONObject sample, String revisionKey) {
        Object revisionValue = sample.opt(revisionKey);
        Object selectedValue = sample.opt("selectedMission");
        if (!(revisionValue instanceof Integer || revisionValue instanceof Long) ||
                !(selectedValue instanceof String)) return false;
        long revision = ((Number) revisionValue).longValue();
        String selected = (String) selectedValue;
        if (revision <= 0 || (!selected.isEmpty() &&
                CompanionUiState.canonicalMissionId(selected).isEmpty())) return false;
        if (revision > waypointRevision) {
            waypointRevision = revision;
            trackedMission = selected;
            missionTrackedObserved = true;
        } else if (revision == waypointRevision && trackedMission.equals(selected)) {
            missionTrackedObserved = true;
        }
        return true;
    }

    private void requestMissionWaypoint(String mission, boolean clear) {
        if (!canRequestMissionWaypoint() || CompanionUiState.canonicalMissionId(mission).isEmpty() ||
                (!clear && !verifiedReadyMission(mission))) return;
        try {
            missionWaypointRequest = nativeRequestMissionWaypoint(mission, clear);
        } catch (UnsatisfiedLinkError unavailable) {
            missionWaypointRequest = 0;
        }
        if (missionWaypointRequest == 0) {
            missionWaypointMessage = "Waypoint unavailable";
            missionWaypointNoticeUntil = SystemClock.elapsedRealtime() + WAYPOINT_NOTICE_MS;
        } else {
            missionWaypointNoticeUntil = 0;
            clearingMissionWaypoint = clear;
            missionWaypointUntil = SystemClock.elapsedRealtime() + MAP_TIMEOUT_MS;
            missionWaypointMessage = clear ? "Clearing waypoint…" : "Setting waypoint…";
            handler.removeCallbacks(poll);
            handler.post(poll);
        }
        updateMissionWaypointUi();
    }

    private void pollMissionWaypoint(long now) {
        if (missionWaypointRequest == 0) {
            if (missionWaypointNoticeUntil != 0 && now >= missionWaypointNoticeUntil) {
                missionWaypointMessage = "";
                missionWaypointNoticeUntil = 0;
                updateMissionWaypointUi();
            }
            return;
        }
        if (missionWaypointUntil != 0 && now >= missionWaypointUntil) {
            cancelMissionWaypointBeforeCommit();
            missionWaypointUntil = 0;
        }
        String result = nativeMissionWaypointResult(missionWaypointRequest);
        // A timeout can retire queued work, but cannot undo a guest write already in progress.
        if (result == null) return;
        String oldTrackedSection = tab == MISSIONS_TAB ? trackedMissionOutsideReadyList() : "";
        boolean confirmed = false;
        if (result != null && !result.isEmpty()) {
            try {
                confirmed = applyWaypointObservation(new JSONObject(result), "revision");
            } catch (JSONException ignored) { }
        }
        missionWaypointRequest = 0;
        missionWaypointNoticeUntil = now + WAYPOINT_NOTICE_MS;
        if (confirmed) {
            missionWaypointMessage = clearingMissionWaypoint ? "Waypoint cleared" : "Waypoint set";
            nextJournalSample = 0;
            updateMapMission();
        } else {
            missionWaypointMessage = clearingMissionWaypoint ? "Could not clear the waypoint" :
                    "Mission waypoint unavailable here";
        }
        if (confirmed && tab == MISSIONS_TAB && (missionSearchOpen || !oldTrackedSection.equals(trackedMissionOutsideReadyList())))
            refreshObservedMissions();
        else
            updateMissionWaypointUi();
    }

    private void cancelMissionWaypointBeforeCommit() {
        if (missionWaypointRequest == 0) return;
        try {
            nativeCancelMissionWaypoint(missionWaypointRequest);
        } catch (UnsatisfiedLinkError ignored) { }
    }

    private void renderGear() {
        LinearLayout filters = horizontal();
        Button talismans = button("Talismans", () -> selectGear(false));
        Button upgrades = button("Power Up", () -> selectGear(true));
        styleButton(talismans, !powerUp);
        styleButton(upgrades, powerUp);
        talismans.setSelected(!powerUp);
        upgrades.setSelected(powerUp);
        filters.addView(talismans);
        filters.addView(upgrades, spacedButton());
        append(liveJournal, filters, 12);
        if (powerUp) {
            renderUpgrades();
        } else {
            append(liveJournal, button(inventoryOpen ? "Back to equipped" : "Browse inventory",
                    () -> showInventory(!inventoryOpen)), 7);
            if (inventoryOpen) renderInventory();
            else {
                renderTalismans();
                renderGearProgress();
            }
        }
    }

    private void renderGearProgress() {
        if (!journalLive || gameState < 0) return;
        int story = journalCounter(journal, "ClearEpisodeNum");
        int side = journalCounter(journal, "ClearSideNum");
        CompanionTalismanInventory inventory = inventorySnapshot();
        ArrayList<String> entries = new ArrayList<>(3);
        if (story >= 0) entries.add("Episode clears: " + story);
        if (side >= 0) entries.add("Side mission clears: " + side);
        // A full inventory describes items held now, not lifetime finds or unique collectibles.
        if (inventory.status == CompanionTalismanInventory.Status.AVAILABLE)
            entries.add("Talismans held: " + inventory.items.size());
        if (entries.isEmpty()) return;
        append(liveJournal, heading("Current progress", 18), 12);
        append(liveJournal, label(TextUtils.join("   ·   ", entries), 14, PAPER), 4);
    }

    private void selectGear(boolean upgrades) {
        if (upgrades) clearInventoryComparison(false);
        powerUp = upgrades;
        renderLiveJournal();
        scroll.scrollTo(0, 0);
    }

    private void renderTalismans() {
        JSONArray inventory = journal.optJSONArray("talismans");
        JSONArray equipped = journal.optJSONArray("equipped");
        if (equipped == null) {
            showMissingGearDetails("Equipped talisman data");
            return;
        }
        LinearLayout list = column();
        list.addView(heading("Equipped", 19));
        JSONObject current = null;
        int currentSlot = reportedEquippedSlot(equipped, selectedTalisman);
        for (int i = 0; i < SHAPES.length; i++) {
            final int socket = i;
            int slot = reportedEquippedSlot(equipped, i);
            JSONObject item = inventoryItem(inventory, slot);
            String name = item != null ? talismanName(item) : slot == 0 ? "Empty" :
                    slot < 0 ? "Unavailable" : talismanNumber(slot);
            String shape = SHAPES[i];
            if (i == selectedTalisman) current = item;
            Bitmap icon = item == null ? null : art(STONE_ART + i * ART_COLORS +
                    Math.max(0, Math.min(ART_COLORS - 1, item.optInt("color"))));
            Button row = gearRow(name, shape, icon, SHAPE_SYMBOLS[i], i == selectedTalisman, () -> {
                selectedTalisman = socket;
                renderLiveJournal();
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            rule(list);
        }
        LinearLayout detail = detailPanel();
        detail.addView(heading(current != null ? talismanName(current) : SHAPES[selectedTalisman] + " slot", 18));
        if (current != null) {
            detail.addView(label(current.optBoolean("protected") ? "Equipped · Protected" : "Equipped", 13, GOLD));
            renderTalismanSkills(detail, current.optJSONArray("skills"));
        } else {
            detail.addView(label(currentSlot == 0 ? "Empty" :
                    currentSlot < 0 ? "Unavailable" : talismanNumber(currentSlot), 14, MUTED));
        }
        append(liveJournal, detailLayout(list, detail), 12);
    }

    private void showMissingGearDetails(String subject) {
        append(liveJournal, label(subject + (journalLive ? " unavailable in this update" :
                " missing from last recorded data"), 15, MUTED), 10);
    }

    private static int reportedEquippedSlot(JSONArray equipped, int index) {
        // Native reports three slots, with integer 0 for empty and -1 for an unread slot.
        if (equipped.length() != SHAPES.length) return -1;
        Object raw = equipped.opt(index);
        if (!(raw instanceof Integer) && !(raw instanceof Long)) return -1;
        long value = ((Number) raw).longValue();
        return value >= 0 && value <= CompanionTalismanInventory.MAX_SLOTS ? (int) value : -1;
    }

    private static JSONObject inventoryItem(JSONArray inventory, int slot) {
        if (inventory == null || slot <= 0) return null;
        for (int i = 0; i < inventory.length(); ++i) {
            JSONObject item = inventory.optJSONObject(i);
            if (item != null && item.optInt("slot") == slot) return item;
        }
        return null;
    }

    private static String talismanNumber(int slot) {
        return String.format(Locale.US, "Talisman %03d", slot);
    }

    private String talismanName(JSONObject item) {
        JSONObject names = skillText == null ? null : skillText.optJSONObject("names");
        String fallback = talismanNumber(item.optInt("slot"));
        return names == null ? fallback : names.optString(Integer.toString(item.optInt("nameId")), fallback);
    }

    private void renderTalismanSkills(LinearLayout detail, JSONArray skills) {
        JSONObject texts = skillText == null ? null : skillText.optJSONObject("skills");
        boolean hasSkill = false;
        if (skills != null) for (int i = 0; i < skills.length(); i++) {
            int skill = skills.optInt(i);
            if (skill == 0) continue;
            hasSkill = true;
            JSONObject text = texts == null ? null : texts.optJSONObject(Integer.toString(skill));
            detail.addView(label(text == null ? "Skill " + skill : text.optString("name", "Skill " + skill), 14, PAPER));
            if (text != null && !text.optString("detail").isEmpty())
                detail.addView(label(text.optString("detail").replace('\n', ' '), 13, MUTED));
        }
        if (!hasSkill) detail.addView(label("No skill recorded", 14, MUTED));
    }

    private void showInventory(boolean show) {
        clearInventoryComparison(false);
        inventoryOpen = show;
        inventoryPicker = 0;
        inventorySelected = 0;
        refreshInventory();
    }

    private void refreshInventory() {
        renderLiveJournal();
        scroll.scrollTo(0, 0);
    }

    private CompanionTalismanInventory inventorySnapshot() {
        if (inventorySource != journal || inventoryModel == null) {
            inventorySource = journal;
            inventoryModel = CompanionTalismanInventory.fromJournal(journal);
        }
        return inventoryModel;
    }

    private String inventoryShapeName(int shape) {
        return shape >= 1 && shape <= SHAPES.length ? SHAPES[shape - 1] : "Shape " + shape;
    }

    private String inventorySkillName(int skill) {
        JSONObject skills = skillText == null ? null : skillText.optJSONObject("skills");
        JSONObject text = skills == null ? null : skills.optJSONObject(Integer.toString(skill));
        String name = text == null ? "" : text.optString("name");
        return name.isEmpty() ? "Skill " + skill : name;
    }

    private String inventoryName(CompanionTalismanInventory.Item item) {
        JSONObject names = skillText == null ? null : skillText.optJSONObject("names");
        return names == null || item.nameId == 0 ? "" : names.optString(Integer.toString(item.nameId));
    }

    private String inventoryState(CompanionTalismanInventory.Item item) {
        String state = item.worn == CompanionTalismanInventory.Worn.EQUIPPED ? "Equipped" :
                item.worn == CompanionTalismanInventory.Worn.NOT_EQUIPPED ? "Not equipped" :
                "Equipment status unknown";
        return item.protectedItem ? state + " · Protected" : state;
    }

    private Bitmap inventoryArt(CompanionTalismanInventory.Item item) {
        return item.hasKnownShape() && item.color >= 0 && item.color < ART_COLORS
                ? art(STONE_ART + (item.shape - 1) * ART_COLORS + item.color) : null;
    }

    private void chooseInventoryFilter(boolean shape, int value) {
        if (shape) inventoryShape = value;
        else inventorySkill = value;
        inventoryPage = inventoryPickerPage = inventoryPicker = 0;
        refreshInventory();
    }

    private void renderInventoryPicker(CompanionTalismanInventory inventory) {
        boolean shape = inventoryPicker == 1;
        liveJournal.addView(heading(shape ? "Filter by shape" : "Filter by skill", 19));
        boolean[] observed = new boolean[shape ? 16 : 256];
        for (CompanionTalismanInventory.Item item : inventory.items) {
            if (shape) observed[item.shape] = true;
            else for (int id : item.skills) observed[id] = true;
        }
        ArrayList<Integer> options = new ArrayList<>();
        options.add(0);
        for (int i = 1; i < observed.length; i++) if (observed[i]) options.add(i);
        int last = (options.size() - 1) / INVENTORY_PAGE_SIZE;
        inventoryPickerPage = Math.min(inventoryPickerPage, last);
        int start = inventoryPickerPage * INVENTORY_PAGE_SIZE;
        for (int n = start; n < Math.min(start + INVENTORY_PAGE_SIZE, options.size()); n++) {
            int id = options.get(n);
            String name = id == 0 ? (shape ? "All shapes" : "All skills") :
                    shape ? inventoryShapeName(id) : inventorySkillName(id);
            Button choice = button(name, () -> chooseInventoryFilter(shape, id));
            choice.setTag("inventory-option-" + id);
            boolean selected = (shape ? inventoryShape : inventorySkill) == id;
            choice.setSelected(selected);
            styleButton(choice, selected);
            append(liveJournal, choice, 4);
        }
        inventoryPager(true, last);
        append(liveJournal, button("Back to inventory", () -> {
            inventoryPicker = 0;
            refreshInventory();
        }), 7);
    }

    private void inventoryPager(boolean picker, int last) {
        if (last < 1) return;
        int current = picker ? inventoryPickerPage : inventoryPage;
        LinearLayout pages = horizontal();
        Button previous = button("Previous", () -> {
            if (picker) inventoryPickerPage--; else inventoryPage--;
            refreshInventory();
        });
        Button next = button("Next", () -> {
            if (picker) inventoryPickerPage++; else inventoryPage++;
            refreshInventory();
        });
        previous.setEnabled(current > 0);
        next.setEnabled(current < last);
        pages.addView(previous, weight());
        pages.addView(next, weight());
        append(liveJournal, pages, 7);
        append(liveJournal, label("Page " + (current + 1) + " of " + (last + 1), 13, MUTED), 2);
    }

    private void clearInventoryComparison(boolean expired) {
        if (compareFirst != null) inventorySelected = 0;
        compareFirst = compareSecond = null;
        compareExpired = expired;
    }

    private static boolean sameInventoryItem(CompanionTalismanInventory.Item a,
            CompanionTalismanInventory.Item b) {
        // Slot, shape and skill lanes are encoded in the fingerprint. Also check observed
        // name and color; equipping or protecting the same item is not a replacement.
        return a != null && b != null && a.fingerprint == b.fingerprint &&
                a.color == b.color && a.nameId == b.nameId;
    }

    private static boolean inventoryContains(CompanionTalismanInventory inventory,
            CompanionTalismanInventory.Item selection) {
        if (selection == null || inventory.status != CompanionTalismanInventory.Status.AVAILABLE)
            return false;
        for (CompanionTalismanInventory.Item current : inventory.items)
            if (sameInventoryItem(current, selection)) return true;
        return false;
    }

    private void validateInventoryComparison(CompanionTalismanInventory inventory) {
        if (compareFirst != null && (!journalLive || !inventoryContains(inventory, compareFirst) ||
                (compareSecond != null && !inventoryContains(inventory, compareSecond))))
            clearInventoryComparison(true);
    }

    private void chooseForComparison(CompanionTalismanInventory.Item item,
            CompanionTalismanInventory.Item expectedFirst, long renderEpoch) {
        CompanionTalismanInventory snapshot = inventorySnapshot();
        // A queued click from a detached row cannot change the meaning of its action.
        if (stopped || tab != GEAR_TAB || powerUp || !inventoryOpen ||
                inventoryRenderEpoch != renderEpoch || compareFirst != expectedFirst) return;
        if (!journalLive || !inventoryContains(snapshot, item) ||
                (compareFirst != null && !inventoryContains(snapshot, compareFirst))) {
            clearInventoryComparison(true);
        } else if (compareFirst == null) {
            compareFirst = item;
            compareExpired = false;
            inventorySelected = 0;
        } else if (compareFirst.slot != item.slot) {
            compareSecond = item;
            inventorySelected = 0;
        }
        refreshInventory();
    }

    private String comparisonItemName(CompanionTalismanInventory.Item item) {
        String name = inventoryName(item);
        return name.isEmpty() ? talismanNumber(item.slot) : name + " (slot " + item.slot + ")";
    }

    private void comparisonSkills(LinearLayout panel, String group, java.util.List<Integer> ids) {
        panel.addView(heading(group, 16));
        if (ids.isEmpty()) panel.addView(label("None", 14, MUTED));
        for (int i = 0; i < ids.size();) {
            int id = ids.get(i), count = 1;
            while (i + count < ids.size() && ids.get(i + count) == id) count++;
            String name = inventorySkillName(id);
            String fallback = "Skill " + id;
            String entry = name.equals(fallback) ? name : name + " (" + fallback + ")";
            panel.addView(label(count > 1 ? entry + " \u00d7" + count : entry, 14, PAPER));
            i += count;
        }
    }

    private void renderInventoryComparison(CompanionTalismanComparison diff) {
        LinearLayout panel = detailPanel();
        panel.addView(heading("Compare talismans", 20));
        panel.addView(label("First: " + comparisonItemName(diff.first), 15, PAPER));
        panel.addView(label("Second: " + comparisonItemName(diff.second), 15, PAPER));
        String shape = diff.shapeRelation == CompanionTalismanComparison.ShapeRelation.UNKNOWN ?
                "Shape match unverified" : diff.shapeRelation == CompanionTalismanComparison.ShapeRelation.SAME ?
                "Same shape: " + inventoryShapeName(diff.first.shape) :
                "Different shapes: " + inventoryShapeName(diff.first.shape) + " / " + inventoryShapeName(diff.second.shape);
        panel.addView(label(shape, 14, MUTED));
        comparisonSkills(panel, "Shared skills", diff.shared);
        comparisonSkills(panel, "Lost (first only)", diff.lost);
        comparisonSkills(panel, "Gained (second only)", diff.gained);
        append(liveJournal, panel, 6);
        append(liveJournal, button("Choose another talisman", () -> {
            compareSecond = null;
            refreshInventory();
        }), 6);
        append(liveJournal, button("End comparison", () -> {
            clearInventoryComparison(false);
            refreshInventory();
        }), 6);
    }

    private void renderInventoryDetail(CompanionTalismanInventory.Item item) {
        String name = inventoryName(item);
        LinearLayout detail = detailPanel();
        detail.addView(heading(name.isEmpty() ? talismanNumber(item.slot) : name, 20));
        detail.addView(label("Slot " + item.slot + " · " + inventoryShapeName(item.shape), 14, PAPER));
        detail.addView(label(inventoryState(item), 14, GOLD));
        if (name.isEmpty()) detail.addView(label("Item name unavailable", 13, MUTED));
        if (inventoryArt(item) == null) detail.addView(label("Item art unavailable", 13, MUTED));
        renderTalismanSkills(detail, new JSONArray(item.skills));
        append(liveJournal, detail, 9);
        final long renderEpoch = inventoryRenderEpoch;
        final CompanionTalismanInventory.Item first = compareFirst;
        // Comparing and building a plan are separate tasks; don't add more controls while comparing.
        if (first == null && liveLoadout() && canPlanItem(item)) {
            int shape = item.shape - 1;
            CompanionTalismanInventory.Item prior = loadout[shape];
            boolean remove = sameInventoryItem(prior, item);
            String action = remove ? "Remove from loadout" : prior == null ? "Add to loadout" :
                    "Replace planned " + SHAPES[shape] + " (slot " + prior.slot + ")";
            append(liveJournal, button(action, () -> {
                if (!canEditLoadout(renderEpoch) || loadout[shape] != prior ||
                        inventorySelected != item.fingerprint || !inventoryContains(inventorySnapshot(), item)) return;
                loadout[shape] = remove ? null : item;
                if (loadoutCount() == 0) clearLoadout();
                inventorySelected = 0;
                refreshInventory();
            }), 6);
        }
        if (journalLive && (first == null || item.slot != first.slot)) {
            append(liveJournal, button(first == null ? "Compare with another talisman" :
                    "Compare to first talisman", () -> chooseForComparison(item, first, renderEpoch)), 6);
        }
        append(liveJournal, button("Back to inventory", () -> {
            inventorySelected = 0;
            refreshInventory();
        }), 7);
    }

    private int loadoutCount() {
        int count = 0;
        for (CompanionTalismanInventory.Item item : loadout) if (item != null) count++;
        return count;
    }

    private void clearLoadout() {
        java.util.Arrays.fill(loadout, null);
        loadoutName = 0;
        loadoutExpanded = false;
    }

    private boolean liveLoadout() {
        // A journal generation is a title/session boundary, not a durable save identity.
        return !stopped && journalLive && gameState >= 0 && observedJournalGeneration > 0;
    }

    private boolean canEditLoadout(long epoch) {
        return liveLoadout() && tab == GEAR_TAB && inventoryOpen && !powerUp &&
                compareFirst == null && inventoryRenderEpoch == epoch;
    }

    private static boolean canPlanItem(CompanionTalismanInventory.Item item) {
        return item.hasKnownShape() && (item.worn != CompanionTalismanInventory.Worn.EQUIPPED ||
                item.socket == item.shape - 1);
    }

    private void validateLoadout(CompanionTalismanInventory inventory) {
        if (!liveLoadout() || inventory.status != CompanionTalismanInventory.Status.AVAILABLE) {
            clearLoadout();
            return;
        }
        for (int i = 0; i < loadout.length; i++) {
            if (loadout[i] == null) continue;
            boolean found = false;
            for (CompanionTalismanInventory.Item current : inventory.items) {
                if (sameInventoryItem(loadout[i], current) && canPlanItem(current)) {
                    found = true;
                    break;
                }
            }
            if (!found) loadout[i] = null;
        }
        if (loadoutCount() == 0) clearLoadout();
    }

    private void renderLoadout(long epoch) {
        int count = loadoutCount();
        if (count == 0) return;
        append(liveJournal, button((loadoutExpanded ? "Hide loadout: " : "View loadout: ") +
                LOADOUT_NAMES[loadoutName] + " (" + count + "/3)", () -> {
            if (!canEditLoadout(epoch)) return;
            loadoutExpanded = !loadoutExpanded;
            refreshInventory();
        }), 4);
        if (!loadoutExpanded) return;
        LinearLayout plan = detailPanel();
        plan.addView(label("Session bookmarks only. Nothing is equipped.", 14, MUTED));
        for (int i = 0; i < loadout.length; i++)
            append(plan, label(SHAPES[i] + ": " + (loadout[i] == null ? "Not planned" :
                    comparisonItemName(loadout[i])), 15, PAPER), 4);
        append(plan, button("Change plan name", () -> {
            if (!canEditLoadout(epoch)) return;
            loadoutName = (loadoutName + 1) % LOADOUT_NAMES.length;
            refreshInventory();
        }), 4);
        append(plan, button("Clear loadout", () -> {
            if (!canEditLoadout(epoch)) return;
            clearLoadout();
            refreshInventory();
        }), 4);
        append(liveJournal, plan, 6);
    }

    private void renderInventory() {
        inventoryRenderEpoch++;
        CompanionTalismanInventory inventory = inventorySnapshot();
        validateInventoryComparison(inventory);
        if (compareExpired)
            append(liveJournal, label("Comparison cleared. Choose two talismans from the live inventory.", 14, MUTED), 6);
        if (compareSecond != null) {
            CompanionTalismanComparison diff = CompanionTalismanComparison.compare(inventory,
                    compareFirst.slot, compareSecond.slot);
            if (diff.status == CompanionTalismanComparison.Status.AVAILABLE) {
                renderInventoryComparison(diff);
                return;
            }
            clearInventoryComparison(true);
        }
        if (inventory.status != CompanionTalismanInventory.Status.AVAILABLE) {
            inventorySelected = 0;
            String reason = inventory.status == CompanionTalismanInventory.Status.INVALID
                    ? "Inventory sample incomplete or invalid" : "Waiting for inventory data";
            append(liveJournal, label(reason, 15, MUTED), 10);
            return;
        }
        if (compareFirst != null) {
            append(liveJournal, label("First: " + comparisonItemName(compareFirst) +
                    ". Choose a different talisman to compare.", 15, PAPER), 6);
            append(liveJournal, button("Cancel comparison", () -> {
                clearInventoryComparison(false);
                refreshInventory();
            }), 4);
        }
        if (inventorySelected != 0) {
            for (CompanionTalismanInventory.Item item : inventory.items) {
                if (item.fingerprint == inventorySelected) {
                    renderInventoryDetail(item);
                    return;
                }
            }
            inventorySelected = 0;
            append(liveJournal, label("The selected talisman changed or is no longer recorded.", 14, MUTED), 8);
        }
        if (inventory.items.isEmpty()) {
            inventoryPage = 0;
            append(liveJournal, label("No talismans recorded in inventory", 15, MUTED), 10);
            return;
        }
        if (inventoryPicker != 0) {
            renderInventoryPicker(inventory);
            return;
        }
        liveJournal.addView(heading("Inventory", 19));
        if (compareFirst == null && liveLoadout()) renderLoadout(inventoryRenderEpoch);
        append(liveJournal, button("Shape: " + (inventoryShape == 0 ? "All" : inventoryShapeName(inventoryShape)),
                () -> { inventoryPicker = 1; inventoryPickerPage = 0; refreshInventory(); }), 4);
        append(liveJournal, button("Skill: " + (inventorySkill == 0 ? "All" : inventorySkillName(inventorySkill)),
                () -> { inventoryPicker = 2; inventoryPickerPage = 0; refreshInventory(); }), 4);
        var rows = inventory.filter(inventoryShape, inventorySkill);
        int last = Math.max(0, rows.size() - 1) / INVENTORY_PAGE_SIZE;
        inventoryPage = Math.max(0, Math.min(inventoryPage, last));
        int begin = inventoryPage * INVENTORY_PAGE_SIZE;
        String count = rows.isEmpty() ? "No matches for these filters" :
                (begin + 1) + "–" + Math.min(rows.size(), begin + INVENTORY_PAGE_SIZE) +
                " of " + rows.size() + (rows.size() == 1 ? " talisman" : " talismans");
        append(liveJournal, label(count, 14, MUTED), 6);
        for (int i = begin; i < Math.min(rows.size(), begin + INVENTORY_PAGE_SIZE); i++) {
            CompanionTalismanInventory.Item item = rows.get(i);
            String name = inventoryName(item);
            String meta = "Slot " + item.slot + " · " + inventoryShapeName(item.shape) +
                    " · " + inventoryState(item);
            Button row = gearRow(name.isEmpty() ? talismanNumber(item.slot) : name, meta,
                    inventoryArt(item), item.hasKnownShape() ? SHAPE_SYMBOLS[item.shape - 1] : "",
                    false, () -> { inventorySelected = item.fingerprint; refreshInventory(); });
            row.setTag("inventory-slot-" + item.slot);
            append(liveJournal, row, 2);
        }
        inventoryPager(false, last);
    }

    private static int journalCounter(JSONObject row, String key) {
        Object raw = row == null ? null : row.opt(key);
        if (!(raw instanceof Number)) return -1;
        double n = ((Number) raw).doubleValue();
        // Same accepted range as native DatabaseNumber; optInt would coerce strings and round.
        return n >= 0 && n <= 100000000 && Math.floor(n) == n ? (int) n : -1;
    }

    private void validateUpgradeTargets(JSONObject liveSample) {
        JSONObject upgrades = liveSample == null ? null : liveSample.optJSONObject("upgrades");
        for (int i = 0; i < upgradeTargets.length; i++) {
            UpgradeTarget target = upgradeTargets[i];
            if (target == null) continue;
            JSONObject row = upgrades == null ? null : upgrades.optJSONObject(UPGRADE_KEYS[i]);
            if (journalCounter(row, "level") != target.level || journalCounter(row, "cap") != target.cap)
                upgradeTargets[i] = null;
        }
    }

    private boolean mayChangeUpgradePlan(long epoch) {
        return !stopped && tab == GEAR_TAB && powerUp && epoch == upgradeRenderEpoch &&
                journalLive && gameState >= 0;
    }

    private void renderUpgrades() {
        final long epoch = ++upgradeRenderEpoch;
        JSONObject upgrades = journal.optJSONObject("upgrades");
        if (upgrades == null) {
            showMissingGearDetails("Upgrade data");
            return;
        }
        LinearLayout list = column();
        list.addView(heading(journalCounter(journal, "Level") >= 0 ?
                "Base level " + number(journal, "Level") : "Upgrades", 19));
        for (int i = 0; i < UPGRADE_KEYS.length; i++) {
            final int category = i;
            JSONObject upgrade = upgrades.optJSONObject(UPGRADE_KEYS[i]);
            int current = journalCounter(upgrade, "level");
            String level = current >= 0 ? "Lv. " + current : "Unavailable";
            if (upgradeTargets[i] != null) level += " (planned)";
            Button row = gearRow(UPGRADE_NAMES[i], level, art(UPGRADE_ART + i), "", i == selectedUpgrade, () -> {
                selectedUpgrade = category;
                renderLiveJournal();
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            rule(list);
        }
        LinearLayout detail = detailPanel();
        detail.addView(heading(UPGRADE_NAMES[selectedUpgrade], 18));
        final int category = selectedUpgrade;
        JSONObject selected = upgrades.optJSONObject(UPGRADE_KEYS[category]);
        final int level = journalCounter(selected, "level"), cap = journalCounter(selected, "cap");
        boolean verified = level >= 0 && cap >= level;
        String progress = verified ? "Level " + level + " / " + cap :
                level < 0 ? "Level unavailable" : cap < 0 ? "Level " + level + " / cap unavailable" :
                "Inconsistent level and cap";
        detail.addView(label(progress, 14, GOLD));
        detail.addView(label(UPGRADE_DETAILS[selectedUpgrade], 14, MUTED));
        if (verified && level == cap) {
            append(detail, label("At current cap", 14, MUTED), 6);
        } else if (verified) {
            append(detail, label("Cost not available", 14, MUTED), 6);
            if (journalLive && gameState >= 0) {
                boolean marked = upgradeTargets[category] != null;
                append(detail, button(marked ? "Remove from plan" : "Mark next upgrade", () -> {
                    if (!mayChangeUpgradePlan(epoch)) return;
                    upgradeTargets[category] = marked ? null : new UpgradeTarget(level, cap);
                    renderLiveJournal();
                }), 6);
            } else {
                append(detail, label("Connect to live gameplay to plan", 14, MUTED), 6);
            }
        }
        append(liveJournal, detailLayout(list, detail), 12);
        LinearLayout plan = null;
        for (int i = 0; i < upgradeTargets.length; ++i) {
            UpgradeTarget target = upgradeTargets[i];
            if (target == null) continue;
            if (plan == null) {
                plan = detailPanel();
                plan.addView(heading("Planned upgrades", 18));
                plan.addView(label("For this session only. No gems spent.", 14, MUTED));
            }
            append(plan, label(UPGRADE_NAMES[i] + ": Level " + (target.level + 1), 15, GOLD), 4);
        }
        if (plan != null) {
            append(plan, button("Clear plan", () -> {
                if (!mayChangeUpgradePlan(epoch)) return;
                validateUpgradeTargets(null);
                renderLiveJournal();
            }), 6);
            append(liveJournal, plan, 10);
        }
    }

    private LinearLayout detailLayout(LinearLayout list, LinearLayout detail) {
        LinearLayout layout = compact() ? column() : horizontal();
        if (compact()) {
            layout.addView(list);
            append(layout, detail, 11);
        } else {
            layout.addView(list, weight());
            LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(0, -2, .72f);
            space.setMarginStart(dp(14));
            layout.addView(detail, space);
        }
        return layout;
    }

    private LinearLayout detailPanel() {
        LinearLayout detail = column();
        detail.setPadding(dp(12), dp(10), dp(12), dp(10));
        detail.setBackground(accentEdge(new ColorDrawable(PANEL), Gravity.TOP, GOLD, 1));
        return detail;
    }

    private Button gearRow(String name, String meta, Bitmap art, String symbol, boolean selected, Runnable action) {
        String prefix = art == null && !symbol.isEmpty() ? symbol + "  " : "";
        Button row = button(prefix + name + "\n" + meta, action);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setSelected(selected);
        row.setContentDescription(name + ", " + meta);
        SpannableString styled = new SpannableString(row.getText());
        int start = styled.length() - meta.length();
        styled.setSpan(new ForegroundColorSpan(MUTED), start, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        styled.setSpan(new RelativeSizeSpan(.8f), start, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        row.setText(styled);
        int color = selected ? SELECTED : INK;
        row.setBackground(states(selected ?
                accentEdge(new ColorDrawable(color), Gravity.LEFT, PINK, 2) : new ColorDrawable(color),
                surface(color, GOLD, 1), surface(SELECTED, PINK, 1)));
        row.setPaddingRelative(dp(9), dp(5), dp(9), dp(5));
        if (art != null) {
            Drawable icon = new BitmapDrawable(getContext().getResources(), art);
            icon.setBounds(0, 0, dp(24), dp(24));
            row.setCompoundDrawablesRelative(icon, null, null, null);
            row.setCompoundDrawablePadding(dp(8));
        }
        return row;
    }

    private Bitmap art(int index) {
        return gearArt == null || index >= gearArt.length ? null : gearArt[index];
    }

    private void renderCamera() {
        body.addView(heading(tabText.label(CAMERA_TAB), 31));
        rule(body);
        LinearLayout content = compact() ? column() : horizontal();
        FrameLayout image = cameraPreviewFrame = new FrameLayout(getContext());
        cameraPreviewSlot = new FrameLayout(getContext());
        cameraPreviewSlot.addView(image, new FrameLayout.LayoutParams(-1, -1));
        image.setBackgroundColor(0xff09090f);
        cameraPreview = new CompanionCompositionPreview(getContext());
        cameraPreview.setGuide(compositionGuide);
        cameraPreview.setContentDescription(tabText.cameraFeed(CompanionTabText.CameraFeed.GAME_VIEW));
        image.addView(cameraPreview, new FrameLayout.LayoutParams(-1, -1));
        cameraPreviewStatus = label(tabText.cameraFeed(cameraHostPaused
                ? CompanionTabText.CameraFeed.PAUSED : CompanionTabText.CameraFeed.WAITING), 14, MUTED);
        cameraPreviewStatus.setGravity(Gravity.CENTER);
        cameraPreviewStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        image.addView(cameraPreviewStatus, new FrameLayout.LayoutParams(-1, -1));
        cameraCaption = overlayLabel(tabText.cameraFeed(CompanionTabText.CameraFeed.GAME_VIEW), 12, PAPER);
        FrameLayout.LayoutParams captionSpace = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        captionSpace.setMargins(dp(6), 0, 0, dp(6));
        image.addView(cameraCaption, captionSpace);
        LinearLayout actions = column();
        cameraActions = actions;
        final CompanionCompositionPreview preview = cameraPreview;
        cameraButton = button(tabText.camera(CompanionTabText.Camera.OPEN), () -> requestCameraAction(preview, CAMERA));
        styleButton(cameraButton, true);
        actions.addView(cameraButton, new LinearLayout.LayoutParams(-1, -2));
        expandCameraButton = button(tabText.camera(CompanionTabText.Camera.EXPAND_LIVE), () -> {
            if (preview == cameraPreview) setCameraExpanded(true);
        });
        append(actions, expandCameraButton, 5);
        hideButton = button(tabText.camera(CompanionTabText.Camera.HIDE_VIEWFINDER), this::requestViewfinderCommand);
        captureButton = button(tabText.camera(CompanionTabText.Camera.SAVE_SCREENSHOT), () -> {
            if (!cameraExpanded) requestScreenshot();
        });
        rollButton = button(tabText.cameraPhoto(CompanionTabText.CameraPhoto.GAME_ALBUM), () -> requestCameraAction(preview, ROLL));
        append(actions, hideButton, 5);
        append(actions, captureButton, 5);
        expandedScreenshotMessage = "";
        screenshotStatus = label(tabText.cameraPhoto(CompanionTabText.CameraPhoto.PORT_NOTE), 13, MUTED);
        screenshotStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        append(actions, screenshotStatus, 3);
        reviewLatest = button(tabText.cameraPhoto(CompanionTabText.CameraPhoto.REVIEW_LATEST), () -> {
            if (!photoReceipts.isEmpty()) openSavedPhoto(photoReceipts.get(0));
        });
        append(actions, reviewLatest, 5);
        append(actions, rollButton, 5);
        // Place the optional guides after the primary actions, not over the photo or shutter.
        Button guideButton = button("Guides: " + compositionGuide.label, () -> {});
        guideButton.setContentDescription("Preview guides: " + compositionGuide.label + ". Tap to change. Saved photos are unchanged.");
        guideButton.setOnClickListener(v -> {
            if (preview != cameraPreview || reviewedPhoto != null) return;
            compositionGuide = compositionGuide.next();
            preview.setGuide(compositionGuide);
            setText(guideButton, "Guides: " + compositionGuide.label);
            guideButton.setContentDescription("Preview guides: " + compositionGuide.label + ". Tap to change. Saved photos are unchanged.");
        });
        append(actions, guideButton, 5);
        framingButton = button(tabText.cameraCadence(false, false), () -> {
            if (preview != cameraPreview || !canFrameCamera()) return;
            smootherFraming = !smootherFraming;
            // Toggling never bypasses an outstanding capture, slow-source backoff, or timeout.
            // The new ceiling takes effect at the next successful frame.
            updateCameraControls();
        });
        append(actions, framingButton, 5);
        cameraStatus = label("", 13, GOLD);
        cameraStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        append(actions, cameraStatus, 5);
        if (compact()) {
            content.addView(cameraPreviewSlot, new LinearLayout.LayoutParams(-1, dp(170)));
            append(content, actions, 9);
        } else {
            content.addView(cameraPreviewSlot, new LinearLayout.LayoutParams(0, dp(198), 1.4f));
            LinearLayout.LayoutParams space = weight();
            space.setMarginStart(dp(12));
            content.addView(actions, space);
        }
        append(body, content, 14);
        backToLive = button(tabText.camera(CompanionTabText.Camera.BACK_TO_LIVE), this::returnToLiveCamera);
        append(body, backToLive, 6);
        backToLive.setVisibility(View.GONE);
        favoriteToggle = button("Add to favorites", this::setReviewedFavorite);
        append(body, favoriteToggle, 5);
        favoriteToggle.setVisibility(View.GONE);
        favoriteStatus = label("", 13, MUTED);
        favoriteStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        favoriteStatus.setVisibility(View.GONE);
        append(body, favoriteStatus, 3);
        photoExportButton = button("Save original PNG…", this::requestPhotoExport);
        photoExportButton.setVisibility(View.GONE);
        append(body, photoExportButton, 5);
        photoExportStatus = label("", 13, MUTED);
        photoExportStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        photoExportStatus.setVisibility(View.GONE);
        append(body, photoExportStatus, 3);
        galleryButton = button("Saved gallery", () -> {
            if (photoStrip == null || tab != CAMERA_TAB || stopped) return;
            galleryOpen = !galleryOpen;
            favoritesOnly = false;
            galleryPage = 0;
            ++galleryGeneration;
            CompanionPhotoCatalog.cancelRead(galleryRead);
            galleryRead = null;
            galleryReceipts.clear();
            if (galleryOpen) loadPhotoGallery();
            else rebuildPhotoStrip();
        });
        append(body, galleryButton, 6);
        photoShelf = column();
        photoShelfTitle = heading("Session photos", 18);
        photoShelf.addView(photoShelfTitle);
        galleryFilter = button("Show favorites", () -> {
            if (!galleryOpen || stopped || tab != CAMERA_TAB) return;
            favoritesOnly = !favoritesOnly;
            galleryPage = 0;
            loadPhotoGallery();
        });
        append(photoShelf, galleryFilter, 5);
        galleryStatus = label("", 13, MUTED);
        galleryStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        photoShelf.addView(galleryStatus);
        android.widget.HorizontalScrollView stripScroll =
                new android.widget.HorizontalScrollView(getContext());
        photoStrip = horizontal();
        stripScroll.addView(photoStrip);
        photoShelf.addView(stripScroll);
        galleryPager = horizontal();
        newerPhotos = button("Newer", () -> changeGalleryPage(-1));
        olderPhotos = button("Older", () -> changeGalleryPage(1));
        galleryPager.addView(newerPhotos, weight());
        galleryPager.addView(olderPhotos, weight());
        photoShelf.addView(galleryPager);
        append(body, photoShelf, 8);
        rebuildPhotoStrip();
        try {
            screenshotRequest = nativeLatestScreenshot();
            if (screenshotRequest != 0) {
                setScreenshotStatus("Saving PNG…", "Saving PNG…");
                pollScreenshot();
            }
        } catch (UnsatisfiedLinkError ignored) { }
        nextCameraFrame = 0;
    }

    private void createExpandedCameraPanel() {
        expandedCameraPanel = column();
        expandedCameraPanel.setBackgroundColor(INK);
        expandedCameraPanel.setAccessibilityPaneTitle("Expanded live view");
        expandedCameraPanel.setVisibility(View.GONE);
        expandedPreviewSlot = new FrameLayout(getContext());
        expandedCameraPanel.addView(expandedPreviewSlot, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout footer = column();
        footer.setPadding(dp(6), 0, dp(6), dp(6));
        expandedScreenshotStatus = label("", 12, PAPER);
        expandedScreenshotStatus.setGravity(Gravity.CENTER);
        // A receipt must not move the preview or the buttons while the player is framing a shot.
        expandedScreenshotStatus.setLines(1);
        expandedScreenshotStatus.setEllipsize(TextUtils.TruncateAt.END);
        expandedScreenshotStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        footer.addView(expandedScreenshotStatus);
        LinearLayout controls = horizontal();
        controls.setBaselineAligned(false);
        controls.addView(button("Back to Camera", () -> setCameraExpanded(false)), weight());
        expandedCaptureButton = button(tabText.camera(CompanionTabText.Camera.SAVE_SCREENSHOT), () -> {
            if (canSaveExpandedScreenshot(SystemClock.elapsedRealtime())) requestScreenshot();
        });
        LinearLayout.LayoutParams shutterSpace = weight();
        shutterSpace.setMarginStart(dp(6));
        controls.addView(expandedCaptureButton, shutterSpace);
        footer.addView(controls);
        expandedCameraPanel.addView(footer);
        screenContent.addView(expandedCameraPanel, new FrameLayout.LayoutParams(-1, -1));
    }

    private void setCameraExpanded(boolean expanded) {
        if (expanded == cameraExpanded || (expanded && (stopped || !activityForeground ||
                tab != CAMERA_TAB || cameraPreviewFrame == null || reviewedPhoto != null))) return;
        if (expandedCameraPanel == null) createExpandedCameraPanel();
        cameraExpanded = expanded;
        // Reparent the existing image and labels, without touching preview cadence, the pending
        // native request, bitmap pixels, game input, or the saved-photo capture path.
        FrameLayout from = expanded ? cameraPreviewSlot : expandedPreviewSlot;
        FrameLayout to = expanded ? expandedPreviewSlot : cameraPreviewSlot;
        from.removeView(cameraPreviewFrame);
        to.addView(cameraPreviewFrame, new FrameLayout.LayoutParams(-1, -1));
        brand.setVisibility(expanded ? View.GONE : View.VISIBLE);
        navigation.setVisibility(expanded ? View.GONE : View.VISIBLE);
        scroll.setVisibility(expanded ? View.GONE : View.VISIBLE);
        if (expanded) {
            setText(expandedScreenshotStatus, expandedScreenshotMessage);
            updateExpandedCapture(SystemClock.elapsedRealtime());
        } else {
            cameraCaption.setVisibility(View.VISIBLE);
        }
        expandedCameraPanel.setVisibility(expanded ? View.VISIBLE : View.GONE);
    }

    private boolean hasCurrentCameraFrame(long now) {
        return cameraPictureEpoch != 0 && cameraPreview != null && cameraPreview.getDrawable() != null &&
                CompanionUiState.freshFrame(cameraFrameTime, now, MAP_TIMEOUT_MS);
    }

    private boolean canSaveExpandedScreenshot(long now) {
        return cameraExpanded && !stopped && activityForeground && tab == CAMERA_TAB &&
                reviewedPhoto == null && canSaveScreenshot() && hasCurrentCameraFrame(now);
    }

    private void updateExpandedCapture(long now) {
        if (!cameraExpanded) return;
        cameraCaption.setVisibility(hasCurrentCameraFrame(now) ? View.VISIBLE : View.GONE);
        expandedCaptureButton.setEnabled(canSaveExpandedScreenshot(now));
    }

    private void updateCameraControls() {
        if (tab != CAMERA_TAB || cameraStatus == null) return;
        refreshPhotoExportControl();
        boolean camera = state(STATE_CAMERA);
        boolean ready = gameState >= 0 && !state(STATE_BUSY) && viewfinderRequest == 0 &&
                cameraToggleDeadline == 0;
        setText(cameraButton, camera ? tabText.camera(CompanionTabText.Camera.PUT_AWAY) : tabText.camera(CompanionTabText.Camera.OPEN));
        cameraButton.setEnabled(ready && activityForeground && (camera || state(STATE_LIVE_CONTROLS)));
        expandCameraButton.setEnabled(activityForeground && !stopped && reviewedPhoto == null);
        hideButton.setVisibility(camera ? View.VISIBLE : View.GONE);
        setText(hideButton, state(STATE_VIEWFINDER_HIDDEN) ? tabText.camera(CompanionTabText.Camera.SHOW_VIEWFINDER) : tabText.camera(CompanionTabText.Camera.HIDE_VIEWFINDER));
        hideButton.setEnabled(ready && camera && viewfinderCommandsArmed);
        captureButton.setEnabled(canSaveScreenshot());
        updateExpandedCapture(SystemClock.elapsedRealtime());
        rollButton.setEnabled(ready && camera && activityForeground);
        framingButton.setVisibility(camera ? View.VISIBLE : View.GONE);
        framingButton.setEnabled(canFrameCamera());
        setText(framingButton, tabText.cameraCadence(smootherFraming, false));
        framingButton.setContentDescription(tabText.cameraCadence(smootherFraming, true));
    }

    private boolean canFrameCamera() {
        return pollScheduledForHost && !stopped && tab == CAMERA_TAB && reviewedPhoto == null &&
                cameraPictureEpoch != 0 && state(STATE_CAMERA) && !state(STATE_BUSY) &&
                viewfinderRequest == 0 && screenshotRequest == 0;
    }

    private void refreshAfterCameraTransition(int previous) {
        if (previous < 0 || gameState < 0 || reviewedPhoto != null) return;
        if (((previous ^ gameState) & (STATE_CAMERA | STATE_VIEWFINDER_HIDDEN)) != 0) {
            // Discard a result already queued with the old framing before asking for the new one.
            retireCameraPreviewRequest();
            nextCameraFrame = 0;
        }
    }

    private boolean canSaveScreenshot() {
        return screenshotRequest == 0 && viewfinderCommandsArmed && cameraPictureEpoch != 0 &&
                !state(STATE_BUSY) && viewfinderRequest == 0;
    }

    private void setScreenshotStatus(String regular, String expanded) {
        setText(screenshotStatus, regular);
        expandedScreenshotMessage = expanded;
        if (cameraExpanded) setText(expandedScreenshotStatus, expanded);
    }

    private void requestScreenshot() {
        if (!canSaveScreenshot()) return;
        try {
            screenshotRequest = nativeRequestScreenshot();
        } catch (UnsatisfiedLinkError ignored) { }
        if (screenshotRequest == 0) setScreenshotStatus("Screenshot unavailable. Try again.", "Try saving again.");
        else setScreenshotStatus("Saving PNG…", "Saving PNG…");
        updateCameraControls();
    }

    private void pollScreenshot() {
        if (screenshotRequest == 0 || screenshotStatus == null) return;
        String filename = nativeScreenshotResult(screenshotRequest);
        if (filename == null) return;
        screenshotRequest = 0;
        boolean valid = CompanionSavedPhotos.validReceipt(filename);
        if (valid) {
            setScreenshotStatus("Saved to GR2port screenshots: " + filename, "PNG saved.");
            rememberPhoto(filename);
        } else {
            setScreenshotStatus("Screenshot not saved. Try again.", "PNG not saved.");
        }
        updateCameraControls();
    }

    private void rememberPhoto(String filename) {
        if (!CompanionSavedPhotos.validReceipt(filename)) return;
        if (photoReceipts.contains(filename)) return; // The native receipt also survives tab rebuilds.
        photoReceipts.add(0, filename);
        if (photoReceipts.size() > 8) photoThumbs.remove(photoReceipts.remove(photoReceipts.size() - 1));
        android.content.Context app = getContext().getApplicationContext();
        java.util.concurrent.Future<?> scheduled = CompanionPhotoCatalog.enqueue(() -> {
            try {
                CompanionPhotoCatalog.record(app, filename);
            } catch (java.io.IOException | RuntimeException unavailable) {
                handler.post(() -> {
                    if (!stopped && tab == CAMERA_TAB && screenshotStatus != null && screenshotRequest == 0
                            && !photoReceipts.isEmpty() && filename.equals(photoReceipts.get(0)))
                        setText(screenshotStatus, "PNG saved, but it couldn't be added to the gallery.");
                });
            }
        });
        if (scheduled == null)
            setText(screenshotStatus, "PNG saved, but the gallery is busy and couldn't record it.");
        if (tab == CAMERA_TAB && photoStrip != null) {
            if (galleryOpen && !favoritesOnly) loadPhotoGallery();
            else rebuildPhotoStrip();
        }
    }

    private void loadPhotoGallery() {
        CompanionPhotoCatalog.cancelRead(galleryRead);
        long generation = ++galleryGeneration;
        boolean filter = favoritesOnly;
        galleryLoading = true;
        galleryUnavailable = false;
        galleryReceipts.clear();
        rebuildPhotoStrip();
        android.content.Context app = getContext().getApplicationContext();
        galleryRead = CompanionPhotoCatalog.enqueue(() -> {
            ArrayList<String> names = null;
            try {
                names = filter ? CompanionPhotoCatalog.readFavorites(app) : CompanionPhotoCatalog.read(app);
            }
            catch (java.io.IOException | RuntimeException unavailable) { /* Show unavailable, not empty. */ }
            final ArrayList<String> result = names;
            handler.post(() -> {
                if (stopped || !galleryOpen || tab != CAMERA_TAB || generation != galleryGeneration) return;
                galleryRead = null;
                galleryLoading = false;
                galleryUnavailable = result == null;
                if (result != null) galleryReceipts.addAll(result);
                galleryPage = Math.min(galleryPage, Math.max(0,
                        (galleryReceipts.size() - 1) / CompanionPhotoCatalog.PAGE));
                rebuildPhotoStrip();
            });
        });
        if (galleryRead == null) {
            galleryLoading = false;
            galleryUnavailable = true;
            rebuildPhotoStrip();
        }
    }

    private void changeGalleryPage(int by) {
        int next = galleryPage + by;
        if (!galleryOpen || galleryLoading || next < 0
                || next * CompanionPhotoCatalog.PAGE >= galleryReceipts.size()) return;
        galleryPage = next;
        rebuildPhotoStrip();
    }

    private void cancelPhotoThumbnails() {
        for (java.util.concurrent.Future<?> job : thumbJobs) job.cancel(false);
        thumbJobs.clear();
        photoWorker.purge();
    }

    private void rebuildPhotoStrip() {
        cancelPhotoThumbnails();
        photoStrip.removeAllViews();
        photoShelf.setVisibility(!galleryOpen && photoReceipts.isEmpty() ? View.GONE : View.VISIBLE);
        reviewLatest.setVisibility(photoReceipts.isEmpty() ? View.GONE : View.VISIBLE);
        setText(galleryButton, galleryOpen ? "Back to session photos" : "Saved gallery");
        setText(photoShelfTitle, galleryOpen ? "Saved gallery" : "Session photos");
        galleryFilter.setVisibility(galleryOpen ? View.VISIBLE : View.GONE);
        galleryFilter.setSelected(favoritesOnly);
        setText(galleryFilter, favoritesOnly ? "Show recent captures" : "Show favorites");
        galleryStatus.setVisibility(galleryOpen ? View.VISIBLE : View.GONE);
        java.util.List<String> names = galleryOpen ? galleryReceipts : photoReceipts;
        int start = galleryOpen ? galleryPage * CompanionPhotoCatalog.PAGE : 0;
        int end = Math.min(names.size(), start + CompanionPhotoCatalog.PAGE);
        galleryPager.setVisibility(galleryOpen && names.size() > CompanionPhotoCatalog.PAGE ? View.VISIBLE : View.GONE);
        newerPhotos.setEnabled(start > 0);
        olderPhotos.setEnabled(end < names.size());
        if (galleryOpen) {
            String status;
            if (galleryLoading) status = favoritesOnly ? "Loading favorites." : "Loading saved captures.";
            else if (galleryUnavailable) status = favoritesOnly
                    ? "Favorites unavailable. Switch away and back to retry."
                    : "Saved gallery unavailable. Close and reopen to retry.";
            else if (favoritesOnly) status = names.isEmpty() ? "No favorites yet. Open a saved photo to add one."
                    : "Favorite screenshots " + (start + 1) + "–" + end + " of " + names.size()
                            + " · Kept here when they leave recent captures";
            else status = names.isEmpty() ? tabText.cameraPhoto(CompanionTabText.CameraPhoto.NO_PORT_CAPTURES)
                    : "Port screenshots " + (start + 1) + "–" + end + " of " + names.size()
                            + " · Latest " + CompanionPhotoCatalog.LIMIT + " receipts";
            setText(galleryStatus, status);
        }
        if (start > end) return;
        // Keep only the session eight and the single visible archive page, not 64 decoded thumbnails.
        java.util.HashSet<String> keep = new java.util.HashSet<>(photoReceipts);
        keep.addAll(names.subList(start, end));
        photoThumbs.keySet().retainAll(keep);
        for (int i = start; i < end; i++) {
            String file = names.get(i);
            FrameLayout item = new FrameLayout(getContext());
            item.setBackgroundColor(PANEL);
            item.setFocusable(true);
            item.setContentDescription(galleryOpen ? "Review saved port screenshot " + (i + 1)
                    : i == 0 ? "Review latest saved photo" : "Review saved photo " + (i + 1));
            item.setOnClickListener(v -> openSavedPhoto(file));
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(dp(80), dp(54));
            if (i != start) slot.setMarginStart(dp(6));
            photoStrip.addView(item, slot);
            ImageView thumb = new ImageView(getContext());
            thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
            item.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
            Bitmap cached = photoThumbs.get(file);
            if (cached != null) {
                thumb.setImageBitmap(cached);
                continue;
            }
            TextView placeholder = label("Photo " + (i + 1), 12, MUTED);
            placeholder.setGravity(Gravity.CENTER);
            placeholder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.addView(placeholder, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout strip = photoStrip;
            thumbJobs.add(photoWorker.submit(() -> {
                Bitmap result = CompanionSavedPhotos.thumbnail(getContext(), file);
                handler.post(() -> {
                    if (stopped || tab != CAMERA_TAB || photoStrip != strip || item.getParent() != strip)
                        return;
                    if (result != null) {
                        photoThumbs.put(file, result);
                        thumb.setImageBitmap(result);
                        placeholder.setVisibility(View.GONE);
                    } else {
                        setText(placeholder, "No preview");
                    }
                });
            }));
        }
    }

    private void openSavedPhoto(String filename) {
        if (stopped || cameraExpanded || tab != CAMERA_TAB || cameraPreview == null || (!photoReceipts.contains(filename)
                && !(galleryOpen && galleryReceipts.contains(filename))))
            return;
        clearCameraActionFeedback();
        retireCameraPreviewRequest();
        cameraFrameTime = 0;
        reviewedPhoto = filename;
        // Entering saved review retires queued guest controls, not deliberate PNG receipts.
        updateViewfinderCommandAvailability();
        long generation = ++reviewGeneration;
        cancelPhotoReviewJob();
        retireReviewFavorite();
        resetPhotoExportControl();
        refreshPhotoExportControl();
        favoriteToggle.setVisibility(View.VISIBLE);
        favoriteStatus.setVisibility(View.VISIBLE);
        setText(favoriteStatus, "Checking favorites.");
        cameraActions.setVisibility(View.GONE);
        cameraPreview.setLive(false);
        backToLive.setVisibility(View.VISIBLE);
        setText(cameraCaption, "Saved photo");
        cameraPreview.setContentDescription("Saved photo: " + filename);
        cameraPreview.setImageDrawable(null);
        setText(cameraPreviewStatus, "Opening saved photo…");
        cameraPreviewStatus.setVisibility(View.VISIBLE);
        ImageView target = cameraPreview;
        loadReviewFavorite(generation, filename, target);
        if (target.getWidth() > 0 && target.getHeight() > 0) {
            decodePhotoReview(generation, filename, target);
        } else {
            reviewLayoutTarget = target;
            reviewLayoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
                if (r <= l || b <= t || !currentReview(generation, filename, target)) return;
                clearPhotoReviewLayoutListener();
                decodePhotoReview(generation, filename, target);
            };
            target.addOnLayoutChangeListener(reviewLayoutListener);
        }
    }

    private void decodePhotoReview(long generation, String filename, ImageView target) {
        final int width = target.getWidth(), height = target.getHeight();
        reviewJob = photoWorker.submit(() -> {
            Bitmap result = CompanionSavedPhotos.review(getContext(), filename, width, height);
            handler.post(() -> publishPhotoReview(generation, filename, target, result));
        });
    }

    private boolean currentReview(long generation, String filename, ImageView target) {
        return !stopped && tab == CAMERA_TAB && reviewGeneration == generation &&
                target == cameraPreview && filename.equals(reviewedPhoto);
    }

    private void publishPhotoReview(long generation, String filename, ImageView target, Bitmap result) {
        if (!currentReview(generation, filename, target)) return;
        target.setImageBitmap(result);
        reviewPixelsConfirmed = result != null;
        refreshFavoriteControl();
        refreshPhotoExportControl();
        if (result == null) {
            if (photoThumbs.remove(filename) != null) rebuildPhotoStrip();
            setText(cameraPreviewStatus, "Saved photo unavailable. The file may have been moved or deleted.");
            cameraPreviewStatus.setVisibility(View.VISIBLE);
        } else {
            cameraPreviewStatus.setVisibility(View.GONE);
        }
    }

    private void retireReviewFavorite() {
        CompanionPhotoCatalog.cancelRead(favoriteRead);
        favoriteRead = null;
        reviewFavorite = null;
        reviewPixelsConfirmed = false;
        reviewReceiptRecorded = false;
    }

    private void resetPhotoExportControl() {
        photoExportBusy = false;
        if (photoExportStatus != null) {
            setText(photoExportStatus, "");
            photoExportStatus.setVisibility(View.GONE);
        }
    }

    private void refreshPhotoExportControl() {
        if (photoExportButton == null) return;
        boolean showing = reviewedPhoto != null && !stopped && tab == CAMERA_TAB && photoExportAction != null;
        photoExportButton.setVisibility(showing ? View.VISIBLE : View.GONE);
        photoExportButton.setEnabled(showing && activityForeground && reviewPixelsConfirmed
                && reviewReceiptRecorded && !photoExportBusy);
    }

    private void requestPhotoExport() {
        if (photoExportAction == null || reviewedPhoto == null || !activityForeground
                || !reviewPixelsConfirmed || !reviewReceiptRecorded || photoExportBusy || stopped
                || tab != CAMERA_TAB) return;
        final long generation = reviewGeneration;
        final String filename = reviewedPhoto;
        final ImageView target = cameraPreview;
        photoExportAction.accept(filename, new CompanionPhotoExportFlow.Review() {
            @Override public boolean current() {
                return currentReview(generation, filename, target) && reviewPixelsConfirmed && reviewReceiptRecorded;
            }
            @Override public void status(String message, boolean busy) {
                if (!current() || photoExportStatus == null) return;
                photoExportBusy = busy;
                setText(photoExportStatus, message);
                photoExportStatus.setVisibility(View.VISIBLE);
                refreshPhotoExportControl();
            }
        });
    }

    private void refreshFavoriteControl() {
        if (favoriteToggle == null) return;
        boolean starred = reviewFavorite != null && reviewFavorite.starred;
        setText(favoriteToggle, starred ? "Remove from favorites" : "Add to favorites");
        favoriteToggle.setSelected(starred);
        favoriteToggle.setEnabled(!favoriteWriting && reviewedPhoto != null && reviewFavorite != null
                && reviewFavorite.recorded && (starred || reviewPixelsConfirmed));
    }

    private void loadReviewFavorite(long generation, String filename, ImageView target) {
        refreshFavoriteControl();
        android.content.Context app = getContext().getApplicationContext();
        favoriteRead = CompanionPhotoCatalog.enqueue(() -> {
            CompanionPhotoCatalog.FavoriteState state = null;
            try { state = CompanionPhotoCatalog.favoriteState(app, filename); }
            catch (java.io.IOException | RuntimeException unavailable) { /* Only favorites fail closed. */ }
            final CompanionPhotoCatalog.FavoriteState result = state;
            boolean recorded = state != null && state.recorded;
            if (state == null) {
                try { recorded = CompanionPhotoCatalog.containsRecordedCapture(app, filename); }
                catch (java.io.IOException | RuntimeException unavailable) { /* Export also fails closed. */ }
            }
            final boolean knownCapture = recorded;
            handler.post(() -> {
                if (!currentReview(generation, filename, target)) return;
                favoriteRead = null;
                reviewFavorite = result;
                reviewReceiptRecorded = knownCapture;
                setText(favoriteStatus, result == null ? "Favorites unavailable. Reopen the photo to retry."
                        : result.recorded ? "" : "Only recorded captures can be favorited.");
                refreshFavoriteControl();
                refreshPhotoExportControl();
            });
        });
        if (favoriteRead == null) setText(favoriteStatus, "Favorites busy. Reopen the photo to retry.");
    }

    private void setReviewedFavorite() {
        if (stopped || tab != CAMERA_TAB || favoriteWriting || reviewedPhoto == null
                || reviewFavorite == null || !reviewFavorite.recorded
                || (!reviewFavorite.starred && !reviewPixelsConfirmed)) return;
        String filename = reviewedPhoto;
        long generation = reviewGeneration;
        ImageView target = cameraPreview;
        boolean desired = !reviewFavorite.starred;
        favoriteWriting = true;
        setText(favoriteStatus, desired ? "Adding favorite." : "Removing favorite.");
        refreshFavoriteControl();
        android.content.Context app = getContext().getApplicationContext();
        if (CompanionPhotoCatalog.enqueue(() -> {
            CompanionPhotoCatalog.FavoriteResult state = null;
            try { state = CompanionPhotoCatalog.setFavorite(app, filename, desired); }
            catch (java.io.IOException | RuntimeException unavailable) { /* No success without commit. */ }
            final CompanionPhotoCatalog.FavoriteResult result = state;
            handler.post(() -> {
                favoriteWriting = false;
                if (stopped || tab != CAMERA_TAB) return;
                boolean saved = result != null && result.saved();
                if (currentReview(generation, filename, target)) {
                    if (saved)
                        reviewFavorite = new CompanionPhotoCatalog.FavoriteState(
                                result != CompanionPhotoCatalog.FavoriteResult.REMOVED_AGED, desired);
                    else if (result == CompanionPhotoCatalog.FavoriteResult.NOT_RECORDED)
                        reviewFavorite = new CompanionPhotoCatalog.FavoriteState(false, false);
                    setText(favoriteStatus, saved
                            ? (desired ? "Added to favorites." : "Removed from favorites.")
                            : result == CompanionPhotoCatalog.FavoriteResult.FULL
                            ? "Favorites are full. Remove one of the " + CompanionPhotoCatalog.FAVORITE_LIMIT + " to add another."
                            : result == CompanionPhotoCatalog.FavoriteResult.NOT_RECORDED
                            ? "This capture is no longer recorded." : "Could not update favorites. Try again.");
                }
                refreshFavoriteControl();
                if (galleryOpen && favoritesOnly && saved) loadPhotoGallery();
            });
        }) == null) {
            favoriteWriting = false;
            setText(favoriteStatus, "Favorites busy. Try again.");
            refreshFavoriteControl();
        }
    }

    private void clearPhotoReviewLayoutListener() {
        if (reviewLayoutTarget != null && reviewLayoutListener != null) {
            reviewLayoutTarget.removeOnLayoutChangeListener(reviewLayoutListener);
        }
        reviewLayoutTarget = null;
        reviewLayoutListener = null;
    }

    private void cancelPhotoReviewJob() {
        clearPhotoReviewLayoutListener();
        if (reviewJob != null) {
            reviewJob.cancel(false);
            reviewJob = null;
            photoWorker.purge();
        }
    }

    private void leavePhotoReviewPage() {
        ++galleryGeneration;
        CompanionPhotoCatalog.cancelRead(galleryRead);
        galleryRead = null;
        galleryOpen = galleryLoading = galleryUnavailable = favoritesOnly = false;
        galleryPage = 0;
        galleryReceipts.clear();
        photoThumbs.keySet().retainAll(photoReceipts);
        galleryButton = galleryFilter = olderPhotos = newerPhotos = favoriteToggle = null;
        favoriteStatus = null;
        photoShelfTitle = galleryStatus = null;
        galleryPager = null;
        ++reviewGeneration;
        reviewedPhoto = null;
        retireReviewFavorite();
        resetPhotoExportControl();
        photoExportButton = null;
        photoExportStatus = null;
        cancelPhotoReviewJob();
        cancelPhotoThumbnails();
        photoStrip = null;
        photoShelf = null;
        backToLive = null;
        reviewLatest = null;
        cameraActions = null;
        cameraCaption = null;
    }

    private void returnToLiveCamera() {
        if (tab != CAMERA_TAB || cameraPreview == null || reviewedPhoto == null) return;
        ++reviewGeneration;
        reviewedPhoto = null;
        updateViewfinderCommandAvailability();
        cameraFeedStatus = CameraFeedStatus.WAITING;
        retireReviewFavorite();
        resetPhotoExportControl();
        refreshPhotoExportControl();
        cancelPhotoReviewJob();
        cameraPreview.setContentDescription(tabText.cameraFeed(CompanionTabText.CameraFeed.GAME_VIEW));
        cameraPreview.setImageDrawable(null);
        cameraPreview.setLive(true);
        setText(cameraCaption, tabText.cameraFeed(CompanionTabText.CameraFeed.GAME_VIEW));
        backToLive.setVisibility(View.GONE);
        favoriteToggle.setVisibility(View.GONE);
        favoriteStatus.setVisibility(View.GONE);
        cameraActions.setVisibility(View.VISIBLE);
        nextCameraFrame = 0;
        updateCameraPreview(SystemClock.elapsedRealtime());
        updateCameraControls();
    }

    private void requestCameraAction(CompanionCompositionPreview source, int action) {
        if (source != cameraPreview || !viewfinderCommandsArmed || reviewedPhoto != null ||
                !activityForeground || stopped || tab != CAMERA_TAB || gameState < 0 ||
                state(STATE_BUSY) || viewfinderRequest != 0 || cameraToggleDeadline != 0) return;
        boolean camera = state(STATE_CAMERA);
        if ((action != CAMERA && action != ROLL) || (!camera && (action == ROLL || !state(STATE_LIVE_CONTROLS))))
            return;
        boolean queued = false;
        try {
            // A physical controller can change the camera between polls. Don't knowingly send the
            // opposite toggle from the one the button currently advertises.
            int current = nativeState();
            if (current >= 0 && (current & STATE_BUSY) == 0 && ((current & STATE_CAMERA) != 0) == camera &&
                    (camera || (current & STATE_LIVE_CONTROLS) != 0))
                queued = nativeAction(action);
        } catch (UnsatisfiedLinkError ignored) { }
        cameraActionOwnsStatus = true;
        if (!queued) {
            setText(cameraStatus, "Camera input unavailable. Check the main screen and try again.");
            return;
        }
        gameState |= STATE_BUSY; // Suppress duplicate taps until the next native sample.
        if (action == CAMERA) {
            cameraWantsOpen = !camera;
            cameraToggleGeneration = gameDataGeneration;
            cameraToggleDeadline = SystemClock.elapsedRealtime() + CAMERA_TOGGLE_TIMEOUT_MS;
            setText(cameraStatus, cameraWantsOpen ? "Waiting for the camera to open." :
                    "Waiting for the camera to close.");
        } else {
            // No guest roll-open predicate exists. Never report a successful navigation.
            setText(cameraStatus, "Picture roll requested. Check the main screen.");
        }
        updateCameraControls();
    }

    private void observeCameraAction(int previousState, long now) {
        if (!cameraActionOwnsStatus) return;
        if (!viewfinderCommandsArmed || reviewedPhoto != null || gameState < 0 ||
                (cameraToggleDeadline != 0 && gameDataGeneration != cameraToggleGeneration)) {
            clearCameraActionFeedback();
        } else if (cameraToggleDeadline == 0) {
            if (previousState < 0 || ((previousState ^ gameState) & STATE_CAMERA) == 0) return;
            clearCameraActionFeedback();
        } else if (now >= cameraToggleDeadline) {
            cameraToggleDeadline = 0;
            setText(cameraStatus, "Camera change not confirmed. Check the main screen.");
        } else if (state(STATE_CAMERA) == cameraWantsOpen) {
            cameraToggleDeadline = 0;
            // This is the observed state, not proof our input caused the transition.
            setText(cameraStatus, cameraWantsOpen ? "Camera is open." : "Camera is put away.");
        } else {
            return;
        }
        updateCameraControls();
    }

    private void clearCameraActionFeedback() {
        cameraToggleDeadline = 0;
        if (cameraActionOwnsStatus && cameraStatus != null) setText(cameraStatus, "");
        cameraActionOwnsStatus = false;
    }

    void setActivityForeground(boolean foreground) {
        boolean leavingForeground = activityForeground && !foreground;
        if (leavingForeground) gearArtVisit++;
        if (!foreground) {
            setCameraExpanded(false);
            cancelMissionAnchor();
            missionListTouch = false;
            if (missionRefreshDeferred) renderLiveJournal();
        }
        activityForeground = foreground;
        mapHostPaused = !foreground;
        cameraHostPaused = !foreground;
        if (leavingForeground) {
            // Retire queued samples even if the same guest session resumes before delivery.
            // Keep recorded journal data, but do not reopen live actions until a fresh read.
            gameDataGeneration++;
            if (journalLive) updateJournal("0" + journalPayload);
            updateMetrics(null);
        }
        if (!foreground) mapFrameSeenThisVisit = false;
        if (!foreground && (missionSearchOpen || !missionDetailsFromMap.isEmpty())) {
            closeMissionSearch();
            clearMissionDetailsReveal();
            renderLiveJournal();
        }
        updateMarkerInspector();
        if (!foreground) {
            // Keep the tab and any saved-photo review/receipt, never a live touch target.
            setNativeMapVisible(false);
            retireMapPreviewRequest();
            retireCameraPreviewRequest();
            cancelMapObjective();
            cancelMapTransition();
            cameraFeedEpoch = 0;
            cameraFeedStatus = CameraFeedStatus.WAITING;
            updateCameraPictureEpoch(0);
            if (gameState >= 0) gameState &= ~STATE_LIVE_CONTROLS;
        }
        updateViewfinderCommandAvailability();
        if (nativeMapStatus != null) updateMapFrameState();
        if (mapMission != null) updateMapMission();
        updateTrackedMissionSummary();
        updateCameraControls();
        refreshCameraWaitingMessage();
        updateHostPolling();
    }

    private void updateMapDemand() {
        boolean wanted = pollScheduledForHost && tab == MAP_TAB;
        if (mapDemandPublished == wanted) return;
        mapDemandPublished = wanted;
        if (!wanted) {
            mapHoldAfterPan = false;
            mapHoldNotBefore = 0;
            updateMapFollowModeButton();
        }
        try { nativeSetMapRequested(wanted); } catch (UnsatisfiedLinkError ignored) { }
    }

    private void updateHostPolling() {
        // GameActivity supplies its resumed state before show(); onPause may not dismiss us.
        boolean enabled = viewfinderStarted && activityForeground && !stopped;
        if (pollScheduledForHost == enabled) return;
        pollScheduledForHost = enabled;
        Window window = getWindow();
        if (window != null) setLiveWindowFlags(window, enabled);
        updateMapDemand();
        handler.removeCallbacks(poll);
        if (enabled) {
            nextJournalSample = nextCameraFrame = 0;
            handler.post(poll);
        }
    }

    private static void setLiveWindowFlags(Window window, boolean active) {
        int awake = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        int noTouches = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        window.setFlags(active ? awake : noTouches, awake | noTouches);
    }

    private void updateViewfinderCommandAvailability() {
        boolean active = activityForeground && viewfinderStarted && !stopped && tab == CAMERA_TAB
                && reviewedPhoto == null;
        if (active == viewfinderCommandsArmed) return;
        viewfinderCommandsArmed = active;
        if (!active) clearCameraActionFeedback();
        if (!active && viewfinderRequest != 0) {
            viewfinderRequest = 0;
            if (cameraStatus != null) setText(cameraStatus, "");
        }
        try {
            nativeSetViewfinderCommandsActive(active);
        } catch (UnsatisfiedLinkError ignored) { }
        updateCameraControls();
    }

    private void requestViewfinderCommand() {
        if (!viewfinderCommandsArmed || !state(STATE_CAMERA) ||
                state(STATE_BUSY) || viewfinderRequest != 0 || cameraToggleDeadline != 0) return;
        clearCameraActionFeedback();
        boolean hide = !state(STATE_VIEWFINDER_HIDDEN);
        try {
            viewfinderRequest = nativeRequestViewfinder(hide);
        } catch (UnsatisfiedLinkError ignored) { }
        setText(cameraStatus, viewfinderRequest == 0 ? "Viewfinder unavailable. Try again." :
                hide ? "Hiding viewfinder…" : "Showing viewfinder…");
        updateCameraControls();
    }

    private void pollViewfinderCommand() {
        if (viewfinderRequest == 0) return;
        int result = nativeTakeViewfinderResult(viewfinderRequest);
        if (result == 0) return;
        viewfinderRequest = 0;
        if (state(STATE_CAMERA) && (result == 1 || result == 2)) {
            setText(cameraStatus, result == 1 ? "Viewfinder hidden" : "Viewfinder shown");
            retireCameraPreviewRequest();
            nextCameraFrame = 0;
        } else {
            setText(cameraStatus, result == -2 ? "Viewfinder request timed out. Try again." :
                    "Viewfinder unavailable. Open the camera and try again.");
        }
        updateCameraControls();
    }

    private void updateCameraPictureEpoch(long epoch) {
        if (cameraPictureEpoch == epoch) return;
        if (cameraPictureEpoch != 0) clearCameraActionFeedback();
        cameraPictureEpoch = epoch;
        if (epoch != 0 && epoch != cameraFeedEpoch) {
            cameraFeedEpoch = epoch;
            cameraFeedStatus = CameraFeedStatus.WAITING;
        }
        retireCameraPreviewRequest();
        nextCameraFrame = 0;
        cameraFrameTime = 0;
        if (reviewedPhoto == null && cameraPreview != null) {
            cameraPreview.setImageDrawable(null);
            updateCameraPreview(SystemClock.elapsedRealtime());
        }
        updateCameraControls();
    }

    private String cameraWaitingMessage() {
        if (cameraHostPaused) return tabText.cameraFeed(CompanionTabText.CameraFeed.PAUSED);
        if (cameraPictureEpoch == 0 && gameState < 0) return tabText.cameraFeed(CompanionTabText.CameraFeed.UNAVAILABLE);
        if (cameraFeedStatus == CameraFeedStatus.REQUEST_TIMED_OUT)
            return tabText.cameraFeed(CompanionTabText.CameraFeed.TIMEOUT);
        if (cameraFeedStatus == CameraFeedStatus.FRAME_ACCEPTED)
            return tabText.cameraFeed(CompanionTabText.CameraFeed.INTERRUPTED);
        return tabText.cameraFeed(CompanionTabText.CameraFeed.WAITING);
    }

    private void refreshCameraWaitingMessage() {
        // Host pause and a confirmed request deadline can change the label without changing
        // the ordinary image update or scheduling a preview. Never replace a saved review label.
        if (cameraPreview != null && reviewedPhoto == null && cameraPreviewStatus.getVisibility() == View.VISIBLE)
            setText(cameraPreviewStatus, cameraWaitingMessage());
    }

    private void updateCameraPreview(long now) {
        if (cameraPreview == null || reviewedPhoto != null) return;
        if (cameraPictureEpoch == 0 ||
                !CompanionUiState.freshFrame(cameraFrameTime, now, MAP_TIMEOUT_MS)) {
            if (cameraFrameTime != 0) {
                cameraPreview.setImageDrawable(null);
                cameraFrameTime = 0;
            }
            if (cameraPictureEpoch == 0) {
                retireCameraPreviewRequest();
                nextCameraFrame = 0;
                if (gameState < 0) setText(cameraStatus, "");
            }
            setText(cameraPreviewStatus, cameraWaitingMessage());
            cameraPreviewStatus.setVisibility(View.VISIBLE);
            setText(cameraCaption, tabText.cameraFeed(CompanionTabText.CameraFeed.GAME_VIEW));
        } else {
            long age = now - cameraFrameTime;
            setText(cameraCaption, age < 1000 ? "Live preview · <1s old" :
                    age < 2000 ? "Live preview · 1s old" : "Live preview · 2s old");
        }
        updateExpandedCapture(now);
    }

    private void retireCameraPreviewRequest() {
        if (cameraRequest == 0) return;
        cameraRequest = 0;
        try {
            nativeCancelCameraPreviews();
        } catch (UnsatisfiedLinkError ignored) { }
    }

    private void pollCamera(long now) {
        if (!pollScheduledForHost || stopped || tab != CAMERA_TAB || reviewedPhoto != null ||
                cameraPictureEpoch == 0 || state(STATE_BUSY) ||
                viewfinderRequest != 0 || screenshotRequest != 0) return;
        if (cameraLoading) return;
        if (cameraRequest != 0 && now - cameraRequestTime >= MAP_TIMEOUT_MS) {
            retireCameraPreviewRequest();
            nextCameraFrame = now + CAMERA_INTERVAL_MS;
            cameraFeedStatus = CameraFeedStatus.REQUEST_TIMED_OUT;
            refreshCameraWaitingMessage();
        }
        if (cameraRequest == 0) {
            if (now < nextCameraFrame) return;
            cameraRequest = nativeRequestPreview();
            cameraRequestTime = now;
            if (cameraRequest == 0) {
                nextCameraFrame = now + CAMERA_INTERVAL_MS;
                return;
            }
        }
        long request = cameraRequest;
        cameraLoading = true;
        frameWorker.execute(() -> {
            Bitmap bitmap = null;
            long[] stamp = new long[2];
            try {
                bitmap = nativePreview(request, stamp);
            } catch (RuntimeException | UnsatisfiedLinkError ignored) { }
            Bitmap result = bitmap;
            handler.post(() -> publishCameraFrame(request, result, stamp[1], stamp[0],
                    SystemClock.elapsedRealtime()));
        });
    }

    private void publishCameraFrame(long request, Bitmap result, long producedAt, long epoch,
                                    long now) {
        cameraLoading = false;
        if (stopped || cameraPictureEpoch == 0 || epoch != cameraPictureEpoch ||
                cameraPreview == null || reviewedPhoto != null ||
                cameraRequest != request || result == null) return;
        cameraRequest = 0;
        if (!CompanionUiState.freshFrame(producedAt, now, MAP_TIMEOUT_MS)) {
            nextCameraFrame = 0;
            updateCameraPreview(now);
            return;
        }
        // Never paint an older/duplicate source or reward a slow renderer with more readbacks.
        boolean advanced = producedAt > cameraFrameTime;
        boolean fast = smootherFraming && canFrameCamera() && advanced &&
                now - producedAt < CAMERA_FRAMING_MS &&
                now - cameraRequestTime < CAMERA_FRAMING_MS;
        nextCameraFrame = now + (fast ? CAMERA_FRAMING_MS : CAMERA_INTERVAL_MS);
        if (!advanced) return;
        cameraFrameTime = producedAt;
        cameraFeedStatus = CameraFeedStatus.FRAME_ACCEPTED;
        cameraPreview.setImageBitmap(result);
        cameraPreviewStatus.setVisibility(View.GONE);
        updateCameraPreview(now);
    }

    private void loadPageAssets(long now) {
        if ((tab == MAP_TAB || tab == MISSIONS_TAB) && missionText == null && !missionLoading && now >= missionRetry) {
            missionLoading = true;
            assetWorker.execute(() -> {
                JSONObject result = readText(true);
                handler.post(() -> {
                    if (stopped) return;
                    missionLoading = false;
                    missionText = result;
                    missionRetry = SystemClock.elapsedRealtime() + 30000;
                    updateMapHeader();
                    updateMapMission();
                    if (tab == MISSIONS_TAB) refreshObservedMissions();
                });
            });
        }
        if (tab != GEAR_TAB) return;
        if (skillText == null && !skillLoading && now >= skillRetry) {
            skillLoading = true;
            assetWorker.execute(() -> {
                JSONObject result = readText(false);
                handler.post(() -> {
                    if (stopped) return;
                    skillLoading = false;
                    skillText = result;
                    skillRetry = SystemClock.elapsedRealtime() + 30000;
                    if (tab == GEAR_TAB) renderLiveJournal();
                });
            });
        }
        // The foreground journal poll revisits this while Gear stays open. Never start a
        // background retry or repeatedly decompress resources missing from the installation.
        if (!stopped && viewfinderStarted && activityForeground && gameState >= 0 &&
                missingGearArt != 0 && gearArtAttempts < GEAR_ART_ATTEMPTS && !artLoading && now >= artRetry) {
            artLoading = true;
            final int missing = missingGearArt;
            final long visit = gearArtVisit;
            assetWorker.execute(() -> {
                Bitmap[] result = visit == gearArtVisit ? readGearArt(missing) : null;
                handler.post(() -> {
                    if (stopped) return;
                    artLoading = false;
                    if (visit != gearArtVisit || tab != GEAR_TAB || !activityForeground || gameState < 0) return;
                    gearArtAttempts++;
                    artRetry = SystemClock.elapsedRealtime() + 30000;
                    if (result == null) return;
                    int before = missingGearArt;
                    for (int i = STONE_ART; i < GEAR_ART_END; i++) {
                        if ((missingGearArt & (1 << i)) == 0 || result[i] == null) continue;
                        if (gearArt == null) gearArt = new Bitmap[GEAR_ART_END];
                        gearArt[i] = result[i];
                        missingGearArt &= ~(1 << i);
                    }
                    if (before != missingGearArt) renderLiveJournal();
                });
            });
        }
    }

    private static JSONObject readText(boolean missions) {
        try {
            byte[] bytes = missions ? nativeMissionText() : nativeTalismanText();
            return bytes == null ? null : new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        } catch (RuntimeException | JSONException | UnsatisfiedLinkError unavailable) {
            return null;
        }
    }

    private static Bitmap[] readGearArt(int missing) {
        try {
            byte[][] images = nativeMenuArt(missing);
            if (images == null || images.length < GEAR_ART_END) return null;
            Bitmap[] art = new Bitmap[GEAR_ART_END];
            for (int i = STONE_ART; i < GEAR_ART_END; i++) {
                if ((missing & (1 << i)) != 0 && images[i] != null)
                    art[i] = BitmapFactory.decodeByteArray(images[i], 0, images[i].length);
            }
            return art;
        } catch (RuntimeException | UnsatisfiedLinkError unavailable) {
            return null;
        }
    }

    private String number(JSONObject source, String key) {
        return String.format(Locale.US, "%,d", source.optInt(key));
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }

    private boolean compact() {
        return availableWidth() < 428;
    }

    private float availableWidth() {
        var config = getContext().getResources().getConfiguration();
        return config.screenWidthDp / Math.max(config.fontScale, 1f);
    }

    private boolean compactVerticalText() {
        var config = getContext().getResources().getConfiguration();
        return config.fontScale >= 1.3f && config.screenHeightDp / config.fontScale < 330;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout horizontal() {
        return new LinearLayout(getContext());
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private LinearLayout.LayoutParams spacedButton() {
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-2, -2);
        space.setMarginStart(dp(5));
        return space;
    }

    private void append(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-1, -2);
        space.topMargin = dp(top);
        parent.addView(child, space);
    }

    private void rule(LinearLayout layout) {
        View line = new View(getContext());
        line.setBackgroundColor(EDGE);
        layout.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private static void setText(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(TEXT);
        view.setPadding(0, dp(2), 0, dp(2));
        return view;
    }

    private TextView heading(String text, int size) {
        TextView view = label(text, size, PAPER);
        view.setTypeface(size >= 24 ? HEADING : MEDIUM);
        view.setAccessibilityHeading(true);
        return view;
    }

    private TextView overlayLabel(String text, int size, int color) {
        TextView view = label(text, size, color);
        view.setBackground(surface(INK, color == GOLD ? GOLD : 0, 5));
        view.setPadding(dp(8), dp(4), dp(8), dp(4));
        return view;
    }

    private Button button(String text, Runnable action) {
        Button view = new Button(getContext());
        view.setText(text);
        view.setAllCaps(false);
        view.setTextSize(14);
        view.setTypeface(MEDIUM);
        view.setMinWidth(dp(48));
        view.setMinimumWidth(dp(48));
        view.setMinHeight(dp(48));
        view.setMinimumHeight(dp(48));
        view.setStateListAnimator(null);
        styleButton(view, false);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private void styleButton(Button button, boolean primary) {
        int fill = primary ? GOLD : PANEL;
        button.setBackground(states(surface(fill, primary ? GOLD : CONTROL_EDGE, 6),
                surface(fill, primary ? PAPER : GOLD, 6), surface(primary ? PAPER : SELECTED, GOLD, 6)));
        button.setPadding(dp(10), dp(4), dp(10), dp(4));
        button.setTextColor(new ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{primary ? INK : MUTED, primary ? INK : PAPER}));
    }

    private void styleTab(int index, boolean selected) {
        Button button = tabs[index];
        button.setSelected(selected);
        String symbol = TAB_SYMBOLS[index];
        if (compactVerticalText()) {
            button.setText(tabText.label(index));
        } else {
            SpannableString title = new SpannableString(symbol + "\n" + tabText.label(index));
            title.setSpan(new ForegroundColorSpan(selected ? PINK : GOLD), 0, symbol.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            title.setSpan(new RelativeSizeSpan(1.45f), 0, symbol.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            button.setText(title);
        }
        button.setTextColor(selected ? 0xffffd9eb : MUTED);
        Drawable background = selected
                ? accentEdge(new ColorDrawable(0xff2e1a2c), Gravity.TOP, PINK, 2) : new ColorDrawable(BAR);
        button.setBackground(states(background, surface(BAR, GOLD, 1), new ColorDrawable(SELECTED)));
        button.setPadding(dp(3), dp(4), dp(3), dp(4));
    }

    private static StateListDrawable states(Drawable normal, Drawable focus, Drawable pressed) {
        StateListDrawable drawable = new StateListDrawable();
        drawable.addState(new int[]{android.R.attr.state_pressed}, pressed);
        drawable.addState(new int[]{android.R.attr.state_focused}, focus);
        drawable.addState(new int[]{}, normal);
        return drawable;
    }

    private Drawable surface(int color, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private static GradientDrawable gradient(int top, int bottom) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
    }

    private Drawable accentEdge(Drawable base, int gravity, int color, int thickness) {
        LayerDrawable accent = new LayerDrawable(new Drawable[]{base, new ColorDrawable(color)});
        accent.setLayerGravity(1, gravity);
        if (gravity == Gravity.TOP) accent.setLayerHeight(1, dp(thickness));
        else accent.setLayerWidth(1, dp(thickness));
        return accent;
    }
}
