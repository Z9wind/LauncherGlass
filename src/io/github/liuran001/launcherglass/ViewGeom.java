package io.github.liuran001.launcherglass;

import android.view.View;
import android.view.ViewParent;

/** Geometry helpers: positions and scales that ignore any view transform. */
final class ViewGeom {

    private static final int[] sAnchor = new int[2];

    private ViewGeom() {
    }

    /** Screen position with every view scale factored out. */
    static void unscaledScreenPos(View v, int[] out) {
        float x = 0f;
        float y = 0f;
        View cur = v;
        while (cur.getParent() instanceof View) {
            View parent = (View) cur.getParent();
            x += cur.getLeft() + cur.getTranslationX() - parent.getScrollX();
            y += cur.getTop() + cur.getTranslationY() - parent.getScrollY();
            cur = parent;
        }
        cur.getLocationOnScreen(sAnchor);
        out[0] = Math.round(sAnchor[0] + x);
        out[1] = Math.round(sAnchor[1] + y);
    }

    /** Scale this view is actually drawn at, including every ancestor's. */
    static float cumulativeScale(View v) {
        float s = 1f;
        View cur = v;
        while (cur != null) {
            s *= Math.abs(cur.getScaleX());
            ViewParent parent = cur.getParent();
            cur = parent instanceof View ? (View) parent : null;
        }
        return s < 0.01f ? 1f : s;
    }
}
