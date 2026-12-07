package app.space;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Runs inside every cloned app's process. Asks the lock PIN when a locked app starts without SP
 * having verified it, and again when the app comes back from the background (home / recents).
 * Going back out of the app into SP does not count as background.
 */
final class AppLock implements Application.ActivityLifecycleCallbacks {
    private int started;
    private boolean needAuth = true;

    @Override
    public void onActivityResumed(Activity a) {
        try {
            String pkg = a.getPackageName();
            if (pkg == null || pkg.equals(BlackBoxCore.getHostPkg())) return;
            if (!Store.isLocked(pkg)) return;
            if (Store.consumeAuth(pkg)) {
                needAuth = false;
                return;
            }
            if (!needAuth) return;
            showLock(a);
        } catch (Throwable ignored) {}
    }

    private void showLock(Activity a) {
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
        if (decor.findViewWithTag("space_lock") != null) return;
        final PinView[] holder = new PinView[1];
        holder[0] = new PinView(a, "Enter PIN", pin -> {
            if (Store.checkLockPin(pin)) {
                needAuth = false;
                decor.removeView(holder[0]);
            } else {
                holder[0].setTitle("Wrong PIN");
            }
        });
        holder[0].setTag("space_lock");
        holder[0].setOnKeyListener((v, code, event) -> {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) a.moveTaskToBack(true);
                return true;
            }
            return false;
        });
        decor.addView(holder[0], new FrameLayout.LayoutParams(-1, -1));
        holder[0].requestFocus();
    }

    @Override public void onActivityStarted(Activity a) { started++; }

    @Override
    public void onActivityStopped(Activity a) {
        started--;
        if (started <= 0 && !a.isChangingConfigurations() && !a.isFinishing()) needAuth = true;
    }

    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    @Override public void onActivityDestroyed(Activity a) {}
}
