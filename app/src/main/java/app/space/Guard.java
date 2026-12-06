package app.space;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;

/** Start/foreground checks: silent wipe trigger, then companion-app check. */
final class Guard {
    private static final int USER = 0;

    /** SHA-256 (hex) of the secret trigger file name. The name itself is never in the repo. */
    private static final String TRIGGER_HASH =
            "d23f8fefc851575d843c183d11d7fb437b8c1ea563e4b1bdec47a2d3a1f07ff1";

    /** Package of the companion app. Empty = check disabled until the package is set. */
    private static final String COMPONENT_PACKAGE = "";

    private Guard() {}

    /** @return true if the app may continue, false if the "Component Not Installed" screen must be shown. */
    static boolean run(Context ctx) {
        try {
            checkTrigger(ctx);
        } catch (Throwable ignored) {
            // silent by design
        }
        return componentPresent(ctx);
    }

    static boolean componentPresent(Context ctx) {
        if (COMPONENT_PACKAGE.isEmpty()) return true;
        try {
            ctx.getPackageManager().getPackageInfo(COMPONENT_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void checkTrigger(Context ctx) throws Exception {
        File[] dirs = ctx.getExternalMediaDirs();
        if (dirs == null || dirs.length == 0 || dirs[0] == null) return;
        File dir = dirs[0]; // /sdcard/Android/media/<package>/
        if (!dir.exists()) dir.mkdirs();
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (TRIGGER_HASH.equals(sha256(f.getName()))) {
                wipe();
                deleteTree(f);
                return;
            }
        }
    }

    private static void wipe() {
        BlackBoxCore core = BlackBoxCore.get();
        try {
            List<android.content.pm.ApplicationInfo> list = core.getInstalledApplications(0, USER);
            if (list != null) {
                for (android.content.pm.ApplicationInfo info : list) {
                    String pkg = info.packageName;
                    try { core.stopPackage(pkg, USER); } catch (Throwable ignored) {}
                    try { core.uninstallPackageAsUser(pkg, USER); } catch (Throwable ignored) {}
                    deleteTree(BEnvironment.getDataDir(pkg, USER));
                    deleteTree(BEnvironment.getDeDataDir(pkg, USER));
                    deleteTree(BEnvironment.getExternalDataDir(pkg, USER));
                    deleteTree(BEnvironment.getExternalObbDir(pkg, USER));
                    deleteTree(BEnvironment.getAppDir(pkg));
                }
            }
        } catch (Throwable ignored) {}
        // leftovers: wipe the whole virtual space contents (engine system files stay)
        deleteChildren(BEnvironment.getUserDir(USER));
        deleteChildren(new File(BEnvironment.getVirtualRoot(), "data/user_de/" + USER));
        deleteChildren(BEnvironment.getAppRootDir());
        deleteChildren(BEnvironment.getExternalUserDir(USER));
    }

    private static String sha256(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void deleteChildren(File dir) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) deleteTree(k);
    }

    private static void deleteTree(File f) {
        try {
            if (f == null || !f.exists() && !isLink(f)) return;
            if (!isLink(f) && f.isDirectory()) {
                File[] kids = f.listFiles();
                if (kids != null) for (File k : kids) deleteTree(k);
            }
            f.delete();
        } catch (Throwable ignored) {}
    }

    private static boolean isLink(File f) {
        try {
            return android.system.Os.lstat(f.getPath()).st_mode != 0
                    && android.system.OsConstants.S_ISLNK(android.system.Os.lstat(f.getPath()).st_mode);
        } catch (Throwable e) {
            return false;
        }
    }
}
