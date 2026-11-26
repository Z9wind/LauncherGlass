package io.github.liuran001.launcherglass;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.WindowManager;

/**
 * The backdrop every glass surface refracts: the launcher wallpaper.
 *
 * <p>The desktop is special compared with an app's content view — the wallpaper
 * is not part of the launcher's own view tree on every ROM, so there is nothing
 * to re-draw here. It is asked from {@link WallpaperManager} instead and mapped
 * onto the screen with the same centre-crop the system applies. That keeps the
 * glass free of any recursion risk (a captured view tree would contain the
 * glass itself) and costs one bitmap per wallpaper change.
 */
final class WallpaperSource {

    private static Bitmap sBitmap;
    private static int sWallpaperId = Integer.MIN_VALUE;
    private static long sGeneration;
    private static int sScreenW;
    private static int sScreenH;

    private WallpaperSource() {
    }

    /** Bumped whenever the cached bitmap changes, so captures know to redraw. */
    static long generation() {
        return sGeneration;
    }

    static void drawInto(Canvas c, Context ctx, int screenLeft, int screenTop, int w, int h) {
        Bitmap bmp = get(ctx);
        if (bmp == null || bmp.isRecycled()) {
            c.drawColor(0xFF101014);
            return;
        }
        int[] screen = screenSize(ctx);
        int sw = screen[0];
        int sh = screen[1];
        float s = Math.max((float) sw / bmp.getWidth(), (float) sh / bmp.getHeight());
        float dx = (sw - bmp.getWidth() * s) * 0.5f;
        float dy = (sh - bmp.getHeight() * s) * 0.5f;
        int save = c.save();
        c.clipRect(screenLeft, screenTop, screenLeft + w, screenTop + h);
        c.translate(-screenLeft, -screenTop);
        c.translate(dx, dy);
        c.scale(s, s);
        c.drawBitmap(bmp, 0, 0, null);
        c.restoreToCount(save);
    }

    private static synchronized Bitmap get(Context ctx) {
        WallpaperManager wm;
        int id;
        try {
            wm = WallpaperManager.getInstance(ctx);
            id = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        } catch (Throwable t) {
            return sBitmap;
        }
        if (sBitmap != null && !sBitmap.isRecycled() && id == sWallpaperId) {
            return sBitmap;
        }
        // Same wallpaper but a failed decode earlier: do not retry every frame.
        if (id == sWallpaperId && sBitmap == null) {
            return null;
        }
        sWallpaperId = id;
        try {
            Drawable d = wm.getDrawable();
            if (d == null) {
                d = wm.peekDrawable();
            }
            Bitmap b = toBitmap(d, ctx);
            sBitmap = b;
            sGeneration++;
            LauncherGlassModule.log(android.util.Log.INFO, "wallpaper loaded "
                    + (b == null ? "null" : b.getWidth() + "x" + b.getHeight())
                    + " id=" + id);
        } catch (Throwable t) {
            sBitmap = null;
            sGeneration++;
            LauncherGlassModule.logErr("wallpaper load failed", t);
        }
        return sBitmap;
    }

    private static Bitmap toBitmap(Drawable d, Context ctx) {
        if (d == null) {
            return null;
        }
        if (d instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) d).getBitmap();
            if (b != null && !b.isRecycled() && b.getWidth() > 0) {
                return b;
            }
        }
        int w = d.getIntrinsicWidth();
        int h = d.getIntrinsicHeight();
        if (w <= 0 || h <= 0) {
            int[] screen = screenSize(ctx);
            w = screen[0];
            h = screen[1];
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        return b;
    }

    private static int[] screenSize(Context ctx) {
        if (sScreenW > 0 && sScreenH > 0) {
            return new int[]{sScreenW, sScreenH};
        }
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            sScreenW = dm.widthPixels;
            sScreenH = dm.heightPixels;
        } catch (Throwable t) {
            DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            sScreenW = dm.widthPixels;
            sScreenH = dm.heightPixels;
        }
        return new int[]{sScreenW, sScreenH};
    }
}
