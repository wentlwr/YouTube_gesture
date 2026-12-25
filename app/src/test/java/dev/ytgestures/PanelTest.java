package dev.ytgestures;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.view.TextureView;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "land")
public class PanelTest {
    private static class Counter extends View {
        int reads;
        Counter(Activity a) { super(a); }
        @Override public int getId() { reads++; return super.getId(); }
    }

    private void advance() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150)); }

    @Test public void observerFollowsFirstAttachAndStopsOnPause() {
        var host = Robolectric.buildActivity(Activity.class).create().start().resume();
        Activity a = host.get();
        Counter counter = new Counter(a);
        a.setContentView(counter);
        var panels = new RecommendationPanelController(a);
        View root = a.getWindow().getDecorView();
        ViewTreeObserver early = root.getViewTreeObserver();
        panels.start();
        host.visible();
        ViewTreeObserver live = root.getViewTreeObserver();
        assertFalse(early.isAlive());
        assertNotSame(early, live);
        advance();
        for (int i = 0; i < 4; i++) {
            counter.reads = 0;
            panels.stop();
            live.dispatchOnGlobalLayout();
            advance();
            assertEquals(0, counter.reads);
            panels.start();
            panels.start();
            for (int j = 0; j < 40; j++) live.dispatchOnGlobalLayout();
            advance();
            assertEquals(1, counter.reads);
        }
        panels.stop();
    }

    @Test public void drawingDoesNotScanAndLayoutWalksOnlyOnce() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout parent = new FrameLayout(a);
        a.setContentView(parent);
        Counter[] nodes = new Counter[500];
        for (int i = 0; i < nodes.length; i++) parent.addView(nodes[i] = new Counter(a));
        var panels = new RecommendationPanelController(a);
        panels.start();
        advance();
        for (Counter view : nodes) view.reads = 0;
        for (int i = 0; i < 60; i++) parent.getViewTreeObserver().dispatchOnPreDraw();
        advance();
        for (Counter view : nodes) assertEquals(0, view.reads);
        parent.getViewTreeObserver().dispatchOnGlobalLayout();
        advance();
        for (Counter view : nodes) assertEquals(1, view.reads);
        panels.stop();
    }

    @Test public void restoreOnlyOurChangesAndProtectVideoAncestors() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout parent = new FrameLayout(a);
        a.setContentView(parent);
        View panel = new View(a), marker = new View(a), hidden = new View(a);
        parent.addView(panel);
        parent.addView(marker);
        parent.addView(hidden);
        parent.addView(new TextureView(a));
        panel.setId(1234);
        marker.setId(5678);
        parent.setId(2345);
        hidden.setId(3456);
        hidden.setVisibility(View.INVISIBLE);
        var panels = new RecommendationPanelController(a);
        Map<Integer, String> names = ReflectionHelpers.getField(panels, "names");
        names.put(1234, "suggested_videos_list");
        names.put(2345, "fullscreen_engagement_element_container");
        names.put(3456, "suggested_videos_header");
        names.put(5678, "fullscreen_mode_container");
        panels.start();
        advance();
        assertEquals(View.INVISIBLE, panel.getVisibility());
        assertEquals(View.VISIBLE, parent.getVisibility());
        marker.setVisibility(View.GONE);
        parent.getViewTreeObserver().dispatchOnGlobalLayout();
        advance();
        assertEquals(View.VISIBLE, panel.getVisibility());
        marker.setVisibility(View.VISIBLE);
        parent.getViewTreeObserver().dispatchOnGlobalLayout();
        advance();
        assertEquals(View.INVISIBLE, panel.getVisibility());
        panel.setVisibility(View.GONE);
        panels.stop();
        assertEquals(View.GONE, panel.getVisibility());
        assertEquals(View.INVISIBLE, hidden.getVisibility());
    }

    @Test public void touchCandidatesAreReusedUntilLayoutAndVisibilityIsRechecked() {
        var host = Robolectric.buildActivity(Activity.class).create().start().resume();
        Activity activity = host.get();
        FrameLayout parent = new FrameLayout(activity);
        activity.setContentView(parent);
        TextureView video = new TextureView(activity);
        parent.addView(video);
        int[] visits = {0};
        parent.addView(new View(activity) {
            @Override public boolean isClickable() { visits[0]++; return false; }
        });
        host.visible();
        advance();
        View root = activity.getWindow().getDecorView();
        VideoHitTest hitTest = new VideoHitTest();
        visits[0] = 0;
        for (int i = 0; i < 20; i++) assertNotNull(hitTest.area(root));
        assertEquals(1, visits[0]);
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        assertNotNull(hitTest.area(root));
        assertEquals(2, visits[0]);
        parent.setAlpha(0f);
        assertNull(hitTest.area(root));
        hitTest.clear();
    }

    @Test public void largerInvisibleSurfaceIsIgnored() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout g = new FrameLayout(a);
        a.setContentView(g);
        TextureView target = new TextureView(a), hidden = new TextureView(a);
        g.addView(target);
        g.addView(hidden);
        g.layout(0, 0, 500, 250);
        target.layout(0, 0, 250, 110);
        hidden.layout(0, 0, 400, 200);
        hidden.setVisibility(View.INVISIBLE);
        Rect r = new VideoHitTest().area(a.getWindow().getDecorView());
        assertNotNull(r);
        assertEquals(250, r.width());
    }
}
