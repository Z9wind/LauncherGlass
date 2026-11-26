package io.github.liuran001.launcherglass;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

import java.lang.ref.WeakReference;

/**
 * The liquid-glass material, as a Drawable so it can replace any view's
 * background or ImageView source without touching the view hierarchy.
 *
 * <p>Effect stack, copied from the WeChat/QQ module and KernelSU's miuix-blur:
 * saturation(1.6) → blur(9dp) → rounded-rect SDF lens. The backdrop is a
 * RenderNode holding the wallpaper around the surface, so the sample is
 * "what sits behind the glass" without drawing the launcher's own tree (which
 * would recurse into this drawable).
 */
final class GlassDrawable extends Drawable {

    static final int KIND_FOLDER = 0;
    static final int KIND_BAR = 1;
    static final int KIND_PAGER = 2;

    /** AGSL is needed for the refracting rim; API 31 gets a plain frost. */
    private static final int MIN_SDK = 31;

    private static final String SDF_SOURCE = ""
            + "float radiusAt(float2 coord, float4 radii) {\n"
            + "    if (coord.x >= 0.0) {\n"
            + "        if (coord.y <= 0.0) return radii.y; else return radii.z;\n"
            + "    } else {\n"
            + "        if (coord.y <= 0.0) return radii.x; else return radii.w;\n"
            + "    }\n"
            + "}\n"
            + "float sdRoundedRect(float2 coord, float2 halfSize, float radius) {\n"
            + "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n"
            + "    float outside = length(max(cornerCoord, 0.0)) - radius;\n"
            + "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n"
            + "    return outside + inside;\n"
            + "}\n"
            + "float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {\n"
            + "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n"
            + "    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {\n"
            + "        return sign(coord) * normalize(max(cornerCoord, 0.0));\n"
            + "    } else {\n"
            + "        float gradX = step(cornerCoord.y, cornerCoord.x);\n"
            + "        return sign(coord) * float2(gradX, 1.0 - gradX);\n"
            + "    }\n"
            + "}\n";

    private static final String LENS_SHADER = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float2 offset;\n"
            + "uniform float4 cornerRadii;\n"
            + "uniform float refractionHeight;\n"
            + "uniform float refractionAmount;\n"
            + "uniform float depthEffect;\n"
            + SDF_SOURCE
            + "float circleMap(float x) { return 1.0 - sqrt(1.0 - x * x); }\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 halfSize = size * 0.5;\n"
            + "    float2 centeredCoord = (coord + offset) - halfSize;\n"
            + "    float radius = radiusAt(coord, cornerRadii);\n"
            + "    float sd = sdRoundedRect(centeredCoord, halfSize, radius);\n"
            + "    if (-sd >= refractionHeight) { return content.eval(coord); }\n"
            + "    sd = min(sd, 0.0);\n"
            + "    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;\n"
            + "    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));\n"
            + "    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize,"
            + "            gradRadius) + depthEffect * normalize(centeredCoord));\n"
            + "    float2 refractedCoord = coord + d * grad;\n"
            + "    return content.eval(refractedCoord);\n"
            + "}\n";

    private final WeakReference<View> mHost;
    private final int mKind;
    private final float mDensity;

    private final RenderNode mNode = new RenderNode("launcherGlass");

    private final int[] mSelf = new int[2];

    private static final int[] sPos = new int[2];

    private RuntimeShader mLens;
    private RenderEffect mChain;
    private RenderEffect mSaturate;
    private int mChainW;
    private int mChainH;
    private float mChainRadius = -1f;

    private int mRadiusPx = -1;
    private boolean mNight;

    // Capture state; the wallpaper behind a still desktop does not change.
    private boolean mNodeValid;
    private int mLastLeft;
    private int mLastTop;
    private int mLastW;
    private int mLastH;
    private long mLastGeneration = -1;

    private final Paint mSurface = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGloss = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mClip = new Path();
    private final Paint mWall = new Paint(Paint.FILTER_BITMAP_FLAG);

    private boolean mSupported = true;

