package app.space;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.entity.pm.InstallResult;
import top.niunaijun.blackbox.utils.SplitInstaller;

/** Installs plain APKs, XAPK / APKS / APKM bundles and base + split sets. */
final class Bundles {
    private static final int USER = 0;

    private Bundles() {
    }

    static void installFile(Context context, File file) throws Exception {
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.getEntry("AndroidManifest.xml") != null) {
                install(context, file, new ArrayList<>(), new ArrayList<>());
                return;
            }
            File work = new File(context.getCacheDir(), "bundle" + System.nanoTime());
            if (!work.mkdirs()) throw new IOException("Cannot create work folder");
            try {
                List<File> apks = new ArrayList<>();
                List<ZipEntry> obbs = new ArrayList<>();
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                    ZipEntry entry = e.nextElement();
                    if (entry.isDirectory()) continue;
                    // Only the file name is used, so an entry cannot escape the work folder.
                    String name = new File(entry.getName()).getName();
                    if (name.endsWith(".apk")) {
                        File out = new File(work, name);
                        extract(zip, entry, out);
                        apks.add(out);
                    } else if (name.endsWith(".obb")) {
                        obbs.add(entry);
                    }
                }
                File base = findBase(context, apks);
                apks.remove(base);
                List<ObbSource> sources = new ArrayList<>();
                for (ZipEntry entry : obbs) {
                    sources.add(new ObbSource(new File(entry.getName()).getName(), () -> zip.getInputStream(entry)));
                }
                install(context, base, apks, sources);
            } finally {
                File[] left = work.listFiles();
                if (left != null) for (File f : left) f.delete();
                work.delete();
            }
        }
    }

    interface Opener {
        InputStream open() throws IOException;
    }

    static final class ObbSource {
        final String name;
        final Opener opener;

        ObbSource(String name, Opener opener) {
            this.name = name;
            this.opener = opener;
        }
    }

    static void install(Context context, File base, List<File> splits, List<ObbSource> obbs) throws Exception {
        PackageInfo info = context.getPackageManager().getPackageArchiveInfo(base.getAbsolutePath(), 0);
        if (info == null) throw new IOException("Cannot read base APK");
        String pkg = info.packageName;
        List<File> usable = filterByAbi(splits);

        BlackBoxCore core = BlackBoxCore.get();
        boolean existed = core.isInstalled(pkg, USER);
        InstallResult result = core.installPackageAsUser(base, USER);
        if (!result.success) throw new IOException(result.msg);
        try {
            core.stopPackage(pkg, USER);
            SplitInstaller.add(pkg, usable);
            File obbDir = BEnvironment.getExternalObbDir(pkg, USER);
            if (!obbs.isEmpty() && !obbDir.isDirectory() && !obbDir.mkdirs()) {
                throw new IOException("Cannot create OBB folder");
            }
            for (ObbSource obb : obbs) {
                try (InputStream in = obb.opener.open()) {
                    copy(in, new File(obbDir, obb.name));
                }
            }
        } catch (Exception e) {
            // A half installed new app is removed; an existing one keeps its data.
            if (!existed) core.uninstallPackageAsUser(pkg, USER);
            throw e;
        }
    }

    private static File findBase(Context context, List<File> apks) throws IOException {
        Collections.sort(apks, (a, b) -> Boolean.compare(!a.getName().equals("base.apk"), !b.getName().equals("base.apk")));
        for (File apk : apks) {
            if (apk.getName().startsWith("config.") || apk.getName().startsWith("split_")) continue;
            if (context.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), 0) != null) return apk;
        }
        throw new IOException("No base APK found in this file");
    }

    /** Drops native splits built for another CPU. */
    private static List<File> filterByAbi(List<File> splits) throws IOException {
        List<File> keep = new ArrayList<>();
        boolean foreign = false;
        boolean matched = false;
        for (File split : splits) {
            boolean hasLibs = false;
            boolean fits = false;
            try (ZipFile zip = new ZipFile(split)) {
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                    String name = e.nextElement().getName();
                    if (!name.startsWith("lib/")) continue;
                    hasLibs = true;
                    if (name.startsWith("lib/" + Build.CPU_ABI + "/")) fits = true;
                }
            }
            if (!hasLibs || fits) keep.add(split);
            if (fits) matched = true;
            if (hasLibs && !fits) foreign = true;
        }
        if (foreign && !matched) throw new IOException("This bundle has no " + Build.CPU_ABI + " libraries");
        return keep;
    }

    private static void extract(ZipFile zip, ZipEntry entry, File out) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            copy(in, out);
        }
    }

    static void copy(InputStream in, File target) throws IOException {
        try (OutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
        }
    }
}
