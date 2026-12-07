// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionMapStatusTest.Source.class)
public class CompanionMapStatusTest {
    @Implements(CompanionPresentation.class)
    public static class Source extends ShadowDialog {
        static long[] reply;
        static int genericAction, transitionAction;
        static boolean holdAccepted;
        static int holdRequests;
        static int autoDrags;
        static long[] holdDragSource;
        @Implementation protected static boolean nativeMapDrag(float x, float y, boolean active) {
            if (active) ++autoDrags;
            return true;
        }
        @Implementation protected static boolean nativeMapHoldDrag(float x, float y, long page, long view,
                long projection) {
            holdDragSource = new long[]{page, view, projection};
            return true;
        }
        @Implementation protected static boolean nativeSetMapHoldAfterPan(boolean hold) {
            ++holdRequests;
            return holdAccepted;
        }
        @Implementation protected static void nativeSetMapRequested(boolean want) { }
        @Implementation protected static boolean nativeAction(int action) {
            genericAction = action; return true;
        }
        @Implementation protected static long nativeRequestMapTransition(int action, long page, long view,
                long projection, float x, float y) {
            transitionAction = action; return 77L;
        }
        @Implementation protected static long[] nativeMapTransitionResult(long id) { return reply; }
        @Implementation protected static void nativeCancelMapTransition(long id) { }
        @Implementation protected static boolean nativeMapFrameIsCurrent(long page, long view) {
            return page == 1 && view == 2;
        }
    }

