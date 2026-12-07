package app.space;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/** Switches the launcher entry between SilverPiercer and the SilverArticles look. */
final class Aliases {
    private Aliases() {}

    static void apply(Context c, boolean privacy) {
        set(c, "app.space.LauncherNormal", !privacy);
        set(c, "app.space.LauncherArticles", privacy);
    }

    private static void set(Context c, String cls, boolean enabled) {
        c.getPackageManager().setComponentEnabledSetting(new ComponentName(c.getPackageName(), cls),
                enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }
}
