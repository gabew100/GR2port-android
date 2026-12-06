// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ScrollView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33,35}, manifest = Config.NONE, qualifiers = "w320dp-h360dp-mdpi")
public class CompanionMissionScrollAnchorTest {
    CompanionPresentation p;
    ScrollView scroll;
    View root;
    @Before public void setup() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        p = new CompanionPresentation(c, c.getSystemService(DisplayManager.class).getDisplay(0));
        p.onCreate(null);
        field(p, "gameState").setInt(p, 0);
        field(p, "missionText").set(p, new JSONObject()); // Avoid locale-asset callbacks.
        p.setActivityForeground(true);
        update(11,50,0);
        call("showPage",int.class,1);
        scroll = (ScrollView)value("scroll");
        root = (View)value("root");
        layout();
    }
    @After public void finish() { p.onStop(); }

    static Field field(Object o,String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name); f.setAccessible(true); return f;
    }
    Object value(String name) throws Exception { return field(p,name).get(p); }
    void call(String name, Class<?> type, Object arg) throws Exception {
        Method m = CompanionPresentation.class.getDeclaredMethod(name,type);
        m.setAccessible(true); m.invoke(p,arg);
    }
    void update(int first,int last,int omit) throws Exception {
        JSONArray ids = new JSONArray();
        for (int n=first;n<=last;n++) if(n!=omit) ids.put(String.format(java.util.Locale.ROOT,"sm%02d",n));
        call("updateJournal",String.class,"1"+new JSONObject().put("availableMissions",ids)
                .put("selectedMission","").put("waypointRevision",1));
    }
    Button button(String id) throws Exception {
        for (Object control : (List<?>)value("missionWaypointButtons"))
            if (id.equals(field(control,"id").get(control))) return (Button)field(control,"button").get(control);
        return null;
    }
    int top(View v) {
        Rect rect = new Rect(); v.getDrawingRect(rect);
        scroll.offsetDescendantRectToMyCoords(v,rect); return rect.top;
    }
    View row(String id) throws Exception { return (View)button(id).getParent(); }
    int relative(String id) throws Exception { return top(row(id))-scroll.getScrollY(); }
    void browse() throws Exception { scroll.scrollTo(0,top(row("sm30"))+9); assertEquals(-9,relative("sm30")); }
    void layout() {
        root.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY));
        root.layout(0,0,320,360); scroll.getViewTreeObserver().dispatchOnPreDraw();
    }
    void touch(int action,int x,int y) {
        MotionEvent ev=MotionEvent.obtain(4,8,action,x,y,0);
        try { scroll.dispatchTouchEvent(ev); } finally { ev.recycle(); }
    }
    @Test public void prependsAndCoalescesTwoSamplesWithoutMovingExactVisibleRow() throws Exception {
        browse(); int before=scroll.getScrollY();
        View focused=root.findFocus();
        update(8,50,0); update(1,50,0); layout();
        assertEquals(-9,relative("sm30")); assertTrue(scroll.getScrollY()>before);
        assertSame(focused,root.findFocus());
        assertTrue((p.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)!=0);
        assertEquals(0L,value("missionWaypointRequest"));
    }
    @Test public void removedAnchorDoesNotFollowAnotherRowWithIdenticalLabel() throws Exception {
        field(p,"missionText").set(p,new JSONObject().put("sm30","Repeated").put("sm31","Repeated"));
        browse(); int before=scroll.getScrollY(); update(1,50,30); layout();
        assertNull(button("sm30")); assertEquals(before,scroll.getScrollY());
        assertNotEquals(-9,relative("sm31"));
    }
    @Test public void refreshDuringHeldActionKeepsItsViewAndRetiresTheTap() throws Exception {
        browse();
        Button held=button("sm31");
        Rect r = new Rect(); held.getDrawingRect(r); scroll.offsetDescendantRectToMyCoords(held,r);
        int x=r.centerX(),y=r.centerY()-scroll.getScrollY();
        assertTrue(y>=0 && y<scroll.getHeight());
        touch(MotionEvent.ACTION_DOWN,x,y);
        update(1,50,0); layout();
        assertSame(held,button("sm31")); assertEquals(-9,relative("sm30"));
        assertTrue((boolean)value("missionRefreshDeferred"));
        held.performClick(); // A stale accessibility/programmatic click is also inert.
        assertEquals("",value("missionWaypointMessage"));
        touch(MotionEvent.ACTION_UP,x,y); layout();
        assertNotSame(held,button("sm31")); assertEquals(-9,relative("sm30"));
        assertEquals(0L,value("missionWaypointRequest"));
        assertEquals("",value("missionWaypointMessage"));
    }
    @Test public void explicitNavigationAndInputCancelPendingCorrection() throws Exception {
        browse(); update(1,50,0);
        assertNotNull(value("anchorPreDraw"));
        touch(MotionEvent.ACTION_DOWN,2,2); touch(MotionEvent.ACTION_CANCEL,2,2);
        assertNull(value("anchorPreDraw"));
        call("showPage",int.class,2); layout(); assertEquals(0,scroll.getScrollY());
        call("showPage",int.class,1); layout(); assertEquals(0,scroll.getScrollY());
    }
    @Test public void missingJournalDoesNotRestorePriorLiveAnchor() throws Exception {
        browse(); update(1,50,0);
        assertNotNull(value("anchorPreDraw")); call("updateJournal",String.class,null); layout();
        assertNull(value("anchorPreDraw")); assertFalse((boolean)value("journalLive"));
        assertEquals(0L,value("missionWaypointRequest"));
    }
    @Test public void titleBoundaryAndBackgroundCancelPendingCorrections() throws Exception {
        browse(); update(8,50,0);
        assertNotNull(value("anchorPreDraw"));
        p.setActivityForeground(false);
        assertNull(value("anchorPreDraw"));
        p.setActivityForeground(true); layout(); browse(); update(1,50,0);
        assertNotNull(value("anchorPreDraw"));
        call("observeJournalGeneration",long.class,1L);
        call("observeJournalGeneration",long.class,2L);
        layout(); assertNull(value("anchorPreDraw")); assertNull(button("sm30"));
    }
}
