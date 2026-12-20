package top.niunaijun.blackbox.core;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Process;

import java.util.List;

import top.niunaijun.blackbox.utils.Slog;

/**
 * Crash diagnostics. Logging only: nothing here suppresses or swallows an error.
 * Logcat tag: BBDiag.
 */
public class Diagnostics {
    public static final String TAG = "BBDiag";
    private static boolean sInstalled = false;

    public static synchronized void install(Context context) {
        if (sInstalled) return;
        if (context == null) {
            Slog.e(TAG, "Diagnostics.install: context is null in pid " + Process.myPid() + ", not installed");
            return;
        }
        sInstalled = true;
        Slog.e(TAG, "java diagnostics installed, pid=" + Process.myPid() + " " + memoryState(context));
        final Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            app.registerComponentCallbacks(new ComponentCallbacks2() {
                @Override
                public void onTrimMemory(int level) {
                    Slog.w(TAG, "onTrimMemory level=" + level + " " + memoryState(app));
                }

                @Override
                public void onLowMemory() {
                    Slog.e(TAG, "onLowMemory " + memoryState(app));
                }

                @Override
                public void onConfigurationChanged(Configuration newConfig) {
                }
            });
        } catch (Throwable t) {
            Slog.e(TAG, "registerComponentCallbacks failed", t);
        }
        logPreviousExitReasons(app);
    }

    /** Why did previous processes of this package die? (API 30+) */
    private static void logPreviousExitReasons(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5);
            if (list == null || list.isEmpty()) {
                Slog.e(TAG, "previous exits: none recorded for " + context.getPackageName());
                return;
            }
            for (ApplicationExitInfo i : list) {
                Slog.e(TAG, "previous exit: process=" + i.getProcessName() + " pid=" + i.getPid()
                        + " reason=" + i.getReason() + " status=" + i.getStatus()
                        + " importance=" + i.getImportance() + " desc=" + i.getDescription()
                        + " time=" + i.getTimestamp());
            }
        } catch (Throwable t) {
            Slog.e(TAG, "getHistoricalProcessExitReasons failed", t);
        }
    }

    public static String memoryState(Context context) {
        StringBuilder sb = new StringBuilder();
        try {
            Runtime rt = Runtime.getRuntime();
            sb.append("heap used=").append((rt.totalMemory() - rt.freeMemory()) >> 20)
                    .append("MB max=").append(rt.maxMemory() >> 20).append("MB");
            ActivityManager am = context == null ? null
                    : (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                sb.append(" sysAvail=").append(mi.availMem >> 20).append("MB sysTotal=")
                        .append(mi.totalMem >> 20).append("MB lowMemory=").append(mi.lowMemory);
            }
            sb.append(" threads=").append(Thread.getAllStackTraces().size());
        } catch (Throwable t) {
            sb.append(" (state unavailable: ").append(t).append(")");
        }
        return sb.toString();
    }

    public static void logUncaught(Thread t, Throwable e, Context context) {
        try {
            Slog.e(TAG, "UNCAUGHT EXCEPTION pid=" + Process.myPid() + " thread="
                    + (t == null ? "null" : t.getName()) + " " + memoryState(context), e);
        } catch (Throwable ignored) {
        }
    }
}