    private static final int DISTRICT = 32 | 64 | 2048, FOLLOWING = 512, HELD = 8192;
    private CompanionPresentation p;
    @Before public void setUp() {
        Source.reply = null;
        Source.genericAction = Source.transitionAction = -1;
        Source.holdAccepted = true;
        Source.holdRequests = 0;
        Source.autoDrags = 0;
        Source.holdDragSource = null;
        open(false);
    }
    private void open(boolean qa) {
        open(qa, 1);
    }
    private void open(boolean qa, int language) {
        if (p != null) p.onStop();
        Context c = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public String getPackageName() {
                return qa ? "org.gr2port.android.companionqa" : "org.gr2port.android";
            }
        };
        p = new CompanionPresentation(c, c.getSystemService(DisplayManager.class).getDisplay(0),
                CompanionViewState.DEFAULT, language);
        p.onCreate(null);
    }
    @After public void finish() { p.onStop(); }
    private Field field(String name) throws Exception {
        Field f = p.getClass().getDeclaredField(name); f.setAccessible(true); return f;
    }
    private void set(String name, Object v) throws Exception { field(name).set(p, v); }
    private Object get(String name) throws Exception { return field(name).get(p); }
    private void invoke(String name, Class<?>[] sig, Object... args) throws Exception {
        Method m = p.getClass().getDeclaredMethod(name, sig); m.setAccessible(true); m.invoke(p, args);
    }
    private void refresh() throws Exception { invoke("updateMapFrameState", new Class<?>[0]); }
    private void visible(boolean value) throws Exception {
        invoke("setNativeMapVisible", new Class<?>[]{boolean.class}, value);
    }
    private void tick(long now) throws Exception {
        invoke("updateMapInput", new Class<?>[]{long.class}, now);
    }
    private TextView status() throws Exception { return (TextView)get("nativeMapStatus"); }
    private void says(String expected) throws Exception {
        assertEquals(View.VISIBLE, status().getVisibility());
        assertEquals(expected, status().getText().toString());
        assertFalse(((Button)get("zoomInButton")).isEnabled());
    }
    private void frame(long id, long produced, long now) throws Exception {
        frame(id, DISTRICT, 1L, 2L, 3L, 2048 | FOLLOWING, produced, now);
    }
    private void frame(long id, int mode, long page, long view, long projection, int flags,
                       long produced, long now) throws Exception {
        invoke("publishMapFrame", new Class<?>[]{long.class,int.class,Bitmap.class,long.class,
                long.class,long.class,long.class,int.class,long.class}, id,mode,
                Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888),produced,page,view,projection,flags,now);
    }
    private void enterMap() throws Exception {
        set("gameState", DISTRICT | FOLLOWING);
        visible(true);
    }
    private void firstFrame() throws Exception {
        set("nativeMapRequest", 7L);
        frame(7L, 100L, 100L);
        assertEquals(View.GONE, status().getVisibility());
    }

    @Test public void frenchMapStatusKeepsPauseWaitingAndTimeoutDistinct() throws Exception {
        open(false, 2);
        says("En attente des donn\u00e9es du jeu");
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, status().getAccessibilityLiveRegion());
        p.onStart();
        p.setActivityForeground(true);
        enterMap();
        says("En attente de la premi\u00e8re image de la carte");
        firstFrame();
        p.setActivityForeground(false);
        says("Compagnon en pause. Revenez au jeu.");
        p.setActivityForeground(true);
        says("En attente de la premi\u00e8re image de la carte");
        set("mapTransitionRequest", 44L);
        set("mapTransitionDeadline", 200L);
        refresh();
        says("Changement de vue de la carte\u2026");
        tick(200L);
        says("Le changement de carte n\u2019a pas abouti \u00e0 temps. Actualisation de la vue\u2026");
    }

    @Test public void heldBrowseIsNotAnOrdinaryBuildControlOrInference() throws Exception {
        enterMap(); firstFrame();
        assertNull(get("mapFollowModeButton"));
        set("nativeMapRequest", 8L);
        frame(8L, DISTRICT, 1, 2, 4, 2048 | HELD, 102, 103);
        assertEquals(View.GONE, ((TextView)get("mapFollow")).getVisibility());
        assertEquals(0, Source.holdRequests);
    }

    @Test public void qaPolicyRequiresAcceptanceAndAFreshPostOptInHeldDraw() throws Exception {
        open(true);
        enterMap();
        long now = SystemClock.elapsedRealtime();
        set("mapDemandPublished", true);
        set("nativeMapRequest", 8L);
        frame(8L, DISTRICT, 1, 2, 3, 2048 | FOLLOWING, now, now);
        Button follow = (Button)get("mapFollowModeButton");
        TextView badge = (TextView)get("mapFollow");
        assertEquals("Auto", follow.getText().toString());
        assertEquals(View.VISIBLE, follow.getVisibility());
        invoke("queueMapPan", new Class<?>[]{float.class,float.class}, .02f, .04f);
        assertEquals(1, Source.autoDrags);
        assertNull(Source.holdDragSource);

        Source.holdAccepted = false;
        assertTrue(follow.performClick());
        assertEquals("Auto", follow.getText().toString());
        Source.holdAccepted = true;
        assertTrue(follow.performClick());
        assertEquals(2, Source.holdRequests);
        assertEquals("Hold", follow.getText().toString());
        assertEquals("Following Kat", badge.getText().toString());
        set("nativeMapRequest", 9L);
        frame(9L, DISTRICT, 1, 2, 4, 2048 | HELD, now, now);
        assertEquals(View.GONE, badge.getVisibility()); // retired policy's receipt
        set("nativeMapRequest", 10L);
        frame(10L, DISTRICT, 1, 2, 5, 2048 | HELD, now + 1, now + 1);
        assertEquals("Map held", badge.getText().toString());
        invoke("queueMapPan", new Class<?>[]{float.class,float.class}, .03f, .05f);
        assertArrayEquals(new long[]{1,2,5}, Source.holdDragSource);
        assertEquals(1, Source.autoDrags);
        int world = 32 | 64 | 256;
        set("gameState", world);
        set("nativeMapRequest", 11L);
        frame(11L, world, 1, 2, 6, 256, now + 2, now + 2);
        invoke("queueMapPan", new Class<?>[]{float.class,float.class}, .02f, .04f);
        assertEquals(2, Source.autoDrags); // World keeps its old drag path, even while opted in.
        assertEquals(View.GONE, follow.getVisibility());
        tick(now + 502);
        assertEquals(View.GONE, badge.getVisibility());
        assertEquals(View.GONE, follow.getVisibility());

        invoke("updateMapDemand", new Class<?>[0]); // leaving the running visit
        assertEquals("Auto", follow.getText().toString());
        assertEquals(false, get("mapHoldAfterPan"));
    }

    @Test @Config(qualifiers = "w320dp-h360dp-mdpi")
    public void qaBrowseChoiceDoesNotCrowdOtherControlsOnSmallDisplay() throws Exception {
        open(true);
        p.setActivityForeground(true);
        enterMap();
        set("gameState", DISTRICT | 4096);
        set("nativeMapRequest", 7L);
        frame(7L, DISTRICT, 1, 2, 3, 2048 | FOLLOWING, 100, 100);
        ViewGroup root = (ViewGroup)get("root");
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 360);
        Rect follow = bounds(root, "mapFollowModeButton");
        assertTrue(follow.toString(), follow.width() >= 48 && follow.height() >= 48 &&
                follow.left >= 0 && follow.top >= 0 && follow.right <= 320 && follow.bottom <= 360);
        for (String name : new String[]{"zoomInButton", "zoomOutButton", "centerMapButton",
                "clearMapWaypoint", "mapMarkers"}) {
            assertFalse(name, Rect.intersects(follow, bounds(root, name)));
        }
    }

    private Rect bounds(ViewGroup root, String name) throws Exception {
        View view = (View)get(name);
        assertEquals(name, View.VISIBLE, view.getVisibility());
        Rect box = new Rect(0, 0, view.getWidth(), view.getHeight());
        root.offsetDescendantRectToMyCoords(view, box);
        return box;
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h360dp-mdpi")
    public void frenchMapNavigationAndAccessibilityLabelsFollowTheVisibleMapMode() throws Exception {
        open(false, 2);
        enterMap();
        firstFrame();
        Button world = (Button)get("worldMapButton");
        Button menu = (Button)get("quickMenuButton");
        assertEquals("Monde", world.getText().toString());
        assertEquals("Carte du monde", world.getContentDescription().toString());
        assertEquals("Menu rapide", menu.getContentDescription().toString());
        assertEquals("Agrandir", ((View)get("zoomInButton")).getContentDescription().toString());
        assertEquals("R\u00e9duire", ((View)get("zoomOutButton")).getContentDescription().toString());
        assertEquals("Centrer sur Kat", ((View)get("centerMapButton")).getContentDescription().toString());

        int worldState = 32 | 64 | 256;
        set("gameState", worldState);
        set("nativeMapRequest", 8L);
        frame(8L, worldState, 1L, 2L, 4L, 256, 102L, 103L);
        assertEquals("Quartier", world.getText().toString());
        assertEquals("Revenir \u00e0 la carte du quartier", world.getContentDescription().toString());
        assertEquals("Carte du monde", ((TextView)get("areaStatus")).getText().toString());
        assertEquals("Choisir un quartier", ((View)get("selectMapButton")).getContentDescription().toString());
        ViewGroup root = (ViewGroup)get("root");
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 360);
        Rect worldBounds = bounds(root, "worldMapButton");
        assertTrue(worldBounds.toString(), worldBounds.width() >= 48 && worldBounds.height() >= 48
                && worldBounds.left >= 0 && worldBounds.right <= 320);
        assertFalse(Rect.intersects(worldBounds, bounds(root, "quickMenuButton")));

        set("gameState", 32 | 64 | 1024);
        invoke("updateMapHeader", new Class<?>[0]);
        assertEquals("Fermer le menu de la carte", menu.getContentDescription().toString());
    }

    @Test public void frenchMapGuidanceIsOnlyExposedForTheCurrentInteractiveView() throws Exception {
        open(false, 2);
        p.setActivityForeground(true);
        enterMap();
        View map = (View)get("nativeMapView");
        Button markers = (Button)get("mapMarkers");
        TextView follow = (TextView)get("mapFollow");
        assertNull(map.getContentDescription());
        firstFrame();
        assertEquals("Carte du quartier. Utilisez Voir les rep\u00e8res pour choisir un point de passage.",
                map.getContentDescription().toString());
        assertEquals(View.VISIBLE, markers.getVisibility());
        assertEquals("Rep\u00e8res", markers.getText().toString());
        assertEquals("Voir les rep\u00e8res de cette carte", markers.getContentDescription().toString());
        assertEquals("Suivi de Kat", follow.getText().toString());

        int world = 32 | 64 | 256;
        set("gameState", world);
        set("nativeMapRequest", 8L);
        frame(8L, world, 1L, 2L, 4L, 256, 102L, 103L);
        assertTrue(map.getContentDescription().toString().contains("Choisir un quartier"));
        assertEquals(View.GONE, markers.getVisibility());
        assertEquals(View.GONE, follow.getVisibility());
        p.setActivityForeground(false);
        assertNull(map.getContentDescription());
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, map.getImportantForAccessibility());
    }

    @Test public void followBadgeUsesOnlyTheAcceptedDrawNotTheLatestPolledFollowingBit() throws Exception {
        enterMap();
        TextView badge = (TextView)get("mapFollow");
        set("nativeMapRequest", 3L);
        frame(3L,DISTRICT,1L,2L,3L,2048,100L,100L);
        assertEquals("No positive evidence of either following or browsing", View.GONE, badge.getVisibility());
        assertTrue(((Button)get("centerMapButton")).isEnabled());
        set("gameState", DISTRICT);
        set("nativeMapRequest", 4L);
        frame(4L,DISTRICT,1L,2L,4L,2048 | FOLLOWING,120L,120L);
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertEquals("Following Kat", badge.getText().toString());
        set("nativeMapRequest", 5L);
        frame(5L,DISTRICT,1L,2L,5L,2048,130L,700L); // rejected, not a new display
        assertEquals(4L, get("nativeMapFrameProjection"));
        assertEquals(View.GONE, badge.getVisibility()); // last accepted draw has expired
    }

    @Test public void centerIsDistrictOnlyWhileSeparateWorldBackStillUsesItsTransaction() throws Exception {
        int world = 32 | 64 | 256;
        set("gameState", world); visible(true);
        set("nativeMapRequest", 5L); frame(5L,world,1,2,3,256,200,200);
        assertFalse(((Button)get("centerMapButton")).isEnabled());
        invoke("mapAction", new Class<?>[]{int.class,long.class}, 20, 200L);
        assertEquals(-1,Source.genericAction);
        assertEquals(-1,Source.transitionAction);
        assertTrue(((Button)get("worldMapButton")).isEnabled());
        invoke("mapAction", new Class<?>[]{int.class,long.class}, 17, 200L);
        assertEquals(17,Source.transitionAction); assertEquals(77L,get("mapTransitionRequest"));
        assertEquals(-1,Source.genericAction);
    }

    @Test public void menuUnstampedPauseAndDistrictMismatchNeverShowFollowOrEnableCenter() throws Exception {
        int menu = 32 | 64 | 1024;
        set("gameState", menu); visible(true);
        set("nativeMapRequest", 5L); frame(5L,menu,1,2,3,1024 | FOLLOWING,200,200);
        assertEquals(View.GONE, ((View)get("mapFollow")).getVisibility());
        assertFalse(((Button)get("centerMapButton")).isEnabled());
        set("gameState",32); set("nativeMapRequest", 6L); frame(6L,32,0,0,0,0,220,220);
        assertEquals(View.GONE, ((View)get("mapFollow")).getVisibility());
        assertFalse(((Button)get("centerMapButton")).isEnabled());
        set("gameState",DISTRICT | FOLLOWING);
        set("nativeMapRequest", 7L); frame(7L,DISTRICT,1,2,4,256 | FOLLOWING,240,240);
        assertEquals(View.GONE, ((View)get("mapFollow")).getVisibility());
        assertFalse(((Button)get("centerMapButton")).isEnabled());
    }

    @Test public void waitingStaleAndExpiredReportOnlyAcceptedFramesAndDoNotRepeatAnnouncements() throws Exception {
        says("Waiting for game data");
        set("gameState", 1); // A retained gravity style is not evidence of a current draw or a pause.
        refresh();
        says("Waiting for the game's map");
        enterMap();
        says("Waiting for first map frame");
        set("nativeMapRequest", 3L);
        frame(3L, 100L, 900L); // A queued, already stale read cannot start the observed-frame history.
        says("Waiting for first map frame");
        firstFrame();
        assertEquals("Following Kat", ((TextView)get("mapFollow")).getText().toString());
        assertEquals(View.VISIBLE, ((View)get("mapFollow")).getVisibility());

        final int[] edits = {0};
        status().addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int count, int after) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) { ++edits[0]; }
            public void afterTextChanged(Editable e) {}
        });
        tick(750L);
        says("Showing last map frame");
        assertEquals(View.GONE, ((View)get("mapFollow")).getVisibility());
        tick(800L); refresh(); refresh();
        assertEquals("No per-poll changes in the polite live region", 1, edits[0]);
        set("gameState", 1);
        visible(false); // Source closed and the last frame aged out.
        says("Map interrupted. Waiting for a fresh frame.");
        enterMap(); // Reacquiring the source is still a recovery, not the first ever render.
        says("Map interrupted. Waiting for a fresh frame.");
        firstFrame();
    }

    @Test public void backgroundTabAndSessionBoundariesForgetPriorMapAndRejectRetiredWork() throws Exception {
        p.setActivityForeground(true);
        enterMap(); firstFrame();
        p.setActivityForeground(false);
        says("Companion paused. Return to the game.");
        p.setActivityForeground(true);
        says("Waiting for first map frame");
        enterMap(); firstFrame();
        invoke("showPage", new Class<?>[]{int.class}, 1);
        invoke("showPage", new Class<?>[]{int.class}, 0);
        says("Waiting for first map frame");
        enterMap(); firstFrame();
        set("nativeMapRequest", 89L);
        invoke("observeJournalGeneration", new Class<?>[]{long.class}, 10L);
        invoke("observeJournalGeneration", new Class<?>[]{long.class}, 11L);
        assertEquals(0L, get("nativeMapFrameTime"));
        assertEquals(0L, get("nativeMapRequest"));
        visible(true);
        frame(89L, 200L, 201L); // Complete the old session's worker after the new one appeared.
        says("Waiting for first map frame");
    }

    @Test public void outstandingUnconfirmedAndAcknowledgedSwitchesNeedMatchingFreshFrames() throws Exception {
        enterMap();
        set("mapTransitionRequest", 44L); set("mapTransitionDeadline", 200L);
        refresh(); says("Switching map view\u2026");
        tick(199L); says("Switching map view\u2026");
        tick(200L);
        says("Map change timed out. Refreshing view\u2026");
        set("mapTransitionSettled", false);
        Source.reply = new long[]{1L, 1L, 2L, 3L};
        tick(202L); says("Waiting for the new map frame");
        set("nativeMapRequest", 9L);
        frame(9L, 205L, 206L);
        assertEquals(View.GONE, status().getVisibility());
    }
}
