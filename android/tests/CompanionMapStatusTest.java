// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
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
        @Implementation protected static long[] nativeMapTransitionResult(long id) { return reply; }
        @Implementation protected static void nativeCancelMapTransition(long id) { }
        @Implementation protected static boolean nativeMapFrameIsCurrent(long page, long view) {
            return page == 1 && view == 2;
        }
    }

    private static final int DISTRICT = 32 | 64 | 2048, FOLLOWING = 512;
    private CompanionPresentation p;
    @Before public void setUp() {
        Source.reply = null;
        Context c = RuntimeEnvironment.getApplication();
        p = new CompanionPresentation(c, c.getSystemService(DisplayManager.class).getDisplay(0), 0);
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
        invoke("publishMapFrame", new Class<?>[]{long.class,int.class,Bitmap.class,long.class,
                long.class,long.class,long.class,long.class}, id,DISTRICT,
                Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888),produced,1L,2L,3L,now);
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
