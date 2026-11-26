package io.github.liuran001.launcherglass;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Finds the launcher views we dress up and swaps in a {@link GlassDrawable}.
 *
 * <p>Everything is done through {@link View#setBackground(Drawable)} and
 * {@link ImageView#setImageDrawable(Drawable)}, never through a draw hook:
 * a background is painted by {@code View.draw} after the wallpaper and before
 * the view's own content, which is exactly the slot a glass panel needs. That
 * keeps the module off the per-frame draw path and out of the launcher's
 * layout code.
 *
 * <p>Targets, matched by class-name suffix because ColorOS keeps renaming the
 * package and the resources are not reliably addressable:
 * <ul>
 *   <li>{@code FolderRoundImageView} — the folder tile's white plate.</li>
 *   <li>{@code ShortcutAndWidgetContainer} — only the short, wide bar
 *       (the top clock/search strip); the full-page icon containers are
 *       matched by the same name and skipped by size.</li>
 *   <li>{@code OplusPageIndicator} — the page dots under the search box.</li>
 * </ul>
 */
final class GlassInstaller {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<View, GlassDrawable> BOUND = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> WATCHED = new WeakHashMap<>();
    private static final List<View> FOUND = new ArrayList<>();

    /** Re-scan cadence while a layout keeps firing. */
    private static final long SCAN_THROTTLE_MS = 80;

    private static long sLastScan;

    private GlassInstaller() {
    }

    /** Called from the attach hook, before the view is ever drawn. */
    static void onViewAttached(View v) {
        if (!GlassConfig.enabled) {
            return;
        }
        int kind = kindOf(v);
        if (kind < 0 || isBound(v)) {
            return;
        }
        // The short-bar filter needs measured size; leave it to the scan.
        if (kind == GlassDrawable.KIND_BAR && (v.getWidth() <= 0 || v.getHeight() <= 0)) {
            return;
        }
        bind(v, kind);
    }

    static void schedule(Activity activity) {
        if (activity == null) {
            return;
        }
        GlassConfig.load(activity);
        for (int delay : new int[]{0, 200, 600, 1500, 4000}) {
            MAIN.postDelayed(() -> attach(activity), delay);
        }

    }

    private static void attach(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        View decor;
        try {
            decor = activity.getWindow().getDecorView();
        } catch (Throwable t) {
            return;
        }
        if (decor == null) {
            return;
        }
        if (!WATCHED.containsKey(decor)) {
            WATCHED.put(decor, Boolean.TRUE);
            decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                long now = SystemClock.uptimeMillis();
                if (now - sLastScan < SCAN_THROTTLE_MS) {
                    return;
                }
                sLastScan = now;
                scan(decor);
            });
            // Split screen, floating windows and rotation resize the window and
            // rebuild the launcher's views; re-bind without waiting for the
            // throttle so the stock white plate is not visible for a frame.
            decor.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol || b - t != ob - ot) {
                    sLastScan = 0;
                    scan(decor);
                }
            });
        }
        scan(decor);
    }

    private static void scan(View root) {
        FOUND.clear();
        collect(root, 0);
        if (FOUND.isEmpty()) {
            return;
        }
        for (int i = 0; i < FOUND.size(); i++) {
            final View v = FOUND.get(i);
            final int kind = kindOf(v);
            if (kind < 0) {
                continue;
            }
            if (kind == GlassDrawable.KIND_PAGER) {
                // The launcher paints a white plate behind the pager strip when
                // "search" or the assistant button is enabled; the glass draws
                // over it and turns milky. The plate can be on the strip's own
                // ancestors, on itself, or on the search/assistant child views
                // it swaps in.
                clearLightAncestors(v);
                clearLightPlate(v, "pager self");
                clearLightDescendants(v, 0);
                // Any plate left is wrapped in a ripple / state-list drawable
                // whose colour cannot be read back; drop it regardless.
                stripPlates(v, 0);
            }
            if (isBound(v)) {
                continue;
            }
            // Out of the layout pass: setBackground may requestLayout.
            MAIN.post(() -> bind(v, kind));
        }
    }

    private static void collect(View v, int depth) {
        if (depth > 60 || FOUND.size() > 512) {
            return;
        }
        if (v.getVisibility() != View.VISIBLE) {
            return;
        }
        if (kindOf(v) >= 0) {
            FOUND.add(v);
            return; // a target never contains another one we care about
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = g.getChildCount();
            for (int i = 0; i < n; i++) {
                collect(g.getChildAt(i), depth + 1);
            }
        }
    }

    private static int kindOf(View v) {
        String name = v.getClass().getName();
        if (name.endsWith("FolderRoundImageView")) {
            return GlassDrawable.KIND_FOLDER;
        }
        if (name.endsWith("OplusPageIndicator")) {
            return GlassDrawable.KIND_PAGER;
        }
        if (name.endsWith("ShortcutAndWidgetContainer")) {
            int w = v.getWidth();
            int h = v.getHeight();
            if (w <= 0 || h <= 0) {
                return -1;
            }
            // The full-page icon container is the same class; only the short
            // wide strip is a glass bar.
            if (h > dp(v, 160) || w < h * 2) {
                return -1;
            }
            return GlassDrawable.KIND_BAR;
        }
        return -1;
    }

    private static boolean isBound(View v) {
        GlassDrawable g = BOUND.get(v);
        if (g == null) {
            return false;
        }
        if (v instanceof ImageView) {
            return ((ImageView) v).getDrawable() == g;
        }
        return v.getBackground() == g;
    }

    private static void bind(View v, int kind) {
        if (!GlassConfig.enabled || isBound(v)) {
            return;
        }
        try {
            GlassDrawable g = new GlassDrawable(v, kind);
            int r = v instanceof ImageView
                    ? cornerOf(((ImageView) v).getDrawable())
                    : cornerOf(v.getBackground());
            if (r > 0) {
                g.setCornerRadiusPx(r);
            }
            BOUND.put(v, g);
            if (v instanceof ImageView) {
                ((ImageView) v).setImageDrawable(g);
            } else {
                v.setBackground(g);
            }
            Log.i(LauncherGlassModule.TAG, "glass installed on " + v.getClass().getName()
                    + " " + v.getWidth() + "x" + v.getHeight()
                    + " kind=" + kind + " radius=" + r);
        } catch (Throwable t) {
            LauncherGlassModule.logErr("bind failed for " + v.getClass().getName(), t);
        }
    }

    /** Drops an opaque light background on the pager's parent chain. */
    private static void clearLightAncestors(View v) {
        ViewParent p = v.getParent();
        int depth = 0;
        while (p instanceof View && depth < 5) {
            View parent = (View) p;
            Drawable bg = parent.getBackground();
            if (bg != null) {
                int color = solidColorOf(bg);
                if (color != 0 && Color.alpha(color) > 180 && luminance(color) > 0.6f) {
                    Log.i(LauncherGlassModule.TAG, "pager parent plate "
                            + Integer.toHexString(color) + " on "
                            + parent.getClass().getName() + " cleared");
                    parent.setBackground(null);
                }
            }
            // A foreground paints over every child, which is exactly how a
            // white plate ends up on top of the glass.
            Drawable fg = parent.getForeground();
            if (fg != null) {
                Log.i(LauncherGlassModule.TAG, "pager ancestor foreground "
                        + fg.getClass().getName() + " on "
                        + parent.getClass().getName() + " cleared");
                parent.setForeground(null);
            }
            p = parent.getParent();
            depth++;
        }
    }

    /** Clears light opaque backgrounds/foregrounds on a pager's descendants. */
    private static void clearLightDescendants(View v, int depth) {
        if (depth > 5 || !(v instanceof ViewGroup)) {
            return;
        }
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View child = g.getChildAt(i);
            clearLightPlate(child, "pager child");
            clearLightDescendants(child, depth + 1);
        }
    }

    /** Removes every background/foreground on the pager except our glass. */
    private static void stripPlates(View v, int depth) {
        if (depth > 6) {
            return;
        }
        Drawable bg = v.getBackground();
        if (bg != null && !(bg instanceof GlassDrawable)) {
            Log.i(LauncherGlassModule.TAG, "pager bg stripped "
                    + bg.getClass().getName() + " on " + v.getClass().getName());
            v.setBackground(null);
        }
        Drawable fg = v.getForeground();
        if (fg != null && !(fg instanceof GlassDrawable)) {
            Log.i(LauncherGlassModule.TAG, "pager fg stripped "
                    + fg.getClass().getName() + " on " + v.getClass().getName());
            v.setForeground(null);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                stripPlates(g.getChildAt(i), depth + 1);
            }
        }
    }

    private static void clearLightPlate(View v, String who) {
        Drawable bg = v.getBackground();
        if (bg != null) {
            int color = solidColorOf(bg);
            if (color != 0 && Color.alpha(color) > 180 && luminance(color) > 0.6f) {
                Log.i(LauncherGlassModule.TAG, who + " plate "
                        + Integer.toHexString(color) + " on "
                        + v.getClass().getName() + " cleared");
                v.setBackground(null);
            }
        }
        Drawable fg = v.getForeground();
        if (fg != null) {
            int color = solidColorOf(fg);
            if (color != 0 && Color.alpha(color) > 180 && luminance(color) > 0.6f) {
                Log.i(LauncherGlassModule.TAG, who + " foreground "
                        + Integer.toHexString(color) + " on "
                        + v.getClass().getName() + " cleared");
                v.setForeground(null);
            }
        }
    }

    private static int solidColorOf(Drawable d) {
        if (d instanceof ColorDrawable) {
            return ((ColorDrawable) d).getColor();
        }
        if (d instanceof GradientDrawable) {
            ColorStateList csl = ((GradientDrawable) d).getColor();
            if (csl != null) {
                return csl.getDefaultColor();
            }
        }
        return 0;
    }

    private static float luminance(int color) {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color)
                + 0.114f * Color.blue(color)) / 255f;
    }

    private static int cornerOf(Drawable d) {
        if (d instanceof GradientDrawable) {
            float r = ((GradientDrawable) d).getCornerRadius();
            if (r > 0f) {
                return Math.round(r);
            }
        }
        return -1;
    }

    private static int dp(View v, float dp) {
        return Math.round(v.getResources().getDisplayMetrics().density * dp);
    }
}
