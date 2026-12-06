// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.widget.Button;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;

/** A queued SDL press and its worker becoming idle say nothing about what the game displayed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33, 35}, manifest = Config.NONE, shadows = CompanionCameraActionFeedbackTest.Guest.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class CompanionCameraActionFeedbackTest {
    private static final int CAMERA_OUT = 4, BUSY = 16, LIVE = 128;
    @Implements(CompanionPresentation.class)
    public static class Guest extends ShadowDialog {
        static boolean accepts;
        static int state, presses, lastAction;
        static long epoch;
        static final List<Boolean> commandAvailability = new ArrayList<>();
        @Implementation protected static void nativeSetViewfinderCommandsActive(boolean active) {
            commandAvailability.add(active);
        }
        @Implementation protected static long nativeRequestViewfinder(boolean hide) { return 72; }
        @Implementation protected static int nativeState() { return state; }
        @Implementation protected static long nativeGamePictureEpoch() { return epoch; }
        @Implementation protected static long nativeRequestPreview() { return 0; }
        @Implementation protected static long nativeLatestScreenshot() { return 0; }
        @Implementation protected static boolean nativeAction(int action) {
            presses++;
            lastAction = action;
            return accepts;
        }
    }

    private CompanionPresentation view;
    @Before public void start() throws Exception {
        Guest.accepts = true;
        Guest.epoch = 1;
        Guest.presses = Guest.lastAction = 0;
        Guest.commandAvailability.clear();
        Context ctx = RuntimeEnvironment.getApplication();
        view = new CompanionPresentation(ctx, ctx.getSystemService(DisplayManager.class).getDisplay(0), 3);
        view.setActivityForeground(true);
        view.onCreate(null);
        view.onStart();
        put("journalLoading", true); // No game data or renderer in these fixtures.
        poll(LIVE);
    }
    @After public void stop() { view.onStop(); }
    private Field field(String name) throws Exception {
        Field f = CompanionPresentation.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private void put(String name, Object value) throws Exception { field(name).set(view, value); }
    private Object get(String name) throws Exception { return field(name).get(view); }
    private void call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        m.invoke(view, args);
    }
    private void poll(int state) throws Exception {
        Guest.state = state;
        ((Runnable)get("poll")).run();
    }
    private void tab(int index) throws Exception { call("showPage", new Class<?>[]{int.class}, index); }
    private Button button(String name) throws Exception { return (Button)get(name); }
    private String notice() throws Exception { return ((TextView)get("cameraStatus")).getText().toString(); }
    private void toggle() throws Exception { button("cameraButton").performClick(); }

    @Test public void bothDirectionsWaitForGuestStateNotWorkerIdle() throws Exception {
        toggle();
        assertEquals(5, Guest.lastAction);
        assertEquals("Waiting for the camera to open.", notice());
        poll(LIVE | BUSY);
        poll(LIVE);
        assertFalse(button("cameraButton").isEnabled());
        toggle(); // Even a direct listener invocation cannot enqueue a second toggle.
        button("rollButton").performClick();
        assertEquals(1, Guest.presses);
        assertEquals("Waiting for the camera to open.", notice());
        poll(CAMERA_OUT); // A physical controller could also have caused this change.
        assertEquals("Camera is open.", notice());
        assertEquals("Put away camera", button("cameraButton").getText().toString());
        toggle(); // Putting it away does not require a gameplay heartbeat.
        poll(CAMERA_OUT);
        assertEquals("Waiting for the camera to close.", notice());
        button("hideButton").performClick();
        assertEquals(2, Guest.presses);
        assertEquals("Waiting for the camera to close.", notice());
        poll(0);
        assertEquals("Camera is put away.", notice());
        poll(CAMERA_OUT);
        assertEquals("", notice()); // Do not leave an obsolete state on the screen.
    }

    @Test public void droppedOrPhysicallyHeldInputTimesOutNeverConfirmsLate() throws Exception {
        toggle();
        poll(LIVE);
        long deadline = (long)get("cameraToggleDeadline");
        call("observeCameraAction", new Class<?>[]{int.class, long.class}, LIVE, deadline);
        assertEquals("Camera change not confirmed. Check the main screen.", notice());
        assertTrue(button("cameraButton").isEnabled());
        poll(CAMERA_OUT);
        assertEquals("", notice());
        assertEquals("Put away camera", button("cameraButton").getText().toString());
        // Even if the first matching sample is at/after the deadline it isn't credited.
        toggle();
        put("cameraToggleDeadline", 1L);
        poll(LIVE);
        assertEquals("Camera change not confirmed. Check the main screen.", notice());
    }

    @Test public void staleBusyRejectedAndMissingInputHaveNoSuccessOrPending() throws Exception {
        Guest.state = CAMERA_OUT; // Someone used the physical button between polls.
        toggle();
        assertEquals(0, Guest.presses);
        Guest.state = LIVE | BUSY;
        toggle();
        Guest.state = 0;
        toggle();
        assertEquals(0, Guest.presses);
        Guest.state = LIVE;
        Guest.accepts = false;
        toggle();
        assertEquals(1, Guest.presses);
        assertEquals(0L, get("cameraToggleDeadline"));
        assertTrue(notice().contains("unavailable"));
        Guest.accepts = true;
        toggle();
        poll(-1);
        assertEquals("", notice());
        poll(CAMERA_OUT);
        assertEquals("", notice());
    }

    @Test public void pendingCannotCrossTabFocusOrPictureLifetime() throws Exception {
        Button old = button("cameraButton");
        toggle();
        tab(0);
        tab(3);
        poll(CAMERA_OUT);
        old.performClick();
        assertEquals(1, Guest.presses);
        assertEquals("", notice());
        toggle();
        view.setActivityForeground(false);
        view.setActivityForeground(true);
        poll(LIVE);
        assertEquals("", notice());
        toggle();
        Guest.epoch++;
        poll(CAMERA_OUT);
        assertEquals("", notice());
    }

    @Test public void savedPhotoDisarmsQueuedViewfinderAndRearmsOnlyOnLiveReturn() throws Exception {
        poll(CAMERA_OUT);
        button("hideButton").performClick();
        assertEquals(72L, get("viewfinderRequest"));
        assertEquals(List.of(true), Guest.commandAvailability);
        String photo = "gr2port-20261206-123456.png";
        @SuppressWarnings("unchecked") List<String> receipts = (List<String>)get("photoReceipts");
        receipts.add(photo);
        call("openSavedPhoto", new Class<?>[]{String.class}, photo);
        assertEquals(photo, get("reviewedPhoto"));
        assertEquals(0L, get("viewfinderRequest"));
        assertEquals(List.of(true, false), Guest.commandAvailability);
        assertFalse(button("hideButton").isEnabled());
        view.setActivityForeground(false);
        view.setActivityForeground(true);
        assertEquals(List.of(true, false), Guest.commandAvailability);
        call("returnToLiveCamera", new Class<?>[0]);
        assertEquals(List.of(true, false, true), Guest.commandAvailability);
        assertEquals(0L, get("viewfinderRequest"));
    }

    private static List<?> layoutListeners(android.view.View target) throws Exception {
        Field field = android.view.View.class.getDeclaredField("mListenerInfo");
        field.setAccessible(true);
        Object info = field.get(target);
        if (info == null) return List.of();
        Field listeners = info.getClass().getDeclaredField("mOnLayoutChangeListeners");
        listeners.setAccessible(true);
        List<?> result = (List<?>)listeners.get(info);
        return result == null ? List.of() : result;
    }

    @Test public void savedReviewCancelsUnlaidPreviewListenerOnReplacementAndTabExit() throws Exception {
        var target = (android.view.View)get("cameraPreview");
        int initialCount = layoutListeners(target).size();
        String first = "gr2port-20261206-123456.png", second = "gr2port-20261206-123457.png";
        @SuppressWarnings("unchecked") List<String> receipts = (List<String>)get("photoReceipts");
        receipts.addAll(List.of(first, second));
        call("openSavedPhoto", new Class<?>[]{String.class}, first);
        assertEquals(initialCount + 1, layoutListeners(target).size());
        call("openSavedPhoto", new Class<?>[]{String.class}, second);
        assertEquals(initialCount + 1, layoutListeners(target).size());
        target.layout(0, 0, 100, 0);
        assertEquals(initialCount + 1, layoutListeners(target).size());
        tab(0);
        assertEquals(initialCount, layoutListeners(target).size());
        tab(3);
        target = (android.view.View)get("cameraPreview");
        initialCount = layoutListeners(target).size();
        call("openSavedPhoto", new Class<?>[]{String.class}, first);
        assertEquals(initialCount + 1, layoutListeners(target).size());
        view.onStop();
        assertEquals(initialCount, layoutListeners(target).size());
    }

    @Test public void pictureRollIsAnInstructionNotAnAcknowledgement() throws Exception {
        button("rollButton").performClick();
        assertEquals(0, Guest.presses);
        poll(CAMERA_OUT);
        button("rollButton").performClick();
        assertEquals(8, Guest.lastAction);
        button("rollButton").performClick();
        assertEquals(1, Guest.presses);
        assertEquals("Picture roll requested. Check the main screen.", notice());
        poll(CAMERA_OUT); // Button returning idle proves no navigation.
        assertEquals("Picture roll requested. Check the main screen.", notice());
        assertEquals(0L, get("cameraToggleDeadline"));
        view.setActivityForeground(false);
        assertEquals("", notice());
    }
}
