// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static org.gr2port.android.CompanionCompositionPreview.Guide.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {33, 35}, manifest = Config.NONE)
public class CompanionCompositionGuidesTest {
    private static final int COLOR = 0xff708090, BAR = 0xff321111;
    private final Context app = RuntimeEnvironment.getApplication();

    private static Bitmap source(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(COLOR);
        b.setDensity(Bitmap.DENSITY_NONE);
        return b;
    }
    private static Bitmap render(CompanionCompositionPreview v, int w, int h) {
        v.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(BAR);
        v.draw(new Canvas(b));
        return b;
    }
    private static byte[] png(Bitmap b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out));
        return out.toByteArray();
    }
    @Test public void linesAndMasksRespectLetterboxAndNeverChangeSource() {
        Bitmap input = source(180, 90);
        byte[] original = png(input);
        CompanionCompositionPreview view = new CompanionCompositionPreview(app);
        view.setImageBitmap(input);
        Bitmap off = render(view, 180, 180);
        assertEquals(COLOR, off.getPixel(60, 60));
        view.setGuide(THIRDS);
        Bitmap grid = render(view, 180, 180);
        assertNotEquals(COLOR, grid.getPixel(60, 60));
        assertEquals(COLOR, grid.getPixel(55, 60));
        assertEquals(BAR, grid.getPixel(60, 43));
        assertEquals(BAR, grid.getPixel(60, 136));
        view.setGuide(SQUARE);
        Bitmap square = render(view, 180, 180);
        assertNotEquals(COLOR, square.getPixel(5, 80));
        assertEquals(COLOR, square.getPixel(46, 80));
        assertEquals(BAR, square.getPixel(5, 40));
        view.setGuide(WIDE);
        Bitmap wide = render(view, 180, 180);
        assertNotEquals(COLOR, wide.getPixel(90, 48));
        assertEquals(COLOR, wide.getPixel(90, 56));
        assertEquals(BAR, wide.getPixel(90, 40));
        assertArrayEquals(original, png(input));
    }
    @Test public void paddingPillarboxAndNoFrameDoNotAcquireOverlay() {
        CompanionCompositionPreview view = new CompanionCompositionPreview(app);
        view.setPadding(10, 20, 30, 40);
        view.setGuide(SQUARE);
        Bitmap empty = render(view, 220, 240);
        assertEquals(BAR, empty.getPixel(100, 30));
        view.setImageBitmap(source(90, 180));
        Bitmap square = render(view, 220, 240);
        assertEquals(BAR, square.getPixel(50, 30));   // pillarbox
        assertEquals(BAR, square.getPixel(100, 10)); // padding
        assertNotEquals(COLOR, square.getPixel(100, 30));
        assertEquals(COLOR, square.getPixel(100, 66));
        assertNotEquals(COLOR, square.getPixel(100, 190));
    }
    private static Object field(CompanionPresentation view, String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(view);
    }
    @Test @SuppressWarnings("unchecked") public void reviewAlwaysShowsUnguidedPixelsThenRestoresLiveMode() throws Exception {
        CompanionPresentation page = new CompanionPresentation(app, app.getSystemService(DisplayManager.class).getDisplay(0), 3);
        page.onCreate(null);
        try {
            LinearLayout actions = (LinearLayout) field(page, "cameraActions");
            Button guide = null;
            for (int i = 0; i < actions.getChildCount(); ++i) {
                View child = actions.getChildAt(i);
                if (child instanceof Button && "Guides: Off".contentEquals(((Button)child).getText())) guide = (Button)child;
            }
            assertNotNull(guide);
            assertTrue(actions.indexOfChild(guide) > actions.indexOfChild((View)field(page, "captureButton")));
            assertTrue(actions.indexOfChild(guide) > actions.indexOfChild((View)field(page, "reviewLatest")));
            for (String next : new String[]{"Thirds","Square 1:1","Cinema 2.39:1","Off","Thirds"}) {
                assertTrue(guide.performClick());
                assertEquals("Guides: " + next, guide.getText().toString());
            }
            String receipt = "CUSA03694_20261205_231000_123_game_000001.png";
            ((List<String>)field(page, "photoReceipts")).add(receipt);
            assertTrue(((View)field(page, "reviewLatest")).performClick());
            assertEquals(View.GONE, actions.getVisibility());
            CompanionCompositionPreview view = (CompanionCompositionPreview) field(page, "cameraPreview");
            Bitmap input = source(180, 90);
            view.setImageBitmap(input); // Simulate the saved-review decoder's result.
            assertEquals(COLOR, render(view, 180, 180).getPixel(60, 60));
            assertTrue(((View)field(page, "backToLive")).performClick());
            assertEquals(View.VISIBLE, actions.getVisibility());
            view.setImageBitmap(input);
            assertNotEquals(COLOR, render(view, 180, 180).getPixel(60, 60));
        } finally { page.onStop(); }
    }
}
