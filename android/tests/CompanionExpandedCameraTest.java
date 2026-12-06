// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionExpandedCameraTest.Demand.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class CompanionExpandedCameraTest {
    private static final long EPOCH = 9L;
    private static final String RECEIPT = "CUSA03694_20261206_111000_123_game_000002.png";

    @Implements(CompanionPresentation.class)
    public static class Demand extends ShadowDialog {
        static int previews, cancellations, screenshots;
        static String receipt;
        @Implementation protected static long nativeRequestPreview() { ++previews; return 0; }
        @Implementation protected static void nativeCancelCameraPreviews() { ++cancellations; }
        @Implementation protected static long nativeLatestScreenshot() { return 0; }
        @Implementation protected static long nativeRequestScreenshot() { ++screenshots; return 194; }
        @Implementation protected static String nativeScreenshotResult(long id) {
            assertEquals(194L, id);
            return receipt;
        }
    }

    private CompanionPresentation presentation;
    private Resources resources;
    private Configuration previous;
    private ViewGroup root;
    private int width, height;

    @Test @Config(qualifiers = "w320dp-h360dp-mdpi")
    public void fitCenterAndFixedButtonsOnCompactDisplay() throws Exception { layout(320, 360, 1f); }

    @Test @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void fitCenterAndFixedButtonsWithLargeText() throws Exception { layout(480, 420, 2f); }

    @Test @Config(qualifiers = "w800dp-h480dp-mdpi")
    public void fitCenterAndFixedButtonsOnWideDisplay() throws Exception { layout(800, 480, 1f); }

    @Test @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void staysAtOriginalCadenceAndOnlySavesWithAConfirmedCurrentFrame() throws Exception {
        start(480, 420, 1f);
        long now = SystemClock.elapsedRealtime();
        set("cameraRequest", 77L);
        set("nextCameraFrame", now + 42L);
        assertTrue(view("expandCameraButton").performClick());
        assertEquals(77L, get("cameraRequest"));
        assertEquals(now + 42L, get("nextCameraFrame"));
        assertEquals(0, Demand.previews);
        assertEquals(0, Demand.cancellations);
        assertEquals("Waiting for game view", text("cameraPreviewStatus"));
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, view("cameraPreviewStatus").getAccessibilityLiveRegion());
        Button shutter = view("expandedCaptureButton");
        assertFalse(shutter.isEnabled());
        shutter.performClick(); // Even a stale accessibility action cannot enter the PNG path.
        assertEquals(0, Demand.screenshots);

        publishFrame(77L, now);
        assertEquals(now + 1000L, get("nextCameraFrame"));
        assertFalse((boolean) get("smootherFraming"));
        poll(now + 999);
        assertEquals(0, Demand.previews);
        assertEquals(View.GONE, view("cameraPreviewStatus").getVisibility());
        assertEquals("Live preview · <1s old", text("cameraCaption"));
        assertTrue(shutter.isEnabled());
        assertTrue(shutter.performClick());
        assertEquals(1, Demand.screenshots);
        assertEquals("Saving PNG…", text("expandedScreenshotStatus"));
        assertFalse(shutter.isEnabled());
        shutter.performClick();
        assertEquals(1, Demand.screenshots);
        // Native confirmation, not the UI button, determines whether the save succeeded.
        Demand.receipt = RECEIPT;
        call("pollScreenshot", new Class<?>[0]);
        assertEquals("PNG saved.", text("expandedScreenshotStatus"));
        assertEquals("Saved to GR2port screenshots: " + RECEIPT, text("screenshotStatus"));

        ShadowSystemClock.advanceBy(Duration.ofMillis(4000));
        shutter.performClick(); // Expired in between polls.
        assertEquals(1, Demand.screenshots);
        refreshFrameLabels(SystemClock.elapsedRealtime());
        assertFalse(shutter.isEnabled());
        assertEquals("Game view interrupted. Waiting for a fresh frame.", text("cameraPreviewStatus"));
        assertEquals(View.VISIBLE, view("cameraPreviewStatus").getVisibility());
        assertEquals(View.GONE, view("cameraCaption").getVisibility());
        assertNull(((ImageView) get("cameraPreview")).getDrawable());

        set("gameState", -1);
        setEpoch(0L);
        assertEquals("Game view unavailable", text("cameraPreviewStatus"));
        assertFalse(shutter.isEnabled());
        assertTrue(required("Back to Camera").performClick());
        assertFalse((boolean) get("cameraExpanded"));
        assertEquals(0, Demand.previews);
        assertEquals(0, Demand.cancellations);
    }

    @Test @Config(qualifiers = "w480dp-h420dp-mdpi")
    public void backgroundAndTabChangesExitAndPhotoReviewNeverUsesExpandedLiveMode() throws Exception {
        start(480, 420, 1f);
        call("rememberPhoto", new Class<?>[]{String.class}, RECEIPT);
        assertTrue(view("expandCameraButton").performClick());
        view("reviewLatest").performClick(); // An old hidden control cannot expose a gallery photo here.
        assertNull(get("reviewedPhoto"));

        presentation.setActivityForeground(false);
        assertFalse((boolean) get("cameraExpanded"));
        assertEquals(View.GONE, view("expandedCameraPanel").getVisibility());
        assertEquals(View.VISIBLE, view("navigation").getVisibility());
        assertFalse(view("expandCameraButton").isEnabled());
        presentation.setActivityForeground(true);
        assertFalse((boolean) get("cameraExpanded"));

        assertTrue(view("reviewLatest").performClick());
        assertEquals(RECEIPT, get("reviewedPhoto"));
        view("expandCameraButton").performClick();
        assertFalse((boolean) get("cameraExpanded"));
        assertTrue(view("backToLive").performClick());
        assertTrue(view("expandCameraButton").performClick());
        Object old = get("cameraPreview");
        call("showPage", new Class<?>[]{int.class}, 0);
        assertFalse((boolean) get("cameraExpanded"));
        assertEquals(View.GONE, view("expandedCameraPanel").getVisibility());
        call("showPage", new Class<?>[]{int.class}, 3);
        assertNotSame(old, get("cameraPreview"));
        assertFalse((boolean) get("cameraExpanded"));
        assertTrue(view("expandCameraButton").performClick());
        assertEquals(view("expandedPreviewSlot"), view("cameraPreviewFrame").getParent());
    }

    private void layout(int w, int h, float fontScale) throws Exception {
        start(w, h, fontScale);
        publishFrame(16L, SystemClock.elapsedRealtime());
        required("Guides: Off").performClick();
        ImageView image = view("cameraPreview");
        Drawable pixelSource = image.getDrawable();
        RectF normal = fitBounds(image);
        assertEquals(ImageView.ScaleType.FIT_CENTER, image.getScaleType());
        assertEquals(View.VISIBLE, view("navigation").getVisibility());

        ScrollView scroll = view("scroll");
        View entry = view("expandCameraButton");
        Rect box = new Rect(0, 0, entry.getWidth(), entry.getHeight());
        scroll.offsetDescendantRectToMyCoords(entry, box);
        scroll.scrollTo(0, box.centerY() - scroll.getHeight() / 2);
        box.offset(0, -scroll.getScrollY());
        assertTrue("entry outside scroll viewport: " + box,
                new Rect(0, 0, scroll.getWidth(), scroll.getHeight()).contains(box));
        assertTrue(box.height() >= 48 && box.width() >= 48);
        assertTrue(entry.isEnabled());
        assertTrue(entry.performClick());
        measure();

        assertEquals(View.GONE, scroll.getVisibility());
        assertEquals(View.GONE, view("navigation").getVisibility());
        assertEquals("Expanded live view", view("expandedCameraPanel").getAccessibilityPaneTitle());
        assertSame(image, get("cameraPreview"));
        assertSame(pixelSource, image.getDrawable());
        assertEquals(CompanionCompositionPreview.Guide.THIRDS, get("compositionGuide"));
        RectF larger = fitBounds(image);
        assertTrue("unchanged/downsized preview: " + normal + " to " + larger, larger.width() > normal.width());
        assertEquals(640f / 360f, larger.width() / larger.height(), .005f);
        assertTrue("image crop: " + larger,
                new RectF(-.01f, -.01f, image.getWidth() + .01f, image.getHeight() + .01f).contains(larger));
        Rect preview = bounds(image);
        Button exit = required("Back to Camera");
        for (Button button : new Button[]{exit, view("expandedCaptureButton")}) {
            Rect target = bounds(button);
            assertTrue(button.getText() + " clipped: " + target, safeBounds().contains(target));
            assertTrue(button.getText() + " smaller than 48dp", target.width() >= 48 && target.height() >= 48);
            assertTrue(button.getText() + " overlaps preview", target.top >= preview.bottom);
            assertTrue(button.getText() + " truncates accessibility text",
                    button.getLayout().getHeight() <= target.height() - button.getCompoundPaddingTop() -
                            button.getCompoundPaddingBottom());
            assertTrue(button.isEnabled());
        }

        assertTrue(exit.performClick());
        measure();
        assertEquals(View.VISIBLE, scroll.getVisibility());
        assertSame(pixelSource, image.getDrawable());
        assertEquals(normal.width(), fitBounds(image).width(), .01f);
    }

    private void start(int w, int h, float scale) throws Exception {
        Demand.previews = Demand.cancellations = Demand.screenshots = 0;
        Demand.receipt = null;
        width = w;
        height = h;
        Context context = RuntimeEnvironment.getApplication();
        presentation = new CompanionPresentation(context, context.getSystemService(DisplayManager.class).getDisplay(0), 3);
        resources = presentation.getContext().getResources();
        previous = new Configuration(resources.getConfiguration());
        Configuration config = new Configuration(previous);
        config.fontScale = scale;
        resources.updateConfiguration(config, null);
        presentation.setActivityForeground(true);
        presentation.onCreate(null);
        presentation.onStart();
        set("gameState", 4);
        setEpoch(EPOCH);
        root = view("root");
        root.setPadding(7, 11, 13, 25); // Safe edges already resolved by the Presentation.
        measure();
    }

    @After public void stop() {
        try {
            if (presentation != null) presentation.onStop();
        } finally {
            if (resources != null && previous != null) resources.updateConfiguration(previous, null);
        }
    }

    private void measure() {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private Rect safeBounds() {
        return new Rect(root.getPaddingLeft(), root.getPaddingTop(), width - root.getPaddingRight(),
                height - root.getPaddingBottom());
    }

    private Rect bounds(View v) {
        Rect box = new Rect(0, 0, v.getWidth(), v.getHeight());
        root.offsetDescendantRectToMyCoords(v, box);
        return box;
    }

    private static RectF fitBounds(ImageView image) {
        RectF result = new RectF(image.getDrawable().getBounds());
        image.getImageMatrix().mapRect(result);
        return result;
    }

    private Button required(String label) {
        Button button = find(root, label);
        assertNotNull(label, button);
        return button;
    }

    private static Button find(View view, String label) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof Button && label.contentEquals(((Button) view).getText())) return (Button) view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); ++i) {
                Button found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void publishFrame(long request, long now) throws Exception {
        set("cameraRequest", request);
        set("cameraRequestTime", now);
        call("publishCameraFrame", new Class<?>[]{long.class, Bitmap.class, long.class, long.class, long.class},
                request, Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888), now, EPOCH, now);
        measure();
    }

    private void refreshFrameLabels(long now) throws Exception {
        call("updateCameraPreview", new Class<?>[]{long.class}, now);
    }

    private void setEpoch(long epoch) throws Exception {
        call("updateCameraPictureEpoch", new Class<?>[]{long.class}, epoch);
    }

    private void poll(long now) throws Exception { call("pollCamera", new Class<?>[]{long.class}, now); }

    private void call(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = CompanionPresentation.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(presentation, args);
    }

    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private Object get(String name) throws Exception { return field(name).get(presentation); }

    private void set(String name, Object value) throws Exception { field(name).set(presentation, value); }

    @SuppressWarnings("unchecked")
    private <T extends View> T view(String name) throws Exception { return (T) get(name); }

    private String text(String name) throws Exception { return ((TextView) get(name)).getText().toString(); }
}
