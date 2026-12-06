// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.os.Trace;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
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
@Config(sdk = {33, 35}, manifest = Config.NONE,
        shadows = {CompanionMapSourceAgeTest.Source.class, CompanionMapSourceAgeTest.Traces.class})
public class CompanionMapSourceAgeTest {
    private static final int PAUSE = 32, DISTRICT = PAUSE | 64 | 2048;
    private static final String PRESENT = "GR2MapPresent", AGE = "GR2MapSourceAgeMs=";
    private static final String TICKET = "GR2MapPublishedTicket=";
    private CompanionPresentation p;

    @Implements(CompanionPresentation.class)
    public static class Source extends ShadowDialog {
        @Implementation protected static boolean nativeMapFrameIsCurrent(long page, long view) {
            return page == 10 && view == 20;
        }
    }

    @Implements(Trace.class)
    public static class Traces {
        static boolean enabled;
        static final List<String> publications = new ArrayList<>();
        static final List<String> ages = new ArrayList<>();
        static final List<String> tickets = new ArrayList<>();
        static final ThreadLocal<ArrayDeque<String>> stack = ThreadLocal.withInitial(ArrayDeque::new);

        @Implementation protected static boolean isEnabled() { return enabled; }
        @Implementation protected static void beginSection(String label) {
            if (PRESENT.equals(label)) publications.add(label);
            if (label.startsWith(AGE)) {
                assertEquals("Age is an exact publication child", PRESENT, stack.get().peek());
                ages.add(label);
            }
            if (label.startsWith(TICKET)) {
                assertEquals("Ticket is an exact publication child", PRESENT, stack.get().peek());
                tickets.add(label);
            }
            stack.get().push(label);
        }
        @Implementation protected static void endSection() {
            if (!stack.get().isEmpty()) stack.get().pop();
        }
    }

    @Before public void setup() throws Exception {
        open(false);
    }

    private void open(boolean qa) throws Exception {
        if (p != null) p.onStop();
        Context app = RuntimeEnvironment.getApplication();
        Context c = new ContextWrapper(app) {
            @Override public String getPackageName() {
                return qa ? "org.gr2port.android.companionqa" : "org.gr2port.android";
            }
        };
        p = new CompanionPresentation(c, c.getSystemService(DisplayManager.class).getDisplay(0), 0);
        p.onCreate(null);
        set("nativeMapVisible", true);
        Traces.enabled = true;
        Traces.publications.clear();
        Traces.ages.clear();
        Traces.tickets.clear();
        Traces.stack.remove();
    }

    @After public void stop() { p.onStop(); }

    private void set(String name, Object value) throws Exception {
        Field f = p.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(p, value);
    }

    private void frame(int mode, long request, Bitmap bitmap, long source, long now,
                       long page, long view, long projection) throws Exception {
        frame(mode, 1L, request, bitmap, source, now, page, view, projection);
    }

    private void frame(int mode, long wanted, long request, Bitmap bitmap, long source, long now,
                       long page, long view, long projection) throws Exception {
        set("gameState", mode);
        set("nativeMapRequest", wanted);
        Method m = p.getClass().getDeclaredMethod("publishMapFrame", long.class, int.class, Bitmap.class,
                long.class, long.class, long.class, long.class, int.class, long.class);
        m.setAccessible(true);
        m.invoke(p, request, mode, bitmap, source, page, view, projection, mode & 2048, now);
    }

    private Bitmap bitmap() { return Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888); }

    @Test public void exactDedicatedSourceSupportsZeroAndTheLastFreshMillisecond() throws Exception {
        frame(DISTRICT, 1, bitmap(), 1000, 1000, 10, 20, 30);
        frame(DISTRICT, 1, bitmap(), 1001, 1001 + CompanionUiState.MAP_INPUT_MS - 1, 10, 20, 31);
        assertEquals(List.of(PRESENT, PRESENT), Traces.publications);
        assertEquals(List.of(AGE + 0, AGE + (CompanionUiState.MAP_INPUT_MS - 1)), Traces.ages);
    }

    @Test public void pauseFallbackAndUnstampedPreviewDoNotManufactureAge() throws Exception {
        frame(PAUSE, 1, bitmap(), 1000, 1000, 0, 0, 0);
        frame(DISTRICT, 1, bitmap(), 1100, 1100, 10, 20, 0);
        assertEquals(List.of(PRESENT, PRESENT), Traces.publications);
        assertTrue(Traces.ages.isEmpty());
    }

    @Test public void ordinaryPauseMapRequiresFreshSourceTimeEvenWithoutDedicatedIdentity() throws Exception {
        frame(PAUSE, 1, bitmap(), 0, 1000, 0, 0, 0);
        frame(PAUSE, 1, bitmap(), 1000, 1000 + CompanionUiState.MAP_INPUT_MS, 0, 0, 0);
        assertTrue(Traces.publications.isEmpty());
        frame(PAUSE, 1, bitmap(), 1000, 1001, 0, 0, 0);
        assertEquals(List.of(PRESENT), Traces.publications);
        assertTrue(Traces.ages.isEmpty()); // Still not a dedicated guest draw.
    }

    @Test public void staleFutureAndRejectedFramesPublishNothing() throws Exception {
        frame(DISTRICT, 1, bitmap(), 1000, 1000 + CompanionUiState.MAP_INPUT_MS, 10, 20, 30);
        frame(DISTRICT, 1, bitmap(), 1001, 1000, 10, 20, 30);
        frame(DISTRICT, 1, bitmap(), 1000, 1000, 10, 99, 30);
        frame(DISTRICT, 2, bitmap(), 1000, 1000, 10, 20, 30);
        frame(DISTRICT, 1, null, 1000, 1000, 10, 20, 30);
        assertTrue(Traces.publications.isEmpty());
        assertTrue(Traces.ages.isEmpty());
    }

    @Test public void tracingDisabledDoesNotEmitAgeLabels() throws Exception {
        Traces.enabled = false;
        frame(DISTRICT, 1, bitmap(), 950, 1000, 10, 20, 30);
        assertEquals(List.of(PRESENT), Traces.publications);
        assertTrue(Traces.ages.isEmpty());
    }

    @Test public void exactQaTicketOnlyFollowsAcceptedDedicatedOrOrdinaryPublication() throws Exception {
        open(true);
        frame(DISTRICT, 12, 11, bitmap(), 1000, 1000, 10, 20, 30); // Superseded.
        frame(DISTRICT, 12, 12, bitmap(), 1000, 1000 + CompanionUiState.MAP_INPUT_MS, 10, 20, 30);
        frame(DISTRICT, 18, 18, bitmap(), 1000, 1001, 10, 20, 30);
        frame(PAUSE, Long.MAX_VALUE, Long.MAX_VALUE, bitmap(), 1010, 1011, 0, 0, 0);
        assertEquals(List.of(PRESENT, PRESENT), Traces.publications);
        assertEquals(List.of(TICKET + 18, TICKET + Long.MAX_VALUE), Traces.tickets);
        assertEquals(List.of(AGE + 1), Traces.ages);
    }

    @Test public void ticketTraceIsQuietOutsideQaOrWhenTraceDisabled() throws Exception {
        frame(DISTRICT, 1, bitmap(), 1000, 1000, 10, 20, 30);
        assertEquals(List.of(PRESENT), Traces.publications);
        assertTrue(Traces.tickets.isEmpty());
        open(true);
        Traces.enabled = false;
        frame(DISTRICT, 1, bitmap(), 1000, 1000, 10, 20, 30);
        assertEquals(List.of(PRESENT), Traces.publications);
        assertTrue(Traces.tickets.isEmpty());
    }
}
