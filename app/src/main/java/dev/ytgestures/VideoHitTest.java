package dev.ytgestures;

import android.graphics.Rect;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.SeekBar;
import java.util.ArrayList;
import java.util.List;

/** Rebuild candidate lists lazily after layout. Bounds can move without a layout pass. */
final class VideoHitTest {
    private final List<View> surfaces = new ArrayList<>();
    private final List<View> controls = new ArrayList<>();
    private final Rect best = new Rect(), bounds = new Rect();
    private final ViewTreeObserver.OnGlobalLayoutListener invalidate = this::clear;
    private View root;
    private ViewTreeObserver observer;

    Rect area(View decor) {
        if (root != decor || observer == null || !observer.isAlive() || decor.isLayoutRequested()) {
            clear();
            root = decor;
            observer = root.getViewTreeObserver();
            observer.addOnGlobalLayoutListener(invalidate);
            collect(root);
        }
        best.setEmpty();
        for (View video : surfaces) {
            if (visible(video) && bounds.width() > bounds.height()
                    && (long) bounds.width() * bounds.height() > (long) best.width() * best.height())
                best.set(bounds);
        }
        return best.isEmpty() ? null : best;
    }

    boolean onControl(int x, int y) {
        for (View control : controls) {
            if (visible(control) && bounds.contains(x, y)) return true;
        }
        return false;
    }

    private boolean visible(View view) {
        if (view.getRootView() != root || !view.isShown()) return false;
        for (ViewParent parent = view.getParent(); parent instanceof View; parent = parent.getParent()) {
            if (((View) parent).getAlpha() <= 0) return false;
        }
        return view.getAlpha() > 0 && view.getGlobalVisibleRect(bounds);
    }

    private void collect(View view) {
        if (view.getVisibility() == View.GONE) return;
        if (view instanceof SurfaceView || view instanceof TextureView) {
            surfaces.add(view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i));
        } else if (view instanceof Button || view instanceof ImageButton || view instanceof SeekBar
                || view instanceof EditText || view.isClickable()) {
            controls.add(view);
        }
    }

    void clear() {
        if (observer != null) {
            ViewTreeObserver live = observer.isAlive() ? observer : root.getViewTreeObserver();
            if (live.isAlive()) live.removeOnGlobalLayoutListener(invalidate);
        }
        observer = null;
        root = null;
        surfaces.clear();
        controls.clear();
    }
}