    GlassDrawable(View host, int kind) {
        mHost = new WeakReference<>(host);
        mKind = kind;
        mDensity = host.getResources().getDisplayMetrics().density;
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(GlassConfig.saturation);
        mSaturate = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm));
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                mLens = new RuntimeShader(LENS_SHADER);
            } catch (Throwable t) {
                mLens = null;
                LauncherGlassModule.logErr("lens shader rejected", t);
            }
        }
    }

    void setCornerRadiusPx(int px) {
        mRadiusPx = px;
        invalidateSelf();
    }

    private int padPx() {
        return Math.round(GlassConfig.refractionDp * mDensity);
    }

    private float radiusFor(int w, int h) {
        if (mRadiusPx > 0) {
            return Math.min(mRadiusPx, Math.min(w, h) * 0.5f);
        }
        switch (mKind) {
            case KIND_PAGER:
                return h * 0.5f;
            case KIND_FOLDER:
                return 28f * mDensity;
            default:
                return 20f * mDensity;
        }
    }

    @Override
    public void draw(Canvas canvas) {
        View host = mHost.get();
        if (host == null) {
            return;
        }
        if (!GlassConfig.enabled) {
            mNight = isNight(host.getContext());
            int fw = host.getWidth();
            int fh = host.getHeight();
            if (fw > 0 && fh > 0) {
                float fr = radiusFor(fw, fh);
                mSurface.setColor(mNight ? 0x14161A : 0xFFFFFF);
                mSurface.setAlpha(mNight ? 0x66 : 0x4D);
                canvas.drawRoundRect(0, 0, fw, fh, fr, fr, mSurface);
            }
            return;
        }
        int w = host.getWidth();
        int h = host.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        mNight = isNight(host.getContext());
        float radius = radiusFor(w, h);
        updateClip(w, h, radius);

        boolean painted = false;
        if (Build.VERSION.SDK_INT >= MIN_SDK && mSupported && canvas.isHardwareAccelerated()) {
            try {
                drawGlass(canvas, host, w, h, radius);
                painted = true;
            } catch (Throwable t) {
                mSupported = false;
                mNodeValid = false;
                LauncherGlassModule.logErr("glass draw failed, flat fallback", t);
            }
        }
        if (!painted) {
            mSurface.setColor(mNight ? 0x14161A : 0xFFFFFF);
            mSurface.setAlpha(mNight ? 0x66 : 0x4D);
            canvas.drawRoundRect(0, 0, w, h, radius, radius, mSurface);
            return;
        }
        drawSurface(canvas, w, h, radius);
    }

    private void drawGlass(Canvas canvas, View host, int w, int h, float radius) {
        ViewGeom.unscaledScreenPos(host, sPos);
        int pad = padPx();
        int nw = w + pad * 2;
        int nh = h + pad * 2;
        long gen = WallpaperSource.generation();
        boolean stale = !mNodeValid
                || mLastLeft != sPos[0] || mLastTop != sPos[1]
                || mLastW != w || mLastH != h
                || mLastGeneration != gen;
        mNode.setPosition(0, 0, nw, nh);
        if (stale) {
            RecordingCanvas rc = mNode.beginRecording(nw, nh);
            try {
                rc.translate(pad, pad);
                WallpaperSource.drawInto(rc, host.getContext(),
                        sPos[0], sPos[1], nw, nh);
            } finally {
                mNode.endRecording();
            }
            mNodeValid = true;
            mLastLeft = sPos[0];
            mLastTop = sPos[1];
            mLastW = w;
            mLastH = h;
            mLastGeneration = gen;
        }

        if (mChain == null || mChainW != w || mChainH != h
                || Math.abs(mChainRadius - radius) > 0.5f) {
            buildChain(w, h, radius, pad);
        }
        mNode.setRenderEffect(mChain);

        canvas.save();
        canvas.clipPath(mClip);
        canvas.translate(-pad, -pad);
        canvas.drawRenderNode(mNode);
        canvas.restore();
    }

    private void buildChain(int w, int h, float radius, int pad) {
        float blur = GlassConfig.blurDp * mDensity;
        RenderEffect frost = RenderEffect.createBlurEffect(blur, blur, mSaturate,
                Shader.TileMode.CLAMP);
        if (mLens != null) {
            float refr = Math.min(GlassConfig.refractionDp * mDensity,
                    Math.min(w, h) * 0.35f);
            mLens.setFloatUniform("size", (float) w, (float) h);
            mLens.setFloatUniform("offset", (float) -pad, (float) -pad);
            mLens.setFloatUniform("cornerRadii", radius, radius, radius, radius);
            mLens.setFloatUniform("refractionHeight", refr);
            mLens.setFloatUniform("refractionAmount", -refr);
            mLens.setFloatUniform("depthEffect", 0f);
            mChain = RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(mLens, "content"), frost);
        } else {
            mChain = frost;
        }
        mChainW = w;
        mChainH = h;
        mChainRadius = radius;
    }

    private void drawSurface(Canvas canvas, int w, int h, float radius) {
        mSurface.setColor(mNight ? 0x14161A : 0xFFFFFF);
        mSurface.setAlpha(mNight ? GlassConfig.nightWashAlpha : GlassConfig.dayWashAlpha);
        canvas.drawRoundRect(0, 0, w, h, radius, radius, mSurface);

        // Top gloss, the iOS glass tells you the light comes from above.
        mGloss.setShader(new LinearGradient(0f, 0f, 0f, h * 0.62f,
                mNight ? 0x33FFFFFF : 0x4AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.save();
        canvas.clipPath(mClip);
        canvas.drawRoundRect(0, 0, w, h, radius, radius, mGloss);
        canvas.restore();

        // 1dp specular rim.
        float half = Math.max(mDensity * 0.5f, 0.5f);
        mStroke.setStyle(Paint.Style.STROKE);
        mStroke.setStrokeWidth(mDensity);
        mStroke.setColor(mNight ? 0x42FFFFFF : 0x66FFFFFF);
        canvas.drawRoundRect(half, half, w - half, h - half,
                Math.max(radius - half, 0f), Math.max(radius - half, 0f), mStroke);
    }

    private void updateClip(int w, int h, float radius) {
        mClip.reset();
        mClip.addRoundRect(0, 0, w, h, radius, radius, Path.Direction.CW);
    }

    private static boolean isNight(Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
