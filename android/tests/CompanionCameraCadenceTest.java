// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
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
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionCameraCadenceTest.Demand.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class CompanionCameraCadenceTest {
    @Implements(CompanionPresentation.class)
    public static class Demand extends ShadowDialog {
        static int requests, cancels;
        @Implementation protected static long nativeRequestPreview() { ++requests; return 0; }
        @Implementation protected static void nativeCancelCameraPreviews() { ++cancels; }
        @Implementation protected static long nativeLatestScreenshot() { return 0; }
        @Implementation protected static int nativeTakeViewfinderResult(long request) { return 1; }
    }
    private CompanionPresentation view;
    private Button rate;
    @Before public void start() throws Exception {
        Demand.requests = Demand.cancels = 0;
        Context ctx = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(ctx, ctx.getSystemService(DisplayManager.class).getDisplay(0), 3);
        view.setActivityForeground(true);
        view.onCreate(null);
        view.onStart();
        set("gameState", 4);
        call("updateCameraPictureEpoch", new Class<?>[]{long.class}, 1L);
        rate = (Button)get("framingButton");
    }
    @After public void stop() { view.onStop(); }
    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private Object get(String name) throws Exception { return field(name).get(view); }
    private void set(String name, Object value) throws Exception { field(name).set(view, value); }
    private void call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        m.invoke(view, args);
    }
    private void poll(long now) throws Exception { call("pollCamera", new Class<?>[]{long.class}, now); }
    private void show(int tab) throws Exception { call("showPage", new Class<?>[]{int.class}, tab); }
    private void publish(long id, long start, long source, long now) throws Exception {
        set("cameraRequest", id);
        set("cameraRequestTime", start);
        call("publishCameraFrame", new Class<?>[]{long.class, Bitmap.class, long.class, long.class, long.class},
                id, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888), source, 1L, now);
    }
    @Test public void onlyOptInHealthyGameCameraGoesFasterAndNeverPresentsAnOlderFrame() throws Exception {
        assertTrue(rate.isEnabled());
        publish(1, 1000, 1030, 1050);
        assertEquals(2050L, get("nextCameraFrame")); // Default even with the in-game camera open.
        rate.performClick();
        assertEquals("Preview: up to 4 fps", rate.getText().toString());
        poll(2049);
        assertEquals(0, Demand.requests); // The toggle does not bypass the remaining cooldown.
        publish(2, 2050, 2070, 2080);
        assertEquals(2330L, get("nextCameraFrame"));
        publish(3, 2330, 2350, 2600); // Request or source lag: use the conservative interval.
        assertEquals(3600L, get("nextCameraFrame"));
        ImageView image = (ImageView)get("cameraPreview");
        Object current = image.getDrawable();
        publish(4, 3600, 2340, 3610); // Valid epoch, still within TTL, but went backwards.
        assertSame(current, image.getDrawable());
        assertEquals(2350L, get("cameraFrameTime"));
        assertEquals(4610L, get("nextCameraFrame"));
        call("updateCameraPreview", new Class<?>[]{long.class}, 4650L);
        assertTrue(((TextView)get("cameraCaption")).getText().toString().contains("2s old"));
        call("updateCameraPreview", new Class<?>[]{long.class}, 5350L);
        assertNull(image.getDrawable()); // Never re-date the bitmap to when it arrived.
        assertEquals("Game view", ((TextView)get("cameraCaption")).getText().toString());
        set("gameState", 0);
        call("updateCameraControls", new Class<?>[0]);
        assertEquals(View.GONE, rate.getVisibility());
        publish(5, 5400, 5420, 5430);
        assertEquals(6430L, get("nextCameraFrame")); // Idle game preview, even after opting in.
    }
    @Test public void commandsRefreshOnlyOnConfirmationAndHiddenOrBusyViewsHaveNoDemand() throws Exception {
        rate.performClick();
        set("nextCameraFrame", 11000L);
        set("cameraRequest", 10L);
        call("refreshAfterCameraTransition", new Class<?>[]{int.class}, 4);
        assertEquals(10L, get("cameraRequest")); // No confirmed transition.
        call("refreshAfterCameraTransition", new Class<?>[]{int.class}, 0);
        assertEquals(1, Demand.cancels);
        assertEquals(0L, get("nextCameraFrame"));
        set("viewfinderRequest", 8L);
        poll(2300);
        assertEquals(0, Demand.requests);
        set("nextCameraFrame", 8000L);
        call("pollViewfinderCommand", new Class<?>[0]);
        assertEquals(0L, get("viewfinderRequest"));
        assertEquals(0L, get("nextCameraFrame"));
        set("gameState", 4 | 16);
        poll(2400);
        set("gameState", 4);
        set("screenshotRequest", 5L);
        poll(2400);
        set("screenshotRequest", 0L);
        assertEquals(0, Demand.requests);
        poll(2400); // Native refusal / unavailable renderer.
        assertEquals(1, Demand.requests);
        assertEquals(3400L, get("nextCameraFrame"));
        poll(2700);
        assertEquals(1, Demand.requests);
        call("rememberPhoto", new Class<?>[]{String.class}, "CUSA03694_20261205_231000_123_game_000001.png");
        ((Button)get("reviewLatest")).performClick();
        poll(3500);
        assertEquals(1, Demand.requests);
        ((Button)get("backToLive")).performClick();
        poll(3600);
        assertEquals(2, Demand.requests);
        view.setActivityForeground(false);
        poll(6000);
        assertEquals(2, Demand.requests);
        view.setActivityForeground(true);
        show(0);
        poll(8000);
        assertEquals(2, Demand.requests);
        show(3);
        assertFalse((boolean)get("smootherFraming"));
    }
}
