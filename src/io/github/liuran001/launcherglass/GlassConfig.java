package io.github.liuran001.launcherglass;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tunables, read from the launcher's own SharedPreferences so they can be
 * changed without a rebuild. There is no settings UI in this module yet.
 *
 * <p>The file lives in the launcher's data dir (the module runs inside that
 * process), i.e. {@code /data/data/com.android.launcher/shared_prefs/
 * launcher_liquid_glass.xml}.
 */
final class GlassConfig {

    private static final String PREFS = "launcher_liquid_glass";

    static volatile boolean enabled = true;
    /** Backdrop blur radius, dp. */
    static volatile int blurDp = 8;
    /** Lens refraction band along the rim, dp (clamped per surface). */
    static volatile int refractionDp = 24;
    static volatile float saturation = 1.7f;
    /** White wash over the glass, 0-255, day mode. */
    static volatile int dayWashAlpha = 0x40;
    /** Dark wash over the glass, 0-255, night mode. */
    static volatile int nightWashAlpha = 0x38;

    private GlassConfig() {
    }

    static void load(Context ctx) {
        try {
            SharedPreferences p = ctx.getSharedPreferences(PREFS, 0);
            enabled = p.getBoolean("enabled", enabled);
            blurDp = p.getInt("blurDp", blurDp);
            refractionDp = p.getInt("refractionDp", refractionDp);
            saturation = p.getFloat("saturation", saturation);
            dayWashAlpha = p.getInt("dayWashAlpha", dayWashAlpha);
            nightWashAlpha = p.getInt("nightWashAlpha", nightWashAlpha);
        } catch (Throwable t) {
            LauncherGlassModule.logErr("config load failed", t);
        }
    }
}
