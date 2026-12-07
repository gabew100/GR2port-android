// SPDX-FileCopyrightText: 2026 GR2port contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
@Config(sdk = 33, manifest = Config.NONE, qualifiers = "w620dp-h540dp-mdpi")
public class CompanionMarkerInspectorTest {
    private static String data(long time, boolean ambiguous, boolean truncated, String entries) {
        return "{\"producedAt\":" + time + ",\"ambiguous\":" + ambiguous + ",\"truncated\":" +
                truncated + ",\"entries\":[" + entries + "]}";
    }
    private static CompanionMarkerInspector read(String json) {
        return CompanionMarkerInspector.read(json, 1200, new RectF(-25,-10,225,130), 200,120,20);
    }
    @Test public void widthNormalizedAxesAndActualCroppedViewport() {
        // Mapped center = (100,60), width 250. Left/bottom edges past the clip and header are invisible.
        CompanionMarkerInspector list = read(data(1199,false,false,
                "[0,4294967295,-0.39,-0.15],[0,1,0,0],[0,2,0.4,0],[0,3,0,0.24],[0,4,0,-0.17]," +
                "[0,5,-0.41,0],[0,6,0.39,0.23]"));
        assertNotNull(list);
        assertEquals(3,list.visible);
        assertEquals("Marker 1: upper left",label(list.rows.get(0), CompanionTabText.ENGLISH));
        assertEquals("Marker 2: middle center",label(list.rows.get(1), CompanionTabText.ENGLISH));
        assertEquals("Marker 3: lower right",label(list.rows.get(2), CompanionTabText.ENGLISH));
        assertEquals("Repère 1 : en haut à gauche",label(list.rows.get(0), CompanionTabText.FRENCH));
        assertEquals(4294967295L,list.rows.get(0).second);
    }
    private static String label(CompanionMarkerInspector.Row row, CompanionTabText text) {
        return text.inspectorRow(row.number, row.cell, false);
    }
    @Test public void incompleteSetsAndRowCapAreExplicit() {
        StringBuilder many = new StringBuilder();
        for (int i=0; i<18; i++) many.append(i == 0 ? "" : ",").append("[0,").append(i).append(",0,0]");
        CompanionMarkerInspector list = read(data(1000,true,true,many.toString()));
        assertEquals(18,list.visible);
        assertEquals(12,list.rows.size());
        String text = list.summary(CompanionTabText.ENGLISH);
        assertTrue(text.contains("At least 18") && text.contains("first 12") &&
                text.contains("reliably") && text.contains("incomplete"));
        assertEquals("Map snapshot. No markers in view.",
                read(data(1100,false,false,"")).summary(CompanionTabText.ENGLISH));
        assertTrue(read(data(1100,true,false,"")).summary(CompanionTabText.ENGLISH)
                .startsWith("Map snapshot. No confirmed markers"));
        String french = list.summary(CompanionTabText.FRENCH);
        assertTrue(french.contains("Au moins 18 repères visibles.") && french.contains("les 12 premiers")
                && french.contains("avec certitude") && french.contains("incomplète"));
    }
    @Test public void rejectStaleFutureMalformedOrInvalidView() {
        assertNull(read(null));
        assertNull(read("{}"));
        assertNull(read(data(700,false,false,"")));
        assertNull(read(data(1201,false,false,"")));
        assertNull(read(data(1100,false,false,"[0,0,0]")));
        assertNull(read(data(1100,false,false,"[0,-1,0,0]")));
        assertNull(read(data(1100,false,false,"[0,1,0,\"NaN\"]")));
        assertNull(CompanionMarkerInspector.read(data(1199,false,false,""),1200,new RectF(),0,0,0));
    }
    @Implements(CompanionPresentation.class)
    public static class Source extends ShadowDialog {
        static long projection;
        static int reads;
        static boolean available;
        @Implementation protected static boolean nativeMapFrameIsCurrent(long page,long view) {
            return page == 1 && view == 2;
        }
        @Implementation protected static String nativeProjectedMarkers(long page,long view,long proj,
                                                                       boolean retainTicket) {
            assertEquals(1,page); assertEquals(2,view); reads++; projection = proj;
            return available ? data(SystemClock.elapsedRealtime(),false,false,"[1,2,0,0]") : null;
        }
    }
    @Test @Config(qualifiers="w320dp-h360dp-mdpi")
    public void smallDistrictMarkerControlDoesNotCoverGameControls() throws Exception {
        checkLayout(320,360,1f);
    }
    @Test @Config(qualifiers="w480dp-h420dp-mdpi")
    public void largeFontDistrictMarkerControlDoesNotCoverGameControls() throws Exception {
        checkLayout(480,420,2f);
    }
    private static void checkLayout(int w, int h, float scale) throws Exception {
        Context ctx=RuntimeEnvironment.getApplication();
        CompanionPresentation p=new CompanionPresentation(ctx,ctx.getSystemService(DisplayManager.class).getDisplay(0),0);
        android.content.res.Resources res=p.getContext().getResources();
        android.content.res.Configuration old=new android.content.res.Configuration(res.getConfiguration());
        android.content.res.Configuration config=new android.content.res.Configuration(old);
        config.fontScale=scale;
        try {
            res.updateConfiguration(config,null);
            p.onCreate(null);
            p.setActivityForeground(true);
            field("gameState").set(p,32|64|2048|4096);
            field("nativeMapVisible").set(p,true); field("mapInputReady").set(p,true);
            field("nativeMapFramePage").set(p,1L); field("nativeMapFrameView").set(p,2L);
            field("nativeMapFrameTime").set(p,100L); field("nativeMapFrameProjection").set(p,3L);
            field("nativeMapFrameDisplay").set(p,2048); // The fixture represents a stamped District draw.
            Method update=CompanionPresentation.class.getDeclaredMethod("updateState"); update.setAccessible(true);
            update.invoke(p);
            ((TextView)field("mapObjective").get(p)).setVisibility(View.VISIBLE);
            ((TextView)field("mapObjective").get(p)).setText("A long objective in the city");
            LinearLayout root=(LinearLayout)field("root").get(p);
            root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY)); root.layout(0,0,w,h);
            View markers=(View)field("mapMarkers").get(p);
            assertEquals(View.VISIBLE,markers.getVisibility());
            android.graphics.Rect button=location(root,markers);
            assertTrue(button.toString(),button.width() >= 48 && button.height() >= 48 && button.left >= 0 &&
                    button.top >= 0 && button.right <= w && button.bottom <= h);
            for(String key:new String[]{"zoomInButton","zoomOutButton","centerMapButton","clearMapWaypoint","worldMapButton","quickMenuButton"}) {
                View other=(View)field(key).get(p);
                if(other.getVisibility()==View.VISIBLE) {
                    android.graphics.Rect box=location(root,other);
                    assertFalse(key+":"+box+" vs "+button,android.graphics.Rect.intersects(button,box));
                }
            }
        } finally { res.updateConfiguration(old,null); p.onStop(); }
    }
    private static android.graphics.Rect location(LinearLayout root, View v) {
        android.graphics.Rect r=new android.graphics.Rect(0,0,v.getWidth(),v.getHeight());
        root.offsetDescendantRectToMyCoords(v,r); return r;
    }
    private static Field field(String name) throws Exception {
        Field f=CompanionPresentation.class.getDeclaredField(name); f.setAccessible(true); return f;
    }
    @Test @Config(shadows=Source.class)
    public void districtOnlyUserInitiatedExactReadAndInvalidateOnPause() throws Exception {
        Context ctx=RuntimeEnvironment.getApplication();
        CompanionPresentation p=new CompanionPresentation(ctx,ctx.getSystemService(DisplayManager.class).getDisplay(0),0);
        p.onCreate(null);
        try {
            p.setActivityForeground(true);
            Button button=(Button)field("mapMarkers").get(p);
            LinearLayout panel=(LinearLayout)field("markerPanel").get(p);
            TextView summary=(TextView)field("markerSummary").get(p);
            assertEquals(View.GONE,button.getVisibility());
            ImageView image=(ImageView)field("nativeMapView").get(p);
            image.layout(0,0,240,180);
            Source.available=true; Source.reads=0;
            Method publish=CompanionPresentation.class.getDeclaredMethod("publishMapFrame",long.class,int.class,
                    Bitmap.class,long.class,long.class,long.class,long.class,int.class,long.class);
            publish.setAccessible(true);
            long now=SystemClock.elapsedRealtime();
            int district=32|64|2048;
            field("gameState").set(p,district); field("nativeMapVisible").set(p,true);
            field("nativeMapRequest").set(p,100L);
            publish.invoke(p,100L,district,Bitmap.createBitmap(200,120,Bitmap.Config.ARGB_8888),now,1L,2L,3L,2048,now);
            assertEquals(0,Source.reads);
            assertEquals(View.VISIBLE,button.getVisibility());
            button.performClick();
            assertEquals(3L,Source.projection);
            assertEquals(View.VISIBLE,panel.getVisibility());
            assertTrue(summary.getText().toString(),summary.getText().toString().contains("1 marker in view"));
            Source.available=false;
            Method refresh=CompanionPresentation.class.getDeclaredMethod("refreshMarkerSnapshot"); refresh.setAccessible(true);
            refresh.invoke(p);
            assertTrue(summary.getText().toString().contains("unavailable"));
            assertEquals(1,((LinearLayout)field("markerRows").get(p)).getChildCount());
            p.setActivityForeground(false);
            assertEquals(View.GONE,panel.getVisibility());
            assertEquals(View.GONE,button.getVisibility());
            assertEquals("",summary.getText().toString());
        } finally { p.onStop(); }
    }
}
