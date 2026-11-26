package io.github.liuran001.launcherglass;

import android.app.Activity;
import android.app.Instrumentation;
import android.util.Log;
import android.view.View;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;

/**
 * Entry point. The launcher has one long-lived activity, so the only trigger
 * needed is "an activity resumed": install is idempotent and every view found
 * later is picked up by the global-layout watchdog.
 */
public class LauncherGlassModule extends XposedModule {

    static final String TAG = "LauncherGlass";

    public LauncherGlassModule() {
        super();
    }

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        log(android.util.Log.INFO, "onModuleLoaded process=" + param.getProcessName()
                + " api=" + getApiVersion()
                + " framework=" + getFrameworkName() + " " + getFrameworkVersion());
        try {
            Method callOnResume = Instrumentation.class.getMethod(
                    "callActivityOnResume", Activity.class);
            hook(callOnResume)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object arg0 = chain.getArg(0);
                            if (arg0 instanceof Activity) {
                                GlassInstaller.schedule((Activity) arg0);
                            }
                        } catch (Throwable t) {
                            logErr("resume callback failed", t);
                        }
                        return result;
                    });
            log(android.util.Log.INFO, "hooked Instrumentation.callActivityOnResume");
        } catch (Throwable t) {
            logErr("install resume hook failed", t);
        }
        hookAttach();
    }

    /**
     * Binds the glass the moment a target view is attached, so a window resize
     * (split screen, floating window) cannot show the stock white plate for a
     * frame while waiting for the next layout scan.
     */
    private void hookAttach() {
        try {
            Class<?> attachInfo = null;
            for (Class<?> c : View.class.getDeclaredClasses()) {
                if (c.getSimpleName().equals("AttachInfo")) {
                    attachInfo = c;
                    break;
                }
            }
            if (attachInfo == null) {
                return;
            }
            Method m = View.class.getDeclaredMethod(
                    "dispatchAttachedToWindow", attachInfo, int.class);
            m.setAccessible(true);
            hook(m)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object self = chain.getThisObject();
                            if (self instanceof View) {
                                GlassInstaller.onViewAttached((View) self);
                            }
                        } catch (Throwable t) {
                            logErr("attach callback failed", t);
                        }
                        return result;
                    });
            log(android.util.Log.INFO, "hooked View.dispatchAttachedToWindow");
        } catch (Throwable t) {
            logErr("attach hook failed", t);
        }
    }

    static void log(int prio, String msg) {
        Log.println(prio, TAG, msg);
    }

    static void logErr(String msg, Throwable t) {
        Log.e(TAG, msg, t);
    }
}
